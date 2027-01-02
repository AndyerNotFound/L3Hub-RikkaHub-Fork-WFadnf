package me.rerere.rikkahub.ui.pages.setting

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.ai.mcp.McpManager
import me.rerere.rikkahub.data.files.FilesManager
import kotlin.uuid.Uuid

class SettingVM(
    private val settingsStore: SettingsStore,
    private val mcpManager: McpManager,
    private val filesManager: FilesManager,
) :
    ViewModel() {
    // 设置在应用启动时就读进了内存，初始值直接取当前值；
    // 用占位值的话，每次进设置页第一帧都是默认设置，随后才跳成真实数据
    val settings: StateFlow<Settings> = settingsStore.settingsFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Lazily,
            initialValue = settingsStore.settingsFlow.value.takeUnless { it.init }
                ?: Settings(init = true, providers = emptyList()),
        )

    val launchCount: StateFlow<Int> = settingsStore.launchCountFlow
        .stateIn(viewModelScope, SharingStarted.Lazily, 0)

    // 等设置写完再处理换图、重置或删除留下的旧副本。
    fun updateProvider(id: Uuid, fn: (Settings) -> Settings) {
        viewModelScope.launch {
            var previous: String? = null
            settingsStore.update { latest ->
                previous = latest.providerAvatars[id.toString()]?.mediaUrl
                fn(latest)
            }
            previous?.let { discardUnusedProviderAvatar(it) }
        }
    }

    fun discardUnusedProviderAvatar(url: String) {
        val latest = settingsStore.settingsFlow.value
        if (latest.providerAvatars.values.any { it.mediaUrl == url }) return
        if (latest.displaySetting.userAvatar.mediaUrl == url) return
        if (latest.assistants.any { it.avatar.mediaUrl == url || it.background == url }) return
        filesManager.discardProviderAvatar(url)
    }

    fun updateSettings(fn: (Settings) -> Settings) {
        viewModelScope.launch {
            settingsStore.update(fn)
        }
    }
}
