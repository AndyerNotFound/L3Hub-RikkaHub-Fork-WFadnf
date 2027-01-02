package me.rerere.rikkahub.data.ai.mcp

import android.content.Context
import androidx.core.net.toUri
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import mcp4k.client.Client
import mcp4k.types.ImageContent
import mcp4k.types.TextContent
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.withToolErrorMarker
import me.rerere.oauth.CustomTabsOAuthAuthorizationLauncher
import me.rerere.oauth.OAuthHttpClient
import me.rerere.oauth.OAuthLoopbackCallbackServer
import me.rerere.rikkahub.AppScope
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.files.FilesManager
import me.rerere.rikkahub.data.files.saveUploadFromBytes
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.utils.JsonInstant
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import kotlin.io.encoding.Base64
import kotlin.uuid.Uuid

private const val MANUAL_REFRESH_TIMEOUT_MS = 90_000L

/**
 * MCP 子系统的公共入口。
 *
 * 这里仅协调配置、OAuth、连接注册表与 UI 内容转换；单个服务器的连接状态机由
 * [McpSessionRegistry] 管理，OAuth 协议细节由 [McpOAuthCoordinator] 管理。
 */
class McpManager(
    private val settingsStore: SettingsStore,
    private val appScope: AppScope,
    private val filesManager: FilesManager,
) {
    private val okHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.MINUTES)
        .writeTimeout(120, TimeUnit.SECONDS)
        .followSslRedirects(true)
        .followRedirects(true)
        .build()

    private val httpClient = HttpClient(OkHttp) {
        engine {
            preconfigured = okHttpClient
        }
    }

    private val statusStore = McpStatusStore()
    private val oauthCallbackServer = OAuthLoopbackCallbackServer(
        port = MCP_OAUTH_CALLBACK_PORT,
        callbackPath = MCP_OAUTH_CALLBACK_PATH,
    )
    private val oauthCoordinator = McpOAuthCoordinator(
        settingsStore = settingsStore,
        appScope = appScope,
        oauthClient = OAuthHttpClient(okHttpClient),
        discoveryClient = McpOAuthDiscoveryClient(okHttpClient),
        callbackServer = oauthCallbackServer,
        authorizationLauncher = CustomTabsOAuthAuthorizationLauncher,
        updateStatus = statusStore::update,
    )
    private val sessionRegistry = McpSessionRegistry(
        settingsStore = settingsStore,
        appScope = appScope,
        httpClient = httpClient,
        oauthCoordinator = oauthCoordinator,
        statusStore = statusStore,
    )

    init {
        appScope.launch {
            settingsStore.settingsFlow
                .map { settings -> settings.mcpServers }
                .distinctUntilChanged()
                .collect(sessionRegistry::reconcile)
        }
    }

    val syncingStatus: StateFlow<Map<Uuid, McpStatus>>
        get() = statusStore.status

    fun getClient(config: McpServerConfig): Client? = sessionRegistry.getClient(config.id)

    fun getStatus(config: McpServerConfig): Flow<McpStatus> = sessionRegistry.getStatus(config.id)

    fun getAllAvailableTools(assistant: Assistant): List<Triple<Uuid, String, McpTool>> {
        val settings = settingsStore.settingsFlow.value
        return settings.mcpServers
            .filter { it.commonOptions.enable && it.id in assistant.mcpServers }
            .flatMap { server ->
                server.commonOptions.tools
                    .filter { tool -> tool.enable }
                    .map { tool -> Triple(server.id, server.commonOptions.name, tool) }
            }
    }

    fun getAvailableSkills(assistant: Assistant): List<McpSkillRef> =
        settingsStore.settingsFlow.value.mcpServers
            .filter { it.commonOptions.enable && it.id in assistant.mcpServers }
            .flatMap { it.availableSkills() }

    suspend fun readSkill(skill: McpSkillRef, path: String?): String =
        sessionRegistry.readSkill(skill.serverId, skill.uri, path)

    suspend fun callTool(serverId: Uuid, toolName: String, args: JsonObject): List<UIMessagePart> {
        val result = try {
            sessionRegistry.callTool(serverId, toolName, args)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // cause 是 Throwable，种子是 Exception：显式给出公共类型，序列才推得出来
            val cause = generateSequence<Throwable>(e) { it.cause }.last()
            val details = cause.message?.takeIf(String::isNotBlank)
                ?: cause.javaClass.simpleName.ifBlank { "Unknown MCP error" }
            return listOf(UIMessagePart.Text("MCP tool call failed: $details").withToolErrorMarker())
        }
        val parts = result.content.map { item ->
            when (item) {
                is TextContent -> UIMessagePart.Text(item.text).let { text ->
                    if (result.isError == true) text.withToolErrorMarker() else text
                }
                is ImageContent -> convertImageContentToFilePart(item)
                else -> UIMessagePart.Text(JsonInstant.encodeToString(item))
            }
        }
        return if (result.isError == true && parts.isEmpty()) {
            listOf(UIMessagePart.Text("MCP tool call failed").withToolErrorMarker())
        } else {
            parts
        }
    }

    suspend fun addClient(config: McpServerConfig) = sessionRegistry.addClient(config)

    suspend fun removeClient(config: McpServerConfig) = sessionRegistry.removeClient(config)

    suspend fun syncAll() = sessionRegistry.syncAll()

    private var refreshJob: Job? = null
    private val _refreshing = MutableStateFlow(false)

    /** 手动刷新是否正在跑。只认按钮触发的那一次，不把别的服务器的重连退避算进来。 */
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    /**
     * 手动刷新全部连接：断开的重新连，已连接的重新同步工具列表。
     *
     * 跑在 appScope 上，弹窗关掉也继续，进度照样回写到 [syncingStatus]。
     * 连点只保留一次，避免同一批服务器排队重跑。
     */
    fun refreshAllConnections() {
        // 只在 UI 线程调用；同一时间只保留一次刷新
        if (refreshJob?.isActive == true) return
        refreshJob = appScope.launch {
            _refreshing.value = true
            try {
                // 一台接受连接却一直不回包的服务器能拖到 OkHttp 的 10 分钟读超时，
                // 手动刷新给个上限，超时就收摊，别把按钮按在那里转十分钟。
                withTimeoutOrNull(MANUAL_REFRESH_TIMEOUT_MS) {
                    sessionRegistry.syncAll()
                } ?: sessionRegistry.failStuckRefresh()
            } finally {
                _refreshing.value = false
            }
        }
    }

    fun startAuthorization(config: McpServerConfig, context: Context) {
        oauthCoordinator.startAuthorization(config, context)
    }

    fun cancelAuthorization(config: McpServerConfig) {
        oauthCoordinator.cancelAuthorization(config.id)
    }

    /** 删除本机保存的授权信息并重新连接；放在 appScope 里，离开页面也能执行完。 */
    fun clearAuthorization(config: McpServerConfig) {
        appScope.launch {
            val freshConfig = oauthCoordinator.clearAuthorization(config)
            sessionRegistry.addClient(freshConfig)
        }
    }

    private suspend fun convertImageContentToFilePart(image: ImageContent): UIMessagePart.Image {
        val bytes = Base64.decode(image.data)
        val extension = android.webkit.MimeTypeMap.getSingleton()
            .getExtensionFromMimeType(image.mimeType) ?: "bin"
        val entity = filesManager.saveUploadFromBytes(
            bytes = bytes,
            displayName = "mcp_image.$extension",
            mimeType = image.mimeType,
        )
        return UIMessagePart.Image(url = filesManager.getFile(entity).toUri().toString())
    }
}
