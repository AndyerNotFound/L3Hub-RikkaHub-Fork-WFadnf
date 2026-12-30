package me.rerere.rikkahub.ui.pages.home

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.insertSeparators
import androidx.paging.map
import java.time.LocalDate
import java.time.ZoneId
import kotlin.uuid.Uuid
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.ConversationSortOrder
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.files.ChatDraftStore
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.data.repository.FolderRepository
import me.rerere.rikkahub.service.ChatService
import me.rerere.rikkahub.ui.pages.chat.ConversationListItem
import me.rerere.rikkahub.ui.pages.chat.conversationDateLabel
import me.rerere.rikkahub.ui.pages.chat.withConversationHeaders

internal data class HomeFilter(
    val assistantId: Uuid? = null,
    val assistantTagIds: Set<Uuid> = emptySet(),
    val folderId: Uuid? = null,
    val unfiledOnly: Boolean = false,
    val unreadOnly: Boolean = false,
    val showSubAgentConversations: Boolean = false,
    val dates: ClosedRange<LocalDate>? = null,
    val history: Boolean = false,
    val byFolder: Boolean = false,
    val ascending: Boolean = false,
) {
    // 切换可见性不应顺带放开最近七天的时间范围。
    private val narrowed get() = assistantTagIds.isNotEmpty() || folderId != null || unfiledOnly || unreadOnly || dates != null
    val filtered get() = narrowed || showSubAgentConversations
    val recentOnly get() = !history && !narrowed
}

internal fun resolveHomeAssistantId(settings: Settings, latestConversationAssistantId: Uuid?): Uuid? {
    val validIds = settings.assistants.mapTo(mutableSetOf()) { it.id }
    return latestConversationAssistantId?.takeIf { it in validIds }
        ?: settings.assistantId.takeIf { it in validIds }
        ?: settings.assistants.firstOrNull()?.id
}

internal fun sortAssistantsByConversationOrder(assistants: List<Assistant>, orderedIds: List<Uuid>): List<Assistant> {
    val ranks = orderedIds.withIndex().associate { (index, id) -> id to index }
    return assistants.sortedBy { ranks[it.id] ?: Int.MAX_VALUE }
}

internal fun assistantIdsMatchingFilter(assistants: List<Assistant>, filter: HomeFilter): Set<Uuid> =
    assistants.asSequence()
        .filter { filter.assistantId == null || it.id == filter.assistantId }
        .filter { filter.assistantTagIds.isEmpty() || it.tags.containsAll(filter.assistantTagIds) }
        .mapTo(linkedSetOf()) { it.id }

private data class HomeConversationQuery(
    val order: me.rerere.rikkahub.data.datastore.ConversationSortOrder,
    val day: LocalDate,
    val filter: HomeFilter,
    val unreadIds: Set<Uuid>?,
    val assistantIds: Set<Uuid>,
)

class HomeVM(
    private val context: Application,
    private val settingsStore: SettingsStore,
    private val conversationRepo: ConversationRepository,
    private val chatService: ChatService,
    private val folderRepository: FolderRepository,
    draftStore: ChatDraftStore,
) : ViewModel() {
    private val selection = MutableStateFlow(HomeFilter())
    private val showSubAgents = selection.map { it.showSubAgentConversations }.distinctUntilChanged()
    private val assistants = settingsStore.settingsFlow.map { it.assistants }.distinctUntilChanged()
    internal val defaultAssistantId: StateFlow<Uuid?> = combine(
        settingsStore.settingsFlow,
        showSubAgents.flatMapLatest { conversationRepo.getLatestConversationAssistantId(it) },
    ) { settings, latest -> resolveHomeAssistantId(settings, latest) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    internal val filter: StateFlow<HomeFilter> = combine(selection, assistants, defaultAssistantId) { value, list, preferred ->
        val selected = value.assistantId?.takeIf { id -> list.any { it.id == id } } ?: preferred
        value.copy(assistantId = selected)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, HomeFilter())

    internal fun setFilter(value: HomeFilter) {
        selection.value = value
    }

    fun foldersOfAssistant(id: Uuid) = folderRepository.getFoldersOfAssistant(id)

    private val approvals = chatService.approvals
    private val unread = combine(approvals.pending, approvals.results) { pending, results ->
        (pending.filterNot { it.dismissed } + results).map { it.conversationId }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val unreadCount = combine(unread, showSubAgents) { ids, show -> ids to show }
        .flatMapLatest { (ids, show) ->
            conversationRepo.observeUnarchivedOwners(ids.toSet(), show).map { owners ->
                ids.count { it in owners.owners }
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    private val order = settingsStore.settingsFlow.map { it.displaySetting.conversationSortOrder }
        .distinctUntilChanged()
    internal val assistantOrder: StateFlow<List<Uuid>> = combine(
        order,
        filter.map { it.ascending }.distinctUntilChanged(),
        showSubAgents,
    ) { sortOrder, ascending, show -> Triple(sortOrder, ascending, show) }
        .flatMapLatest { (sortOrder, ascending, show) ->
            conversationRepo.getAssistantIdsByConversationOrder(sortOrder, ascending, show)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    private val today = MutableStateFlow(LocalDate.now())
    internal fun refreshDay() { today.value = LocalDate.now() }

    internal val hasOlder = combine(order, today, filter, assistants) { order, day, filter, assistants ->
        val matchingIds = assistantIdsMatchingFilter(assistants, filter)
        if (filter.recentOnly && matchingIds.isNotEmpty()) {
            conversationRepo.hasOlderChats(order, day.minusDays(6).midnight(), matchingIds, filter.showSubAgentConversations)
        } else flowOf(false)
    }.flatMapLatest { it }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    // Each visible transition page queries its own filter snapshot so the outgoing list keeps old data.
    internal fun conversationsForFilter(queryFilter: HomeFilter): Flow<PagingData<ConversationListItem>> = combine(
        order, unread, today, assistants,
    ) { order, ids, day, assistants ->
        val scoped = queryFilter
        HomeConversationQuery(
            order = order,
            day = day,
            filter = scoped,
            unreadIds = if (scoped.unreadOnly) ids.toSet() else null,
            assistantIds = assistantIdsMatchingFilter(assistants, scoped),
        )
    }.distinctUntilChanged()
        .flatMapLatest { query ->
            val dates = query.filter.dates ?: if (query.filter.recentOnly) {
                query.day.minusDays(6)..query.day
            } else null
            conversationRepo.getAllConversationsPaging(
                start = dates?.start?.midnight() ?: Long.MIN_VALUE,
                endExclusive = dates?.endInclusive?.plusDays(1)?.midnight() ?: Long.MAX_VALUE,
                byFolder = query.filter.byFolder,
                ascending = query.filter.ascending,
                assistantIds = query.assistantIds,
                showSubAgents = query.filter.showSubAgentConversations,
                folderId = query.filter.folderId,
                unfiledOnly = query.filter.unfiledOnly,
                unreadIds = query.unreadIds,
                sortOrder = query.order,
            ).map { pagingData ->
                if (query.filter.byFolder) pagingData.withFolderHeaders()
                else pagingData.withConversationHeaders(query.order) { context.conversationDateLabel(it) }
            }
        }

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

    // Not tied to the loaded page, visibility of a row, or the current folder/date filter.
    internal val assistantStatuses = combine(
        approvals.pending, chatService.errors, generatingIds, draftStore.observeEditingIds(),
    ) { pending, errors, running, editing ->
        HomeAssistantStatus(
            awaiting = pending.mapTo(mutableSetOf()) { it.conversationId },
            failed = currentHomeFailures(errors, chatService::generationStartIfLoaded),
            running = running,
            editing = editing,
        )
    }.distinctUntilChanged().combine(showSubAgents) { status, show -> status to show }
        .flatMapLatest { (status, show) ->
            conversationRepo.observeUnarchivedOwners(status.ids, show).map { owners ->
                status.byAssistant(owners.owners)
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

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

    fun moveConversations(rows: List<Conversation>, assistantId: Uuid, folderId: Uuid?, newFolderName: String?) {
        viewModelScope.launch {
            chatService.moveConversations(rows, assistantId, folderId, newFolderName)
        }
    }

    fun deleteConversations(conversations: List<Conversation>) {
        viewModelScope.launch {
            conversations.forEach { chatService.deleteConversation(it.id) }
        }
    }
}
