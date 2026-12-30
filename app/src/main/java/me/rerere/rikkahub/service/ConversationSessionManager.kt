package me.rerere.rikkahub.service

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import me.rerere.rikkahub.data.model.Conversation
import kotlin.uuid.Uuid

/** Owns runtime sessions; loading and message dispatch belong to ChatService, persistence goes through [ConversationStore]. */
class ConversationSessionManager(
    private val scope: CoroutineScope,
    private val store: ConversationStore,
    private val createInitialConversation: (Uuid) -> Conversation,
    private val onGenerationFinished: (ConversationSession, Throwable?, SessionActivity?) -> Unit,
    // 会话没有页面引用也不在生成，被回收了
    private val onSessionRemoved: (Uuid) -> Unit = {},
) {
    private val lock = Any()
    private val sessions = MutableStateFlow<Map<Uuid, ConversationSession>>(emptyMap())
    internal val approvals = ApprovalNotices()
    private val observers = mutableMapOf<Uuid, Job>()

    fun get(conversationId: Uuid): ConversationSession? = sessions.value[conversationId]

    fun snapshot(): List<ConversationSession> = sessions.value.values.toList()

    fun getOrCreate(conversationId: Uuid): ConversationSession = synchronized(lock) {
        get(conversationId)?.let { return it }
        lateinit var session: ConversationSession
        session = ConversationSession(
            id = conversationId,
            initial = createInitialConversation(conversationId),
            scope = scope,
            store = store,
            onIdle = { removeIfIdle(session) },
            onGenerationFinished = { id, cause, activity ->
                if (get(id) === session) onGenerationFinished(session, cause, activity)
            },
        )
        // Publish the actual registry, so collectors never observe a version before insertion.
        sessions.value = sessions.value + (conversationId to session)
        observers[conversationId] = scope.launch(Dispatchers.Default) {
            session.state.collect { chat ->
                if (synchronized(session) { session.isInitialized }) {
                    synchronized(lock) {
                        if (get(conversationId) === session && session.state.value === chat) approvals.refresh(chat)
                    }
                }
            }
        }
        session
    }

    fun acquire(conversationId: Uuid): ConversationSession = synchronized(lock) {
        getOrCreate(conversationId).also { it.acquire() }
    }

    fun release(conversationId: Uuid) {
        get(conversationId)?.release()
    }

    suspend fun <T> withSession(
        conversationId: Uuid,
        block: suspend (ConversationSession) -> T,
    ): T {
        val session = acquire(conversationId)
        try {
            return block(session)
        } finally {
            session.release()
        }
    }

    fun launchWithSession(
        conversationId: Uuid,
        block: suspend (ConversationSession) -> Unit,
    ): Job = scope.launch { withSession(conversationId, block) }

    internal fun removeIfIdle(session: ConversationSession) {
        val removed = synchronized(lock) {
            if (get(session.id) !== session || session.isInUse) return
            observers.remove(session.id)?.cancel()
            if (session.isInitialized) approvals.refresh(session.state.value)
            sessions.value = sessions.value - session.id
            session
        }
        // Job completion can call back into the registry; never hold its lock during cleanup.
        removed.cleanup()
        onSessionRemoved(removed.id)
    }

    fun cleanup() {
        val removed = synchronized(lock) {
            observers.values.forEach { it.cancel() }
            observers.clear()
            snapshot().also { sessions.value = emptyMap() }
        }
        removed.forEach { it.cleanup() }
    }

    fun getConversationFlow(conversationId: Uuid): StateFlow<Conversation> =
        getOrCreate(conversationId).state

    fun getProcessingStatusFlow(conversationId: Uuid): StateFlow<String?> =
        getOrCreate(conversationId).processingStatus

    fun getReplyMessageIdFlow(conversationId: Uuid): StateFlow<Uuid?> =
        getOrCreate(conversationId).replyMessageId

    fun getGenerationStartedAtFlow(conversationId: Uuid): StateFlow<Long?> =
        getOrCreate(conversationId).generationStartedAt

    fun getInboxFlow(conversationId: Uuid): StateFlow<InboxState> =
        getOrCreate(conversationId).inbox.state

    // 只观察已有会话；浏览任务树不能创建会话或阻止空闲会话回收。
    internal fun observeSession(conversationId: Uuid): Flow<ConversationSession?> =
        sessions.map { it[conversationId] }.distinctUntilChanged()

    fun getGenerationJobStateFlow(conversationId: Uuid): Flow<Job?> =
        observeSession(conversationId).flatMapLatest { session ->
            session?.generationJob ?: flowOf(null)
        }

    fun getActivityFlow(conversationId: Uuid): Flow<SessionActivity?> =
        observeSession(conversationId).flatMapLatest { session ->
            session?.activity ?: flowOf(null)
        }

    fun getConversationJobs(): Flow<Map<Uuid, Job?>> = sessions.flatMapLatest { current ->
        if (current.isEmpty()) {
            flowOf(emptyMap())
        } else {
            combine(current.values.map { session ->
                session.generationJob.map { session.id to it }
            }) { pairs ->
                pairs.filter { it.second != null }.toMap()
            }
        }
    }
}
