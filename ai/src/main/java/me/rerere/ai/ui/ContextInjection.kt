package me.rerere.ai.ui

import kotlinx.serialization.Serializable

/** 本地请求回执。仅记录来源，不存提示词、工具参数或指令正文，不属于消息 parts。 */
@Serializable
data class ContextInjection(
    val kind: Kind,
    val name: String = "",
    /** 仅工作区指令文件使用，始终相对工作区根；手填覆盖没有磁盘路径。 */
    val path: String? = null,
) {
    @Serializable
    enum class Kind { WORKSPACE, AGENT_MD, MEMORY, MODE, LOREBOOK, TIME, TODO, GUIDANCE }
}
