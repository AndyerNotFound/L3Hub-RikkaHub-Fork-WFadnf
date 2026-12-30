package me.rerere.rikkahub.service

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.isEmptyInputMessage
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.Guidance
import me.rerere.rikkahub.data.model.GuidanceMode
import me.rerere.rikkahub.data.model.localFileUrls
import kotlin.uuid.Uuid

/** 收件箱里等待发给模型的一项 */
sealed interface InboxItem {
    val id: Uuid
}

/** 用户输入：等当前这一轮结束后各自开一轮 */
data class QueuedMessage(
    override val id: Uuid = Uuid.random(),
    val parts: List<UIMessagePart>,
    val answer: Boolean = true,
    val isEditing: Boolean = false,
    // 关闭消息队列时提交的消息：只在收件箱里过渡到派发，界面别把它当成「排队中」。
    // 它照样可能碰上等审批，由 dispatchInbox 在关闭队列时整体放行（新一轮开头会取消待审批的工具）
    val sentWithoutQueue: Boolean = false,
    // Optional in-memory observer; null result means the queued message was withdrawn.
    val reply: CompletableDeferred<String?>? = null,
    /** 由子代理运行时写入的追踪标签：标识这条输入属于哪次工具调用，用于同步等待与通知去重 */
    val originTag: String? = null,
    /** 与本条消息一起排队、移动或撤回；不能让后进队的选模请求提前影响当前轮。 */
    val subAgentModelId: Uuid? = null,
) : InboxItem

/**
 * 运行时事件，例如后台命令结束：正在生成时在下一步请求模型前插进这一轮，空闲时单独开一轮。
 * [key] 标识事件来源，来源可以据此撤回已经不需要发送的通知。
 *
 * 后台工具调用这类非即时任务的结果走这里：它不打断正在生成的这一轮，只在上文要回传给
 * 上游模型时（也就是下一次请求之前）插入。
 */
data class QueuedNotice(
    override val id: Uuid = Uuid.random(),
    val key: String,
    val notice: UIMessagePart.Notice,
    /** 事件来源，仅用于识别运行时通知类型 */
    val origin: NoticeOrigin = NoticeOrigin.RUNTIME,
) : InboxItem

/** 重试、裸续跑可以共享同一个 user 消息，不能用会话 ID 或用户轮数去重。 */
internal fun subAgentNoticeKey(childConversationId: Uuid, turnId: Uuid): String =
    "sub_agent:$childConversationId:$turnId"

internal enum class ResultReadState { UNREAD, READ }

/** 收件箱事件的来源，只用于展示与统计，不参与排序 */
enum class NoticeOrigin {
    /** 后台命令结束 */
    BACKGROUND_SHELL,

    /** 子代理任务回传 */
    SUB_AGENT,

    /** 其它运行时事件 */
    RUNTIME,
}

data class InboxState(
    val items: List<InboxItem> = emptyList(),
    val paused: Boolean = false,
    /** 生效中的引导，按加入顺序；单轮的插入一次后自动移除 */
    val guidances: List<Guidance> = emptyList(),
) {
    val messages: List<QueuedMessage> get() = items.filterIsInstance<QueuedMessage>()
    val notices: List<QueuedNotice> get() = items.filterIsInstance<QueuedNotice>()
}

/** 收件箱决定的下一轮 */
sealed interface InboxTurn {
    /** 发送这条用户输入；要回复时等待中的通知存成它之前的节点 */
    data class Message(val message: QueuedMessage) : InboxTurn

    /** 只有通知在等，单独开一轮；通知在开始时用 [ConversationInbox.takeNotices] 取 */
    data object Notices : InboxTurn
}

internal fun unreferencedQueuedAttachmentUrls(
    previous: QueuedMessage,
    conversations: List<Conversation>,
    pendingMessages: List<QueuedMessage>,
): Set<String> {
    val retainedParts = conversations.flatMap { conversation ->
        conversation.messageNodes.flatMap { node -> node.messages.flatMap { it.parts } }
    } + pendingMessages.flatMap { it.parts }
    return previous.parts.localFileUrls() - retainedParts.localFileUrls()
}

/** Pending input is kept outside conversation history until dispatched. */
class MessageQueuePausedException : IllegalStateException()

/**
 * 会话收件箱：等待发给模型的用户输入和运行时事件，进入会话历史之前都放在这里。
 *
 * 暂停只挡住开始新的一轮；正在进行的一轮仍然会在步骤之间取走通知。
 */
class ConversationInbox {
    private val mutableState = MutableStateFlow(InboxState())
    val state = mutableState.asStateFlow()

    // 同一个监视器串行化占用、入箱、取件与标记。只留结果键，不在会话历史之外再缓存正文。
    private val toolBlocks = mutableSetOf<Any>()
    private val resultStates = mutableMapOf<String, ResultReadState>()

    /** 只挡自动派发，不持锁执行工具、不拦生产者、不改变用户 pause/resume。重复归还安全。 */
    @Synchronized
    internal fun blockForTools(): AutoCloseable {
        val token = Any()
        toolBlocks.add(token)
        return AutoCloseable { synchronized(this) { toolBlocks.remove(token) } }
    }

    @Synchronized
    internal fun resultReadState(key: String): ResultReadState? = resultStates[key]

    /** 一个任务的一次终态只投递一次；同一结果的重放不能覆盖未读或复活已读。 */
    @Synchronized
    internal fun postResult(key: String, notice: UIMessagePart.Notice, origin: NoticeOrigin): Boolean {
        if (key in resultStates) return false
        resultStates[key] = ResultReadState.UNREAD
        post(key, notice, origin)
        return true
    }

    @Synchronized
    fun enqueue(
        parts: List<UIMessagePart>,
        answer: Boolean = true,
        reply: CompletableDeferred<String?>? = null,
        sentWithoutQueue: Boolean = false,
        originTag: String? = null,
        subAgentModelId: Uuid? = null,
    ) {
        if (parts.isEmptyInputMessage()) {
            reply?.complete(null)
            return
        }
        mutableState.value = state.value.copy(
            items = state.value.items + QueuedMessage(
                parts = parts.toList(),
                answer = answer,
                reply = reply,
                sentWithoutQueue = sentWithoutQueue,
                originTag = originTag,
                subAgentModelId = subAgentModelId,
            ),
        )
    }

    /** 插话用：插到队首，生成任务结束后第一个被派发 */
    @Synchronized
    fun enqueueFirst(
        parts: List<UIMessagePart>,
        answer: Boolean = true,
        reply: CompletableDeferred<String?>? = null,
        originTag: String? = null,
        subAgentModelId: Uuid? = null,
    ) {
        if (parts.isEmptyInputMessage()) {
            reply?.complete(null)
            return
        }
        mutableState.value = state.value.copy(
            items = listOf(
                QueuedMessage(
                    parts = parts.toList(), answer = answer, reply = reply,
                    originTag = originTag, subAgentModelId = subAgentModelId,
                )
            ) + state.value.items,
        )
    }

    /** 放入一条通知；同一来源已有没发出的通知时原地替换 */
    @Synchronized
    fun post(key: String, notice: UIMessagePart.Notice, origin: NoticeOrigin = NoticeOrigin.RUNTIME) {
        val items = state.value.items
        val index = items.indexOfFirst { it is QueuedNotice && it.key == key }
        mutableState.value = state.value.copy(
            items = if (index == -1) {
                items + QueuedNotice(key = key, notice = notice, origin = origin)
            } else {
                items.toMutableList().apply {
                    set(index, (get(index) as QueuedNotice).copy(notice = notice, origin = origin))
                }
            },
        )
    }

    /** 撤回还没发出的通知；已经发出的不受影响 */
    @Synchronized
    fun withdraw(key: String) {
        forgetPendingResult(key)
        mutableState.value = state.value.copy(
            items = state.value.items.filterNot { it is QueuedNotice && it.key == key },
        )
    }

    /** 按前缀撤回还没发出的通知（例如 stop/interrupt 时清掉还没被消费的子代理插话通知） */
    @Synchronized
    fun withdrawByPrefix(prefix: String) {
        val matches = state.value.notices.filter { it.key.startsWith(prefix) }
        if (matches.isEmpty()) return
        matches.forEach { forgetPendingResult(it.key) }
        mutableState.value = state.value.copy(
            items = state.value.items.filterNot { it is QueuedNotice && it.key.startsWith(prefix) },
        )
    }

    /**
     * 取出下一轮：先发用户输入，只剩通知时单独开一轮。
     * 正在编辑的队首挡住后面的用户输入，但不挡通知。
     */
    @Synchronized
    fun takeNext(): InboxTurn? {
        val current = state.value
        if (current.paused || toolBlocks.isNotEmpty()) return null
        val head = current.messages.firstOrNull()
        if (head != null && !head.isEditing) {
            mutableState.value = current.copy(items = current.items.filterNot { it.id == head.id })
            return InboxTurn.Message(head)
        }
        return InboxTurn.Notices.takeIf { current.notices.isNotEmpty() }
    }

    /** 取出全部通知，按放入顺序；不受暂停影响 */
    @Synchronized
    fun takeNotices(): List<UIMessagePart.Notice> = takeNoticesWithKeys().map { it.notice }

    /** 唯一自动读取入口。takeNext 只是调度探测，回读走原始会话/日志，均不消费结果。 */
    @Synchronized
    fun takeNoticesWithKeys(): List<QueuedNotice> {
        if (toolBlocks.isNotEmpty()) return emptyList()
        val current = state.value
        val notices = current.notices
        if (notices.isEmpty()) return emptyList()
        val taken = notices.filter { item ->
            when (resultStates[item.key]) {
                null -> true // 普通通知、父代理插话等不参与结果去重
                ResultReadState.READ -> false
                ResultReadState.UNREAD -> {
                    resultStates[item.key] = ResultReadState.READ
                    true
                }
            }
        }
        mutableState.value = current.copy(items = current.items.filterNot { it is QueuedNotice })
        return taken
    }

    /** 归档、删除等丢弃路径不是模型读取，不能把未投递的结果标成已读。 */
    @Synchronized
    internal fun discardNotices() {
        val current = state.value
        current.notices.forEach { forgetPendingResult(it.key) }
        mutableState.value = current.copy(items = current.items.filterNot { it is QueuedNotice })
    }

    private fun forgetPendingResult(key: String) {
        if (resultStates[key] == ResultReadState.UNREAD) resultStates.remove(key)
    }

    /** 加入一条引导；单轮和多轮的区别只在取出时 */
    @Synchronized
    fun addGuidance(guidance: Guidance) {
        if (guidance.content.isBlank()) return
        mutableState.value = state.value.copy(guidances = state.value.guidances + guidance)
    }

    /** 切换某条引导的生效方式；找不到时什么也不做 */
    @Synchronized
    fun setGuidanceMode(id: Uuid, mode: GuidanceMode) {
        val current = state.value
        if (current.guidances.none { it.id == id && it.mode != mode }) return
        mutableState.value = current.copy(
            guidances = current.guidances.map { if (it.id == id) it.copy(mode = mode) else it },
        )
    }

    /** 用户手动取消一条引导 */
    @Synchronized
    fun removeGuidance(id: Uuid) {
        val current = state.value
        if (current.guidances.none { it.id == id }) return
        mutableState.value = current.copy(guidances = current.guidances.filterNot { it.id == id })
    }

    /**
     * 取出这一批要插入的引导，并把单轮的从收件箱删掉。
     * 多轮的留在原处，下一次工具批次再取一遍——「插入后继续生效」就是这里。
     *
     * [includeRepeating] 为 false 时只取单轮的：引导的插入间隔没到，多轮的这一批先不动，
     * 但单轮的一次指令不该陪着一起等。
     */
    @Synchronized
    fun takeGuidances(includeRepeating: Boolean = true): List<Guidance> {
        val current = state.value
        if (current.guidances.isEmpty()) return emptyList()
        val taken = current.guidances.filter { includeRepeating || it.mode == GuidanceMode.SINGLE }
        if (taken.isEmpty()) return emptyList()
        val takenIds = taken.mapTo(HashSet()) { it.id }
        val remaining = current.guidances.filter { guidance ->
            when {
                guidance.id !in takenIds -> true
                // 多轮的取走后放回去，单轮的取走即删
                else -> guidance.mode == GuidanceMode.REPEAT && includeRepeating
            }
        }
        mutableState.value = current.copy(guidances = remaining)
        return taken
    }

    // Resolve both drag keys against the current queue. A dispatch may have removed either one.
    @Synchronized
    fun moveMessage(fromId: Uuid, toId: Uuid): Boolean {
        val current = state.value
        val messages = current.messages.toMutableList()
        val from = messages.indexOfFirst { it.id == fromId }
        val to = messages.indexOfFirst { it.id == toId }
        if (from < 0 || to < 0 || from == to) return false
        if (messages.subList(minOf(from, to), maxOf(from, to) + 1).any { it.isEditing }) return false
        messages.add(to, messages.removeAt(from))
        val ordered = messages.iterator()
        mutableState.value = current.copy(items = current.items.map {
            if (it is QueuedMessage) ordered.next() else it
        })
        return true
    }

    @Synchronized
    fun remove(id: Uuid): InboxItem? {
        val removed = state.value.items.find { it.id == id } ?: return null
        if (removed is QueuedNotice) forgetPendingResult(removed.key)
        mutableState.value = state.value.copy(items = state.value.items.filterNot { it.id == id })
        (removed as? QueuedMessage)?.reply?.complete(null)
        return removed
    }

    @Synchronized
    fun beginEdit(id: Uuid): QueuedMessage? {
        val message = state.value.messages.find { it.id == id && !it.isEditing } ?: return null
        mutableState.value = state.value.copy(
            items = state.value.items.map { if (it.id == id) message.copy(isEditing = true) else it },
        )
        return message
    }

    @Synchronized
    fun finishEdit(id: Uuid, parts: List<UIMessagePart>? = null): QueuedMessage? {
        if (parts != null && parts.isEmptyInputMessage()) return null
        val previous = state.value.messages.find { it.id == id } ?: return null
        mutableState.value = state.value.copy(
            items = state.value.items.map {
                if (it.id == id) {
                    previous.copy(parts = parts?.toList() ?: previous.parts, isEditing = false)
                } else {
                    it
                }
            },
        )
        // 取消编辑只释放占位，不能清理原附件。
        return previous.takeIf { parts != null }
    }

    @Synchronized
    fun pause() {
        mutableState.value = state.value.copy(paused = true)
        state.value.messages.forEach { it.reply?.completeExceptionally(MessageQueuePausedException()) }
    }

    fun failReplyWaiters(message: String) {
        state.value.messages.forEach {
            it.reply?.completeExceptionally(IllegalStateException(message))
        }
    }

    @Synchronized
    fun resume() {
        mutableState.value = state.value.copy(paused = false)
    }
}
