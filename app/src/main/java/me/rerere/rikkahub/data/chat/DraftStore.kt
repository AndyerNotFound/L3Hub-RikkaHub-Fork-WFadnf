package me.rerere.rikkahub.data.chat

import android.util.Log
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.serialization.Serializable
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.closeReasoning
import me.rerere.rikkahub.data.files.toolOutputAttachmentIds
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.MessageNode
import me.rerere.rikkahub.utils.JsonInstant
import java.io.File
import kotlin.time.Instant
import kotlin.uuid.Uuid

private const val TAG = "DraftStore"

/** 距上次落盘至少隔这么久才写下一次 */
internal const val DRAFT_MIN_INTERVAL_MS = 800L

private const val DRAFT_SUFFIX = ".json"
private const val DRAFT_TEMP_SUFFIX = ".json.tmp"

/**
 * 一轮流式生成写了一半的内容。
 *
 * 只放恢复消息本体要用的东西：其它字段（用量、耗时、分支选择等）以会话里的那份为准，
 * 草稿只回答「这条消息当时已经写到了哪一段」。
 */
@Serializable
data class Draft(
    val conversationId: Uuid,
    val nodeId: Uuid,
    val messageId: Uuid,
    val parts: List<UIMessagePart>,
    /** 写入时刻（epoch 毫秒）：早于会话里最后一条消息的草稿是过期的 */
    val updatedAt: Long,
)

/**
 * 流式生成的草稿落盘。
 *
 * 生成期间每一帧只改内存，整轮结束才写数据库，进程被杀这一轮就没了。这里把最新的一帧写到
 * [root] 下的独立文件：不进数据库，也不改变 [Conversation] 的落库语义，进程被杀后下次打开会话再从草稿补回来。
 *
 * [record] 不挂起、不做 IO：每个会话只保留最新一帧，通道只负责唤醒 writer，不承载草稿。
 * 写入间隔不随正文或工具输出的大小缩短，主会话与子代理的待存帧也不会互相覆盖。
 * 写文件先写 `<name>.tmp` 再 rename；没有新帧时 writer 挂起，不做定时轮询。
 */
class DraftStore(
    private val root: File,
    scope: CoroutineScope,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val minIntervalMs: Long = DRAFT_MIN_INTERVAL_MS,
    private val clock: () -> Long = System::currentTimeMillis,
    private val monotonicClock: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private val pending = LinkedHashMap<Uuid, Draft>()
    private val wakeups = Channel<Unit>(Channel.CONFLATED)
    private val fileMutex = Mutex()

    init {
        require(minIntervalMs >= 0)
        scope.launch(dispatcher) { writeLoop() }
    }

    /** 记下这一帧。非挂起，任何线程都能调，真正的落盘交给 writer */
    fun record(conversationId: Uuid, nodeId: Uuid, message: UIMessage) {
        val draft = Draft(
            conversationId = conversationId,
            nodeId = nodeId,
            messageId = message.id,
            parts = message.parts,
            updatedAt = clock(),
        )
        synchronized(pending) { pending[conversationId] = draft }
        wakeups.trySend(Unit)
    }

    /** 这一轮结束了（或者会话被删了）：删掉草稿，队列里还没写下去的帧一并作废 */
    suspend fun clear(conversationId: Uuid) {
        withContext(dispatcher) {
            fileMutex.withLock {
                // 和 writer 取出批次、写入共用一把锁：clear 返回后，旧批次不能把文件写回来。
                // 不保留永久的 cleared 集合；之后同一会话的新一轮仍然可以正常 record。
                synchronized(pending) { pending.remove(conversationId) }
                draftFile(conversationId).delete()
                tempFile(conversationId).delete()
            }
        }
    }

    /** 读回草稿；文件坏了就当没有，顺手删掉 */
    suspend fun load(conversationId: Uuid): Draft? = withContext(dispatcher) {
        fileMutex.withLock {
            val file = draftFile(conversationId)
            if (!file.isFile) return@withLock null
            runCatching { JsonInstant.decodeFromString(Draft.serializer(), file.readText()) }
                .onFailure {
                    Log.w(TAG, "load: drop unreadable draft of $conversationId", it)
                    file.delete()
                }
                .getOrNull()
        }
    }

    /** GC must fail closed on an unreadable draft, unlike normal best-effort recovery. */
    suspend fun referencedToolOutputs(): Set<String> = withContext(dispatcher) {
        fileMutex.withLock {
            if (!root.exists()) return@withLock emptySet()
            val files = checkNotNull(root.listFiles()) { "Cannot enumerate draft references" }
            buildSet {
                for (file in files) {
                    if (!file.isFile || (!file.name.endsWith(DRAFT_SUFFIX) && !file.name.endsWith(DRAFT_TEMP_SUFFIX))) continue
                    val draft = JsonInstant.decodeFromString(Draft.serializer(), file.readText())
                    addAll(draft.parts.toolOutputAttachmentIds())
                }
            }
        }
    }

    /** 现有草稿对应的会话 id */
    fun listAll(): List<Uuid> = root.listFiles().orEmpty()
        .asSequence()
        .filter { it.isFile && it.name.endsWith(DRAFT_SUFFIX) }
        .mapNotNull { runCatching { Uuid.parse(it.name.removeSuffix(DRAFT_SUFFIX)) }.getOrNull() }
        .toList()

    /** 单个 writer 按批次节流。等到间隔后才取最新帧，短暂突发的最后一帧也会落盘。 */
    private suspend fun writeLoop() {
        var lastWriteAt: Long? = null
        for (ignored in wakeups) {
            lastWriteAt?.let { last ->
                // 节流只看单调时钟；用户校时不会让 writer 长时间停写或突然密集写入。
                delay((minIntervalMs - (monotonicClock() - last)).coerceAtLeast(0))
            }
            fileMutex.withLock {
                val batch = synchronized(pending) {
                    pending.values.toList().also { pending.clear() }
                }
                if (batch.isNotEmpty()) {
                    batch.forEach(::writeDraft)
                    lastWriteAt = monotonicClock()
                }
            }
        }
    }

    /** 仅由持有 fileMutex 的 writer 在 IO dispatcher 上调用。 */
    private fun writeDraft(draft: Draft) {
        val conversationId = draft.conversationId
        runCatching {
            val payload = JsonInstant.encodeToString(Draft.serializer(), draft)
            val target = draftFile(conversationId)
            val parent = target.parentFile
            if (parent != null && !parent.isDirectory) parent.mkdirs()
            val temp = tempFile(conversationId)
            temp.writeText(payload)
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
        }.onFailure { Log.w(TAG, "writeDraft: failed for $conversationId", it) }
    }

    private fun draftFile(conversationId: Uuid): File = File(root, "$conversationId$DRAFT_SUFFIX")

    private fun tempFile(conversationId: Uuid): File = File(root, "$conversationId$DRAFT_TEMP_SUFFIX")
}

/**
 * 恢复草稿的判定结果。
 *
 * 每条结果都带着 `closedAt`：草稿最后一帧的落盘时刻。进程死时正在写的那段思考按它收尾——
 * 那是进程最后一个活着的时刻，误差不超过 `DRAFT_MIN_INTERVAL_MS`。
 */
internal sealed interface DraftRestore {
    /** 节点还在：用草稿的内容覆盖它当前这条消息的 parts */
    data class ReplaceParts(
        val nodeId: Uuid,
        val messageId: Uuid,
        val parts: List<UIMessagePart>,
        val closedAt: Instant,
    ) : DraftRestore

    /** 节点已经不在会话里（这条回复还没落过库）：把草稿作为助手消息追加到末尾 */
    data class AppendMessage(
        val nodeId: Uuid,
        val messageId: Uuid,
        val parts: List<UIMessagePart>,
        val closedAt: Instant,
    ) : DraftRestore

    /** 草稿比会话旧，或者不比会话里的长：丢掉 */
    data object Discard : DraftRestore
}

/**
 * 判断这份草稿还有没有用：
 * - 比会话里最后一条消息还旧的草稿不管（那一轮后来的内容已经落库了）；
 * - 节点还在、且草稿比节点当前的消息长才覆盖，否则说明库里的更完整；
 * - 节点不在了就补一条助手消息，生成被杀时这条回复还没进过数据库。
 */
internal fun decideDraftRestore(
    draft: Draft,
    conversation: Conversation,
    timeZone: TimeZone = TimeZone.currentSystemDefault(),
): DraftRestore {
    val lastMessageAt = conversation.messageNodes
        .lastOrNull()
        ?.messages
        ?.maxOfOrNull { it.createdAt.toInstant(timeZone).toEpochMilliseconds() }
    if (lastMessageAt != null && draft.updatedAt < lastMessageAt) return DraftRestore.Discard

    val closedAt = Instant.fromEpochMilliseconds(draft.updatedAt)
    val node = conversation.messageNodes.lastOrNull { it.id == draft.nodeId }
        ?: return DraftRestore.AppendMessage(draft.nodeId, draft.messageId, draft.parts, closedAt)
    val message = node.messages.firstOrNull { it.id == draft.messageId }
        ?: node.messages.getOrNull(node.selectIndex)
        ?: return DraftRestore.AppendMessage(draft.nodeId, draft.messageId, draft.parts, closedAt)

    return if (draft.parts.textLength() > message.parts.textLength()) {
        DraftRestore.ReplaceParts(node.id, message.id, draft.parts, closedAt)
    } else {
        DraftRestore.Discard
    }
}

/**
 * 把判定结果落到会话上：只换 parts 或者补一条消息，清单归属、分支选择等其它字段都不动。
 *
 * 草稿的最后一帧停在进程被杀的那一刻，里面正在写的那段思考还挂着 `finishedAt = null`。
 * 原样搬回来的话界面会把它当成一直在写、耗时跟着现在的时间往上涨，所以搬的时候按草稿的
 * 落盘时刻收尾——这一轮确实断在这里，不是还在跑。
 */
internal fun Conversation.applyDraftRestore(restore: DraftRestore): Conversation = when (restore) {
    DraftRestore.Discard -> this
    is DraftRestore.ReplaceParts -> {
        val parts = restore.parts.closeReasoning(restore.closedAt)
        copy(
            messageNodes = messageNodes.map { node ->
                if (node.id != restore.nodeId) {
                    node
                } else {
                    node.copy(messages = node.messages.map { message ->
                        if (message.id == restore.messageId) message.copy(parts = parts) else message
                    })
                }
            }
        )
    }

    is DraftRestore.AppendMessage -> copy(
        messageNodes = messageNodes + MessageNode(
            id = restore.nodeId,
            messages = listOf(
                UIMessage(
                    id = restore.messageId,
                    role = MessageRole.ASSISTANT,
                    parts = restore.parts.closeReasoning(restore.closedAt),
                )
            ),
        )
    )
}

/** 草稿里已经写了多少正文，用来和会话里的那份比长短 */
internal fun List<UIMessagePart>.textLength(): Int = sumOf { part ->
    when (part) {
        is UIMessagePart.Text -> part.text.length
        is UIMessagePart.Reasoning -> part.reasoning.length
        else -> 0
    }
}
