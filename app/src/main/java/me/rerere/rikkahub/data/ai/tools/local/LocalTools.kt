package me.rerere.rikkahub.data.ai.tools.local

import android.content.Context
import me.rerere.ai.core.Tool
import me.rerere.rikkahub.data.ai.subagent.SubAgentRunner
import me.rerere.rikkahub.data.ai.subagent.dispatchableSubAgents
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.event.AppEventBus
import me.rerere.rikkahub.data.files.FilesManager
import me.rerere.rikkahub.phoneuse.PhoneUseManager
import me.rerere.rikkahub.phoneuse.isFloatingChatWindowOn
import me.rerere.rikkahub.phoneuse.isPhoneUseCheckedInSystem
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.tts.provider.TTSManager
import kotlin.uuid.Uuid

class LocalTools(
    private val context: Context,
    private val eventBus: AppEventBus,
    private val ttsManager: TTSManager,
    private val settingsStore: SettingsStore,
    private val subAgentRunner: SubAgentRunner,
    private val phoneUseManager: PhoneUseManager,
    private val filesManager: FilesManager,
    private val conversationRepository: ConversationRepository,
) {
    val javascriptTool by lazy { buildJavascriptTool() }

    val timeTool by lazy { buildTimeInfoTool() }

    val clipboardTool by lazy { buildClipboardTool(context) }

    val ttsTool by lazy { buildTextToSpeechTool(eventBus, ttsManager, settingsStore) }

    val askUserTool by lazy { buildAskUserTool() }

    val screenTimeTool by lazy { buildScreenTimeTool(context, eventBus) }

    val calendarQueryTool by lazy { buildCalendarQueryTool(context) }

    val calendarCreateTool by lazy { buildCalendarCreateTool(context) }

    val chartDisplayTool by lazy { buildChartDisplayTool() }

    val phoneUseTool by lazy {
        buildPhoneUseTool(
            ownPackageName = context.packageName,
            manager = phoneUseManager,
            isFloatingWindowOn = { isFloatingChatWindowOn(context, settingsStore.settingsFlow.value) },
            isCheckedInSystem = { isPhoneUseCheckedInSystem(context) },
            saveScreenshot = { bytes ->
                filesManager.createChatFilesByByteArrays(
                    byteArrays = listOf(bytes),
                    displayName = "screenshot.jpg",
                    mimeType = "image/jpeg",
                ).first().toString()
            },
        )
    }

    fun getTools(
        options: List<LocalToolOption>,
        conversationId: Uuid? = null,
        assistants: List<Assistant> = emptyList(),
        // 派发工具必须知道是谁在派发，不传就不注册；不给默认值，免得调用方忘了传还静默生效
        dispatcher: Assistant,
    ): List<Tool> {
        val tools = mutableListOf<Tool>()
        if (options.contains(LocalToolOption.JavascriptEngine)) {
            tools.add(javascriptTool)
        }
        if (options.contains(LocalToolOption.TimeInfo)) {
            tools.add(timeTool)
        }
        if (options.contains(LocalToolOption.Clipboard)) {
            tools.add(clipboardTool)
        }
        if (options.contains(LocalToolOption.Tts)) {
            tools.add(ttsTool)
        }
        if (options.contains(LocalToolOption.AskUser)) {
            tools.add(askUserTool)
        }
        if (options.contains(LocalToolOption.ScreenTime)) {
            tools.add(screenTimeTool)
        }
        if (options.contains(LocalToolOption.Calendar)) {
            tools.add(calendarQueryTool)
            tools.add(calendarCreateTool)
        }
        if (options.contains(LocalToolOption.ChartDisplay)) {
            tools.add(chartDisplayTool)
        }
        if (options.contains(LocalToolOption.SubAgent) && conversationId != null) {
            // 只注册显式授权的目标；子代理标记不会自动开启派发工具
            val subAgents = dispatchableSubAgents(dispatcher, assistants)
            if (subAgents.isNotEmpty()) {
                tools.add(buildSubAgentTool(conversationId, subAgents, subAgentRunner))
                tools.add(buildSubAgentAwaitTool(conversationId, subAgentRunner))
                tools.add(buildSubAgentListTool(conversationId, subAgentRunner))
            }
        }
        // 不支持的渠道和系统版本上，之前在别处开过（比如导入的备份）也不提供
        if (options.contains(LocalToolOption.PhoneUse) && PhoneUseManager.isSupported) {
            tools.add(phoneUseTool)
        }
        if (options.contains(LocalToolOption.Todo) && conversationId != null) {
            tools.add(buildTodoTool(conversationRepository, conversationId))
        }
        return tools
    }

    /**
     * 「工具覆写」设置页的目录：不看助手勾了哪些，直接把全部本地工具列出来。
     * 派发类工具即使当前没有可用子代理也保留定义，方便先写好覆写。
     */
    fun getCatalogTools(
        conversationId: Uuid,
        assistants: List<Assistant>,
        dispatcher: Assistant,
    ): List<Tool> {
        val tools = getTools(
            options = LocalToolOption.all,
            conversationId = conversationId,
            assistants = assistants,
            dispatcher = dispatcher,
        ).toMutableList()
        val names = tools.mapTo(mutableSetOf()) { it.name }
        if (SUB_AGENT_TOOL_NAME !in names) {
            tools.add(buildSubAgentTool(conversationId, dispatchableSubAgents(dispatcher, assistants), subAgentRunner))
        }
        if (SUB_AGENT_AWAIT_TOOL_NAME !in names) {
            tools.add(buildSubAgentAwaitTool(conversationId, subAgentRunner))
        }
        if (SUB_AGENT_LIST_TOOL_NAME !in names) {
            tools.add(buildSubAgentListTool(conversationId, subAgentRunner))
        }
        if (TODO_WRITE_TOOL_NAME !in names) {
            tools.add(buildTodoTool(conversationRepository, conversationId))
        }
        return tools
    }
}
