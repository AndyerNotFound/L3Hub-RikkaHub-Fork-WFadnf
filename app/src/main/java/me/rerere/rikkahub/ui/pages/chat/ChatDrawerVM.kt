package me.rerere.rikkahub.ui.pages.chat

import android.app.Application
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.MemoryConsolidationScheduler
import me.rerere.rikkahub.data.ai.MemoryConsolidationStatus
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.datastore.getCurrentAssistant
import me.rerere.rikkahub.data.db.entity.WorkspaceEntity
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.data.repository.FolderRepository
import me.rerere.rikkahub.data.repository.WorkspaceRepository
import me.rerere.rikkahub.data.repository.memoryId
import me.rerere.rikkahub.service.ChatService
import me.rerere.rikkahub.ui.hooks.readStringSetPreference
import me.rerere.rikkahub.ui.hooks.writeStringSetPreference
import me.rerere.rikkahub.utils.toLocalString
import java.time.LocalDate
import kotlin.uuid.Uuid

class ChatDrawerVM(
    private val context: Application,
    private val settingsStore: SettingsStore,
    private val conversationRepo: ConversationRepository,
    private val folderRepo: FolderRepository,
    private val workspaceRepository: WorkspaceRepository,
    private val chatService: ChatService,
    private val memoryConsolidationScheduler: MemoryConsolidationScheduler,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val assistantIdFlow = settingsStore.settingsFlow
        .map { it.assistantId }
        .distinctUntilChanged()

    /** 规则与方向一起走：换任意一半都要重查一遍。 */
    private val sortFlow = settingsStore.settingsFlow
        .map {
            it.displaySetting.conversationSortOrder to it.displaySetting.conversationSortDescending
        }
        .distinctUntilChanged()

    // 文件夹绑定的写操作串行化，见 updateFolderWorkspaces
    private val folderWriteMutex = Mutex()

    // 旧的日期和未归类记录没有归属，只有真实文件夹的折叠状态可以迁移。
    private val _collapsedSections = MutableStateFlow(
        context.readStringSetPreference(
            KEY_COLLAPSED_SECTIONS,
            context.readStringSetPreference(KEY_LEGACY_COLLAPSED_FOLDERS)
                .filter { it != "unfiled" }
                .mapTo(mutableSetOf(), ::sidebarFolderHeaderKey),
        )
    )
    val collapsedSections: StateFlow<Set<String>> = _collapsedSections.asStateFlow()

    // 文件夹能绑定的工作区
    val workspaces: StateFlow<List<WorkspaceEntity>> = workspaceRepository.listFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // 当前助手的记忆库正在后台整理时的进度，没在整理时为 null；
    // 没开记忆的助手即使共用的全局记忆库在整理也不显示
    val memoryDreaming: StateFlow<MemoryConsolidationStatus?> = settingsStore.settingsFlow
        .map { settings -> settings.getCurrentAssistant().takeIf { it.enableMemory }?.memoryId }
        .distinctUntilChanged()
        .flatMapLatest { memoryId ->
            if (memoryId == null) {
                flowOf<MemoryConsolidationStatus?>(null)
            } else {
                memoryConsolidationScheduler.statusOf(memoryId).map { it.takeIf { status -> status.running } }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    // Tab 和会话分组共享一份状态。切换助手时一起切换数据源。
    internal val sidebarHistory: StateFlow<SidebarHistory> = assistantIdFlow
        .flatMapLatest { assistantId ->
            combine(
                folderRepo.getFoldersOfAssistant(assistantId),
                sortFlow.flatMapLatest { (sortOrder, descending) ->
                    conversationRepo
                        .getLightConversationsOfAssistant(assistantId, sortOrder, descending)
                        .map { conversations -> Triple(sortOrder, descending, conversations) }
                },
            ) { folders, (sortOrder, descending, conversations) ->
                buildSidebarHistory(
                    assistantId = assistantId,
                    folders = folders,
                    conversations = conversations,
                    sortOrder = sortOrder,
                    descending = descending,
                    defaultLabel = context.getString(R.string.chat_page_folder_default),
                    weekLabel = ::getWeekLabel,
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SidebarHistory())

    val verticalScrollIndex: Int get() = savedStateHandle[KEY_VERTICAL_SCROLL_INDEX] ?: 0
    val verticalScrollOffset: Int get() = savedStateHandle[KEY_VERTICAL_SCROLL_OFFSET] ?: 0

    fun saveVerticalScrollPosition(index: Int, offset: Int) {
        savedStateHandle[KEY_VERTICAL_SCROLL_INDEX] = index
        savedStateHandle[KEY_VERTICAL_SCROLL_OFFSET] = offset
    }

    /** 换排序方式后旧下标不再适用，回到顶部 */
    fun resetScrollPositions() {
        savedStateHandle.keys()
            .filter { key -> key.startsWith("verticalScroll") }
            .forEach { key -> savedStateHandle.remove<Any>(key) }
    }

    fun toggleSectionCollapsed(key: String) {
        _collapsedSections.update { keys -> if (key in keys) keys - key else keys + key }
        context.writeStringSetPreference(KEY_COLLAPSED_SECTIONS, _collapsedSections.value)
    }

    /**
     * 改文件夹绑定的工作区：这个分组里的会话都改用这组工作区。
     *
     * 只改文件夹这一处，会话各自固定的绑定保持原样——移出分组就回到自己的工作区。
     */
    fun updateFolderWorkspaces(folderId: Uuid, workspaceIds: Set<Uuid>) {
        viewModelScope.launch {
            // 连点几下会起好几个协程，整组覆盖的 UPDATE 之间没有顺序保证，串起来才不会丢一次勾选
            folderWriteMutex.withLock {
                val current = sidebarHistory.value.folders.firstOrNull { it.id == folderId }
                folderRepo.updateFolderWorkspaces(
                    id = folderId,
                    primary = current?.primaryWorkspaceId ?: workspaceIds.firstOrNull(),
                    workspaceIds = workspaceIds,
                )
            }
        }
    }

    fun renameFolder(folderId: Uuid, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            folderRepo.renameFolder(folderId, trimmed)
        }
    }

    /**
     * 删除文件夹。若文件夹内有正在生成回复的会话，拒绝删除并返回 false（UI 层据此提示用户）。
     */
    fun deleteFolder(folderId: Uuid): Boolean {
        if (chatService.hasGeneratingConversationInFolder(folderId)) {
            return false
        }
        viewModelScope.launch {
            // 经 ChatService 删除：会同步清空活跃 session 内存态的 folderId，避免整对象保存写回已删文件夹
            chatService.deleteFolder(folderId)
        }
        return true
    }

    fun moveConversationToFolder(conversationId: Uuid, folderId: Uuid?) {
        viewModelScope.launch {
            // 经 ChatService 移动：活跃会话会先同步内存态，避免后续整对象保存覆盖 folder_id
            chatService.moveConversationToFolder(conversationId, folderId)
        }
    }

    private companion object {
        const val KEY_COLLAPSED_SECTIONS = "drawer_collapsed_sections"
        const val KEY_LEGACY_COLLAPSED_FOLDERS = "drawer_collapsed_folders"
        const val KEY_VERTICAL_SCROLL_INDEX = "verticalScrollIndex"
        const val KEY_VERTICAL_SCROLL_OFFSET = "verticalScrollOffset"
    }

    private fun getWeekLabel(start: LocalDate): String {
        val thisWeek = LocalDate.now().weekStart()
        return when (start) {
            thisWeek -> context.getString(R.string.chat_page_week_this)
            thisWeek.minusWeeks(1) -> context.getString(R.string.chat_page_week_last)
            else -> {
                val end = start.plusDays(6)
                val includeYear = start.year != thisWeek.year
                context.getString(
                    R.string.chat_page_week_range,
                    start.toLocalString(includeYear),
                    end.toLocalString(includeYear),
                )
            }
        }
    }
}
