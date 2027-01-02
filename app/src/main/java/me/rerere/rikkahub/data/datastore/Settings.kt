package me.rerere.rikkahub.data.datastore

import kotlin.uuid.Uuid
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import me.rerere.ai.core.ReasoningLevel
import me.rerere.ai.provider.ChatGPTRegistration
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.util.ImageSendEncoding
import me.rerere.asr.ASRProviderSetting
import me.rerere.mediagen.provider.MediaGenerationProviderSetting
import me.rerere.rikkahub.data.ai.mcp.McpServerConfig
import me.rerere.rikkahub.data.ai.prompts.DEFAULT_OCR_PROMPT
import me.rerere.rikkahub.data.ai.prompts.DEFAULT_SUGGESTION_PROMPT
import me.rerere.rikkahub.data.ai.prompts.DEFAULT_TITLE_PROMPT
import me.rerere.rikkahub.data.ai.prompts.DEFAULT_TRANSLATION_PROMPT
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Avatar
import me.rerere.rikkahub.data.model.DEFAULT_FAB_WHEEL_ITEMS
import me.rerere.rikkahub.data.model.DEFAULT_FLOATING_BAR_ITEMS
import me.rerere.rikkahub.data.model.FloatingBarItem
import me.rerere.rikkahub.data.model.FloatingBubbleIcon
import me.rerere.rikkahub.data.model.Lorebook
import me.rerere.rikkahub.data.model.PromptInjection
import me.rerere.rikkahub.data.model.QuickMessage
import me.rerere.rikkahub.data.model.Tag
import me.rerere.rikkahub.data.model.ToolOverride
import me.rerere.rikkahub.data.model.ToolRuntimeSetting
import me.rerere.rikkahub.data.sync.s3.S3Config
import me.rerere.rikkahub.ui.theme.CustomTheme
import me.rerere.rikkahub.ui.theme.PaletteSetting
import me.rerere.rikkahub.ui.theme.PresetThemes
import me.rerere.search.SearchCommonOptions
import me.rerere.search.SearchServiceOptions
import me.rerere.tts.provider.TTSProviderSetting

@Serializable
data class Settings(
    @Transient
    val init: Boolean = false,
    val dynamicColor: Boolean = true,
    val themeId: String = PresetThemes[0].id,
    val customThemes: List<CustomTheme> = emptyList(),
    // 调色板：预设或用户逐个改过的深浅两套颜色，默认不启用（跟随 themeId / 动态取色）
    val palette: PaletteSetting = PaletteSetting(),
    val displaySetting: DisplaySetting = DisplaySetting(),
    val networkSetting: NetworkSetting = NetworkSetting(),
    val favoriteModels: List<Uuid> = emptyList(),
    // 新建或切换子代理模型时的白名单；为空时不限制可用的聊天模型
    val subAgentModelIds: List<Uuid> = emptyList(),
    val chatModelId: Uuid = Uuid.random(),
    val fastModelId: Uuid = Uuid.random(),
    val fastModelReasoningLevel: ReasoningLevel = ReasoningLevel.AUTO,
    // 记忆整理用的模型，没设置时用快速模型
    val memoryModelId: Uuid? = null,
    val memoryModelReasoningLevel: ReasoningLevel = ReasoningLevel.AUTO,
    val imageGenerationModelId: Uuid = Uuid.random(),
    val enableAutoTitle: Boolean = true,
    // 生成过程中发送的消息是否进入队列排队; 关闭后直接打断当前回复立即发送
    val enableMessageQueue: Boolean = true,
    val enableToolAutoApproval: Boolean = false, // 需要审批的工具调用先由快速模型审核, 放行的直接执行
    val titlePrompt: String = DEFAULT_TITLE_PROMPT,
    val translateModeId: Uuid = Uuid.random(),
    val translatePrompt: String = DEFAULT_TRANSLATION_PROMPT,
    val translateThinkingBudget: Int = 0,
    // 翻译页的目标语言，存 BCP 47 语言标签
    val translateTargetLanguage: String = "zh-CN",
    val enableSuggestion: Boolean = true,
    val suggestionPrompt: String = DEFAULT_SUGGESTION_PROMPT,
    val ocrModelId: Uuid = Uuid.random(),
    val ocrPrompt: String = DEFAULT_OCR_PROMPT,
    val imageSendQuality: Int = ImageSendEncoding.DEFAULT_QUALITY,
    val assistantId: Uuid = DEFAULT_ASSISTANT_ID,
    val providers: List<ProviderSetting> = DEFAULT_PROVIDERS,
    // 头像属于界面配置，不随 ProviderSetting 进入请求、模型覆写或分享二维码。
    val providerAvatars: Map<String, Avatar> = emptyMap(),
    // 用户删掉过的内置提供商 id：读盘时不再自动补回，可从「添加提供商」里恢复
    val deletedBuiltInProviderIds: Set<String> = emptySet(),
    // 手动维护的提供商分组（有序）与 提供商ID -> 分组名 的映射
    val providerGroups: List<String> = emptyList(),
    val providerGroupAssignments: Map<String, String> = emptyMap(),
    // 按接口域名单独给某个提供商设置代理: host -> proxyUrl
    val providerProxies: Map<String, String> = emptyMap(),
    val providerProxyUsernames: Map<String, String> = emptyMap(),
    val providerProxyPasswords: Map<String, String> = emptyMap(),
    // 应用锁：离开指定时间后要求验证锁屏密码
    val appLockEnabled: Boolean = false,
    val appLockTimeoutMinutes: Int = 5,
    // 额外信任的自签 CA（PEM 文本）
    val customCaCertificates: List<String> = emptyList(),
    // 全 APP 共用的工具并行上限（1..12，默认 4）；超出的调用排队，不报错
    val toolMaxParallel: Int = 4,
    // 这台设备用过的 ChatGPT 客户端注册，最近用的在最后。不跟着提供商删除，否则重新添加后又要注册一个
    val chatGPTRegistrations: List<ChatGPTRegistration> = emptyList(),
    val assistants: List<Assistant> = DEFAULT_ASSISTANTS,
    val assistantTags: List<Tag> = emptyList(),
    val searchServices: List<SearchServiceOptions> = listOf(SearchServiceOptions.DEFAULT),
    // 同时启用的搜索引擎 id；为空时只用 searchServiceSelected 指向的那个
    val enabledSearchServiceIds: Set<String> = emptySet(),
    val searchCommonOptions: SearchCommonOptions = SearchCommonOptions(),
    val searchServiceSelected: Int = 0,
    val mcpServers: List<McpServerConfig> = emptyList(),
    // 用户手写的工具覆写，按工具名全局生效；覆写后不再跟随应用与 MCP 的自动更新
    val toolOverrides: List<ToolOverride> = emptyList(),
    // 工具运行期设置：回传、限流，按工具名全局生效（工作区工具另有按工作区的设置）
    val toolRuntime: Map<String, ToolRuntimeSetting> = emptyMap(),
    val webDavConfig: WebDavConfig = WebDavConfig(),
    val s3Config: S3Config = S3Config(),
    // 素材上传后端：S3 或 WebDAV
    val assetStorageType: AssetStorageType = AssetStorageType.S3,
    // RemoteFileStore 上传临时素材用的桶，和备份的 s3Config 互不影响；items 字段在这里不使用
    val uploadS3Config: S3Config = S3Config(),
    // 素材上传走 WebDAV 时的连接配置；path 是存放素材的目录
    val uploadWebDavConfig: WebDavConfig = WebDavConfig(path = "rikkahub_uploads"),
    val mediaGenerationProviders: List<MediaGenerationProviderSetting> = emptyList(),
    val ttsProviders: List<TTSProviderSetting> = DEFAULT_TTS_PROVIDERS,
    val selectedTTSProviderId: Uuid = DEFAULT_SYSTEM_TTS_ID,
    val defaultTTSPlaybackSpeed: Float = 1.0f,
    val asrProviders: List<ASRProviderSetting> = emptyList(),
    val selectedASRProviderId: Uuid? = null,
    val modeInjections: List<PromptInjection.ModeInjection> = DEFAULT_MODE_INJECTIONS,
    val lorebooks: List<Lorebook> = emptyList(),
    val quickMessages: List<QuickMessage> = emptyList(),
    // 引导提示词：生成过程中从快捷消息选单里加入的预设，和快捷消息分开存，
    // 因为前者插进正在跑的回合，后者是下一轮的用户消息
    val guideMessages: List<QuickMessage> = emptyList(),
    val webServerEnabled: Boolean = false,
    val webServerPort: Int = 8080,
    val webServerJwtEnabled: Boolean = false,
    val webServerAccessPassword: String = "",
    val webServerLocalhostOnly: Boolean = false,
    // 内置 SSH 服务端：密码沿用 Web 服务器的访问密码，不单独维护第二份令牌
    val sshServerEnabled: Boolean = false,
    val sshServerPort: Int = 2222,
    val sshServerAllowLan: Boolean = false,
    val backupReminderConfig: BackupReminderConfig = BackupReminderConfig(),
    // 备份格式：INCREMENTAL 为分层的 .l3b，FULL 为旧的整份 zip
    val backupFormat: String = "INCREMENTAL",
    val sponsorAlertDismissedAt: Int = 0,
) {
    companion object {
        // 构造一个用于初始化的settings, 但它不能用于保存，防止使用初始值存储
        fun dummy() = Settings(init = true)
    }
}

@Serializable
data class NetworkSetting(
    val userAgent: String = "",
    val proxyUrl: String = "",
    val proxyUsername: String = "",
    val proxyPassword: String = "",
    // 自定义重试：开关沿用旧字段名，升级后原来的开关状态不会丢
    val enableAutoRetry: Boolean = true,
    val retryMaxCount: Int = 3,
    val retryIntervalSeconds: Int = 1,
    // 逗号分隔的 HTTP 错误码，空表示只重试网络错误
    val retryErrorCodes: String = "",
)

@Serializable
enum class ChatFontFamily {
    @SerialName("default")
    DEFAULT,

    @SerialName("serif")
    SERIF,

    @SerialName("monospace")
    MONOSPACE,

    @SerialName("custom")
    CUSTOM,
}

// 发送消息后聊天列表怎么滚
@Serializable
enum class ChatScrollMode {
    // 用户消息停在顶部，回复在下方展开
    @SerialName("pin_message")
    PIN_MESSAGE,

    // 滚到底部并跟随回复输出
    @SerialName("follow_reply")
    FOLLOW_REPLY,
}

@Serializable
enum class BackgroundEffectType {
    @SerialName("off")
    OFF,

    @SerialName("blur")
    BLUR,

    @SerialName("glass")
    GLASS,
}



@Serializable
enum class ConversationSortOrder {
    @SerialName("update_time")
    UPDATE_TIME,

    @SerialName("create_time")
    CREATE_TIME,
}

@Serializable
enum class UsageNumberFormat { AUTO, FULL, COMPACT }

@Serializable
enum class TokenStatsDisplay {
    OFF,
    BRIEF,
    DETAILED,
}

/** 上下文区滑动选中的视图。OFF 兼容旧设置，显隐仍由 [effectiveTokenStatsDisplay] 决定。 */
@Serializable
enum class ContextMeterStyle {
    OFF,
    BAR,
    RING,
}

/** 页面/列表过渡的速度手感，只在没关动效时生效。 */
@Serializable
enum class AnimationSpeed {
    /** 跟随 Material 的 expressive 曲线 */
    SYSTEM,

    /** 收紧：同样的位移用更短的时间走完 */
    FAST,

    /** 摊开：慢一点，尾段拖得长一点 */
    GENTLE,
}

@Serializable
enum class ChainOfThoughtStyle {
    // 卡片包裹，步骤之间用时间线串起来
    @SerialName("card")
    CARD,

    // 无容器，步骤以图标 + 文字平铺在消息流里
    @SerialName("text")
    TEXT,
}

@Serializable
data class DisplaySetting(
    val userAvatar: Avatar = Avatar.Dummy,
    val userNickname: String = "",
    val showUserAvatar: Boolean = true,
    val showAssistantBubble: Boolean = false,
    val splitAssistantBubbleByParagraph: Boolean = false,
    val bubbleOpacity: Float = 1.0f,
    val showModelIcon: Boolean = false,
    val showModelName: Boolean = false,
    val showDateTimeInMessage: Boolean = false,
    // 旧版「显示 Token 统计」开关，仅用于读取旧设置；新值见 tokenStatsDisplay
    val showTokenUsage: Boolean = true,
    // 限额看板：生成回复时常驻，结束时隐藏
    val showQuotaBar: Boolean = false,
    // 以二进制量级(Ki/Mi/Gi)显示数量，关闭时按十进制 K/M/B；模型计价的单位也随之切换
    val binaryUnits: Boolean = false,
    val showGenerationSpeed: Boolean = true,
    val usageNumberFormat: UsageNumberFormat = UsageNumberFormat.AUTO,
    // 滑动落位后才保存条形或环形，切换简要/详细不改变视图。
    val contextMeterStyle: ContextMeterStyle = ContextMeterStyle.BAR,
    // 三态：关 / 简要（只显示进度条）/ 详细（进度条 + 生成指标）；null 表示旧设置，按两个旧字段换算
    val tokenStatsDisplay: TokenStatsDisplay? = null,
    // 使用 L3Hub 的思考强度图标和圆形滑块
    val useL3HubReasoningStyle: Boolean = false,
    // 任务清单全部完成后从输入框上方收起；回看走输入框左边的「+」菜单
    val hideCompletedTodoCard: Boolean = true,
    // Usage 看板的上下文占用用饼图显示
    val usagePieChart: Boolean = false,
    // 关闭所有动效：Material 的 motionScheme 换成 snap，列表/卡片的过渡直接跳变
    val disableAnimations: Boolean = false,
    // 页面转场和列表展开的速度手感；disableAnimations 打开时忽略这一项
    val animationSpeed: AnimationSpeed = AnimationSpeed.SYSTEM,
    // 上下文预警条用绝对值(数字/数字)显示, 关闭时显示百分比
    val contextMeterAbsolute: Boolean = false,
    val showThinkingContent: Boolean = true,
    val autoCloseThinking: Boolean = true,
    // 折叠的思考卡标题取思考内容的第一句，关掉则只显示思考时长
    val showThinkingSummary: Boolean = true,

    val chainOfThoughtStyle: ChainOfThoughtStyle = ChainOfThoughtStyle.CARD,
    val showMessageJumper: Boolean = true,
    val messageJumperOnLeft: Boolean = false,
    val fontSizeRatio: Float = 1.0f,
    // 整个界面的缩放（0.5–2.0）：改的是应用自己的密度，dp 与 sp 一起缩放
    val uiScale: Float = 1.0f,
    val enableMessageGenerationHapticEffect: Boolean = false,
    val skipCropImage: Boolean = true,
    val enableNotificationOnMessageGeneration: Boolean = false,
    val enableLiveUpdateNotification: Boolean = false,
    val enableFloatingChatWindow: Boolean = false,
    // 点按附件打开更多功能，长按打开附件面板；沿用旧悬浮栏的存储键和排列顺序
    val enableFloatingBar: Boolean = false,
    // 仅保留旧版自动隐藏设置以兼容备份，菜单不读取
    val floatingBarAutoHide: Boolean = true,
    // 更多功能菜单项，按列表顺序显示
    val floatingBarItems: List<FloatingBarItem> = DEFAULT_FLOATING_BAR_ITEMS,
    val fabWheelItems: List<FloatingBarItem> = DEFAULT_FAB_WHEEL_ITEMS,
    // 仅保留旧版缩放设置以兼容备份，菜单不读取
    val floatingBarScale: Float = 1.0f,
    // 面板宽度占屏幕宽度的比例，设置里的滑块和面板右下角的拖动改的是同一个值
    val floatingPanelWidthRatio: Float = 1.0f,
    // 面板最高占可用高度的比例；内容少时照常收缩，这个只是上限
    val floatingPanelHeightRatio: Float = 1.0f,
    // 面板里预览区的最大高度(dp)，超出后在预览区内部滚动
    val floatingPreviewMaxHeight: Int = 200,
    val floatingBubbleIcon: FloatingBubbleIcon = FloatingBubbleIcon.AppLogo,
    val codeBlockAutoWrap: Boolean = false,
    val codeBlockAutoCollapse: Boolean = false,
    val showLineNumbers: Boolean = false,
    val ttsOnlyReadQuoted: Boolean = false,
    val ttsOnlyReadOutsideBrackets: Boolean = false,
    val autoPlayTTSAfterGeneration: Boolean = false,
    val voiceModeListenWhileReplying: Boolean = true,
    val pasteLongTextAsFile: Boolean = false,
    val pasteLongTextThreshold: Int = 1000,
    val sendOnEnter: Boolean = false,
    val chatScrollMode: ChatScrollMode = ChatScrollMode.FOLLOW_REPLY,
    val swipeUpToNewChat: Boolean = true,
    val enableLatexRendering: Boolean = true,
    val enableQuoteHighlight: Boolean = false,
    val enableBlurEffect: Boolean = false,
    val backgroundEffectType: BackgroundEffectType = BackgroundEffectType.BLUR,
    val showToolCallOutput: Boolean = true,
    // 全宽组件：气泡/卡片撑满父宽、圆角收成直角、贴边组件去掉左右内边距
    val fullWidthComponents: Boolean = false,
    // 模糊特效下气泡/输入框/顶栏的底色不透明度
    val blurOpacity: Float = 0.45f,
    // 玻璃底（设置项/选项卡/按钮/顶栏图标）的透明度，0 = 全透明，1 = 原实色
    val glassOpacity: Float = 0.35f,
    // 新对话界面中央的自定义标语
    val emptyChatSlogan: String = "",
    val chatFontFamily: ChatFontFamily = ChatFontFamily.DEFAULT,
    val chatCustomFontPath: String = "",
    val chatCustomFontName: String = "",
    // 多字体回退链（有序）：同一字形靠前的字体优先，缺失的字形自动顺延到下一款（如英文款→中文款→俄文款）
    val chatCustomFontPaths: List<String> = emptyList(),
    val chatCustomFontNames: List<String> = emptyList(),
    // 聊天字体是否应用到整个应用（不限于聊天界面）
    val fontApplyGlobal: Boolean = false,
    val conversationSortOrder: ConversationSortOrder = ConversationSortOrder.UPDATE_TIME,
)

@Serializable
enum class AssetStorageType {
    S3,
    WEBDAV,
}

@Serializable
data class WebDavConfig(
    val url: String = "",
    val username: String = "",
    val password: String = "",
    val path: String = "rikkahub_backups",
    val items: List<BackupItem> = listOf(
        BackupItem.DATABASE,
        BackupItem.FILES
    ),
) {
    @Serializable
    enum class BackupItem {
        DATABASE,
        FILES,
    }
}

@Serializable
data class BackupReminderConfig(
    val enabled: Boolean = false,
    val intervalDays: Int = 7,
    val lastBackupTime: Long = 0L,
)

val DisplaySetting.effectiveBackgroundEffect: BackgroundEffectType
    get() = if (enableBlurEffect) backgroundEffectType else BackgroundEffectType.OFF

/** 旧设置没有三态字段，按旧版「Token 统计」和「上下文进度条」两个开关换算。 */
val DisplaySetting.effectiveTokenStatsDisplay: TokenStatsDisplay
    get() = tokenStatsDisplay ?: when {
        contextMeterStyle == ContextMeterStyle.OFF && !showTokenUsage -> TokenStatsDisplay.OFF
        contextMeterStyle == ContextMeterStyle.OFF -> TokenStatsDisplay.DETAILED
        !showTokenUsage -> TokenStatsDisplay.BRIEF
        else -> TokenStatsDisplay.DETAILED
    }

/** 写入三态选择时同步旧字段，回退到旧版本时仍保持大体一致的显示。 */
fun DisplaySetting.withTokenStatsDisplay(display: TokenStatsDisplay): DisplaySetting = copy(
    tokenStatsDisplay = display,
    showTokenUsage = display == TokenStatsDisplay.DETAILED,
    contextMeterStyle = when {
        display == TokenStatsDisplay.OFF -> ContextMeterStyle.OFF
        contextMeterStyle == ContextMeterStyle.RING -> ContextMeterStyle.RING
        else -> ContextMeterStyle.BAR
    },
)

internal fun Settings.withProviderAvatar(id: Uuid, avatar: Avatar): Settings {
    val key = id.toString()
    if (avatar == Avatar.Dummy) return copy(providerAvatars = providerAvatars - key)
    if (providers.none { it.id == id }) return this
    return copy(providerAvatars = providerAvatars + (key to avatar))
}

/** 删除提供商。内置提供商删过后记住 id，读盘时不再自动补回 */
fun Settings.removeProvider(id: Uuid): Settings = copy(
    providers = providers.filter { it.id != id },
    providerAvatars = providerAvatars - id.toString(),
    deletedBuiltInProviderIds = if (DEFAULT_PROVIDERS.any { it.id == id }) {
        deletedBuiltInProviderIds + id.toString()
    } else {
        deletedBuiltInProviderIds
    },
)

/** 恢复一个被删掉的内置提供商；用默认配置重建，不保留删除前的 key 和模型 */
fun Settings.restoreProvider(provider: ProviderSetting): Settings = copy(
    providers = providers.filterNot { it.id == provider.id } + provider,
    deletedBuiltInProviderIds = deletedBuiltInProviderIds - provider.id.toString(),
)
