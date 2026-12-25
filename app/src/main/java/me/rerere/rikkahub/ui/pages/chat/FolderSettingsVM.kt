package me.rerere.rikkahub.ui.pages.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.uuid.Uuid
import me.rerere.rikkahub.data.db.entity.WorkspaceEntity
import me.rerere.rikkahub.data.repository.FolderRepository
import me.rerere.rikkahub.data.repository.WorkspaceRepository
import me.rerere.rikkahub.service.ChatService

/** 文件夹编辑弹窗的状态：重命名、删除与绑定工作区。 */
class FolderSettingsVM(
    private val folderRepo: FolderRepository,
    private val workspaceRepository: WorkspaceRepository,
    private val chatService: ChatService,
) : ViewModel() {
    // 文件夹绑定的写操作串行化，见 updateFolderWorkspaces
    private val folderWriteMutex = Mutex()

    // 文件夹能绑定的工作区
    val workspaces: StateFlow<List<WorkspaceEntity>> = workspaceRepository.listFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /**
     * 改文件夹绑定的工作区：这个分组里的会话都改用这组工作区。
     *
     * 只改文件夹这一处，会话各自固定的绑定保持原样——移出分组就回到自己的工作区。
     */
    fun updateFolderWorkspaces(folderId: Uuid, workspaceIds: Set<Uuid>) {
        viewModelScope.launch {
            // 连点几下会起好几个协程，整组覆盖的 UPDATE 之间没有顺序保证，串起来才不会丢一次勾选
            folderWriteMutex.withLock {
                // 移动面板可以浏览其他助手，抽屉的 folders 只覆盖当前助手。
                val current = folderRepo.getFolderById(folderId) ?: return@withLock
                folderRepo.updateFolderWorkspaces(
                    id = folderId,
                    primary = current.primaryWorkspaceId ?: workspaceIds.firstOrNull(),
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
}
