package me.rerere.rikkahub.ui.pages.home

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.insertSeparators
import androidx.paging.map
import java.time.LocalDate
import java.time.ZoneId
import kotlin.uuid.Uuid
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import me.rerere.rikkahub.R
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
    val dates: ClosedRange<LocalDate>? = null,
    val history: Boolean = false,
    val byFolder: Boolean = false,
    val ascending: Boolean = false,
) {
    val filtered get() = assistantId != null || unreadOnly || dates != null
    val recentOnly get() = !history && !filtered
}

class HomeVM(
    private val context: Application,
    private val settingsStore: SettingsStore,
    private val conversationRepo: ConversationRepository,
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

    private val order = settingsStore.settingsFlow.map { it.displaySetting.conversationSortOrder }
        .distinctUntilChanged()
    private val today = MutableStateFlow(LocalDate.now())
    internal fun refreshDay() { today.value = LocalDate.now() }

    internal val hasOlder = combine(order, today, filter) { order, day, filter ->
        if (filter.recentOnly) order to day.minusDays(6).midnight() else null
    }.distinctUntilChanged().flatMapLatest { cutoff ->
        if (cutoff == null) flowOf(false) else conversationRepo.hasOlderChats(cutoff.first, cutoff.second)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    // 角标按条数计，分页仅在筛选范围变化时重建。
    val conversations: Flow<PagingData<ConversationListItem>> = combine(
        order, filter, unread, today,
    ) { order, filter, ids, day ->
        Triple(order to day, filter, if (filter.unreadOnly) ids.toSet() else null)
    }.distinctUntilChanged()
        .flatMapLatest { (clock, filter, unreadIds) ->
            val (sortOrder, day) = clock
            val dates = filter.dates ?: if (filter.recentOnly) day.minusDays(6)..day else null
            conversationRepo.getAllConversationsPaging(
                start = dates?.start?.midnight() ?: Long.MIN_VALUE,
                endExclusive = dates?.endInclusive?.plusDays(1)?.midnight() ?: Long.MAX_VALUE,
                byFolder = filter.byFolder,
                ascending = filter.ascending,
                assistantId = filter.assistantId,
                folderId = filter.folderId,
                unfiledOnly = filter.unfiledOnly,
                unreadIds = unreadIds,
                sortOrder = sortOrder,
            ).map { pagingData ->
                if (filter.byFolder) pagingData.withFolderHeaders()
                else pagingData.withConversationHeaders(sortOrder) { context.conversationDateLabel(it) }
            }
        }
        .cachedIn(viewModelScope)

    private fun LocalDate.midnight() = atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun PagingData<Conversation>.withFolderHeaders() = map { ConversationListItem.Item(it) }
        .insertSeparators<ConversationListItem.Item, ConversationListItem> { before, after ->
            val chat = after?.conversation ?: return@insertSeparators null
            val previous = before?.conversation
            when {
                chat.isPinned -> if (previous == null) ConversationListItem.PinnedHeader else null
                previous != null && !previous.isPinned && previous.folderId == chat.folderId -> null
                else -> ConversationListItem.FolderHeader(
                    folderId = chat.folderId,
                    label = chat.folderId?.let { folderRepository.getFolderById(it)?.name }
                        ?: context.getString(R.string.chat_page_folder_unfiled),
                    count = 0,
                )
            }
        }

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

    fun renameConversation(conversation: Conversation, title: String) {
        viewModelScope.launch { chatService.updateTitle(conversation.id, title) }
    }

    fun moveConversationToAssistant(conversation: Conversation, assistantId: Uuid) {
        viewModelScope.launch { chatService.moveConversationToAssistant(conversation.id, assistantId) }
    }

    fun moveConversationToFolder(conversation: Conversation, folderId: Uuid?) {
        viewModelScope.launch { chatService.moveConversationToFolder(conversation.id, folderId) }
    }

    fun deleteConversations(conversations: List<Conversation>) {
        viewModelScope.launch {
            conversations.forEach { chatService.deleteConversation(it.id) }
        }
    }
}
