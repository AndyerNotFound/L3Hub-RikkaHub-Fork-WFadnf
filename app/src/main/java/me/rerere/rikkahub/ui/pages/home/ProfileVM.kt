package me.rerere.rikkahub.ui.pages.home

import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import me.rerere.rikkahub.data.datastore.DisplaySetting
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.db.dao.ConversationDAO
import me.rerere.rikkahub.data.db.dao.MessageNodeDAO
import me.rerere.rikkahub.data.db.dao.UsageRecordDAO
import me.rerere.rikkahub.data.files.FilesManager
import me.rerere.rikkahub.data.model.Avatar
import me.rerere.rikkahub.utils.UiState
import me.rerere.rikkahub.utils.UpdateChecker
import me.rerere.rikkahub.utils.UpdateInfo

/** 「我的」页 OpenAGW 概览用的全量汇总快照；只跑三条 COUNT/SUM，不算热力图分桶。 */
data class ProfileOverviewStats(
    val conversations: Int = 0,
    val messages: Int = 0,
    val promptTokens: Long = 0,
    val completionTokens: Long = 0,
    val cachedTokens: Long = 0,
    val loaded: Boolean = false,
)

class ProfileVM(
    private val settingsStore: SettingsStore,
    private val filesManager: FilesManager,
    updateChecker: UpdateChecker,
    private val conversationDAO: ConversationDAO,
    private val messageNodeDAO: MessageNodeDAO,
    private val usageRecordDAO: UsageRecordDAO,
) : ViewModel() {
    val updateState: StateFlow<UiState<UpdateInfo>> = updateChecker.visibleUpdateState(settingsStore.settingsFlow)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UiState.Loading)

    private val _overviewStats = MutableStateFlow(ProfileOverviewStats())
    val overviewStats: StateFlow<ProfileOverviewStats> = _overviewStats.asStateFlow()
    private var overviewJob: Job? = null

    /** 回到「我的」页时重读一次；上一次还没跑完就不并发重复查。 */
    fun refreshOverviewStats() {
        if (overviewJob?.isActive == true) return
        overviewJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                val conversations = conversationDAO.countAll()
                val messages = messageNodeDAO.countAll()
                val totals = usageRecordDAO.getTotals()
                _overviewStats.value = ProfileOverviewStats(
                    conversations = conversations,
                    messages = messages,
                    promptTokens = totals.promptTokens,
                    completionTokens = totals.completionTokens,
                    cachedTokens = totals.cachedTokens,
                    loaded = true,
                )
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                // 读取失败时保留上一份快照，不清空已显示的数字
            }
        }
    }

    fun updateDisplaySetting(transform: (DisplaySetting) -> DisplaySetting) {
        viewModelScope.launch {
            var oldAvatar: Avatar? = null
            var newAvatar: Avatar? = null
            settingsStore.update { old ->
                old.copy(displaySetting = transform(old.displaySetting)).also { new ->
                    oldAvatar = old.displaySetting.userAvatar
                    newAvatar = new.displaySetting.userAvatar
                }
            }
            // 换了用户头像图片时删掉旧图片文件，和抽屉里的逻辑一致
            val previous = oldAvatar
            if (previous is Avatar.Image && previous != newAvatar) {
                filesManager.deleteChatFiles(listOf(previous.url.toUri()))
            }
        }
    }
}
