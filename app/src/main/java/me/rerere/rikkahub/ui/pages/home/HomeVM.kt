package me.rerere.rikkahub.ui.pages.home

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import kotlin.uuid.Uuid
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.data.repository.FolderRepository
import me.rerere.rikkahub.service.ChatService
import me.rerere.rikkahub.ui.pages.assistant.moveAssistant
import me.rerere.rikkahub.ui.pages.chat.ConversationListItem
import me.rerere.rikkahub.ui.pages.chat.conversationDateLabel
import me.rerere.rikkahub.ui.pages.chat.withConversationHeaders

internal data class HomeFilter(
    val assistantId: Uuid? = null,
    val folderId: Uuid? = null,
    val unfiledOnly: Boolean = false,
    val unreadOnly: Boolean = false,
)

class HomeVM(
    private val context: Application,
    private val settingsStore: SettingsStore,
    conversationRepo: ConversationRepository,
    private val chatService: ChatService,
    private val folderRepository: FolderRepository,
) : ViewModel() {
    private val selection = MutableStateFlow(HomeFilter())
    internal val filter = selection.asStateFlow()

    internal fun setFilter(value: HomeFilter) {
        selection.value = value
    }

    fun foldersOfAssistant(id: Uuid) = folderRepository.getFoldersOfAssistant(id)

    private val approvals = chatService.approvals
    private val unread = combine(approvals.pending, approvals.results) { pending, results ->
        (pending.filterNot { it.dismissed } + results).map { it.conversationId }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val unreadCount = unread.map { it.size }.stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    // 角标按条数计，分页仅在筛选范围变化时重建。
    val conversations: Flow<PagingData<ConversationListItem>> = combine(
        settingsStore.settingsFlow.map { it.displaySetting.conversationSortOrder }.distinctUntilChanged(),
        filter,
        unread,
    ) { order, filter, ids ->
        Triple(order, filter, if (filter.unreadOnly) ids.toSet() else null)
    }.distinctUntilChanged()
        .flatMapLatest { (sortOrder, filter, unreadIds) ->
            conversationRepo.getAllConversationsPaging(
                assistantId = filter.assistantId,
                folderId = filter.folderId,
                unfiledOnly = filter.unfiledOnly,
                unreadIds = unreadIds,
                sortOrder = sortOrder,
            ).map { pagingData ->
                pagingData.withConversationHeaders(sortOrder) { context.conversationDateLabel(it) }
            }
        }
        .cachedIn(viewModelScope)

    // 正在生成回复的会话
    val generatingIds: StateFlow<Set<Uuid>> = chatService.getConversationJobs()
        .map { it.keys }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    fun moveAssistant(from: Uuid, to: Uuid, visibleIds: Set<Uuid>?) {
        viewModelScope.launch {
            settingsStore.update { it.moveAssistant(from, to, visibleIds) }
        }
    }

    fun togglePinned(conversation: Conversation) {
        viewModelScope.launch { chatService.toggleConversationPinned(conversation.id) }
    }

    fun toggleArchive(conversation: Conversation) {
        viewModelScope.launch { chatService.setConversationArchived(conversation.id, !conversation.isArchived) }
    }

    fun regenerateTitle(conversation: Conversation) {
        viewModelScope.launch { chatService.generateTitle(conversation.id, force = true) }
    }

    fun deleteConversation(conversation: Conversation) {
        viewModelScope.launch { chatService.deleteConversation(conversation.id) }
    }
}
