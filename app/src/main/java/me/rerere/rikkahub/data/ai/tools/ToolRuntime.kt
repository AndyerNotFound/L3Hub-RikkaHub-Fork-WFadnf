package me.rerere.rikkahub.data.ai.tools

import me.rerere.ai.core.Tool
import me.rerere.rikkahub.data.model.ToolRuntimeSetting
import me.rerere.rikkahub.data.model.runtimeSetting

/**
 * 把「按工具名全局生效」的运行期设置盖到工具定义上。
 *
 * 本地工具、MCP 工具、子代理与记忆这类不落在工作区上的工具走这里；工作区工具另有一套按工作区的设置
 * （见 [withWorkspaceRuntime]），两套都改到同一个工具时，工作区那份在它自己之后应用，以它为准。
 */
internal fun Tool.withGlobalRuntime(runtime: Map<String, ToolRuntimeSetting>): Tool {
    val setting = runtime.runtimeSetting(name)
    if (setting == ToolRuntimeSetting.DEFAULT) return this
    return copy(
        returnDetailsForArguments = { setting.returnDetails },
        hasReturnDetailsOverride = setting.returnDetails != null,
        // null 表示没人碰过查询方式；空集合表示明确全不选，这次不注入选择器
        resultSelectorModes = setting.resultModes,
        minRoundsForArguments = { setting.minRounds },
    )
}
