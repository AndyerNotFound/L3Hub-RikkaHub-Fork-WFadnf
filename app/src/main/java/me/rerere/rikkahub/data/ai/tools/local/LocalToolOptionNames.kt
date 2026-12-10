package me.rerere.rikkahub.data.ai.tools.local

/**
 * 一个本地工具开关背后真正的工具名。
 *
 * 运行设置按工具名生效，而界面上的开关是「一类工具」：日历是一个开关两个工具，子代理是一个开关三个工具。
 * 长按抽屉按这份清单列出可切换的目标，界面里就不用再各写一遍工具名。
 *
 * 这里只写字符串，不引各工具文件里的常量：那几份常量散在八个文件里，多一层间接反而看不出对应关系。
 * 名字写错时抽屉会给出一个「这个工具当前没有注册」的空设置，不会影响别的工具。
 */
fun LocalToolOption.toolNames(): List<String> = when (this) {
    LocalToolOption.JavascriptEngine -> listOf("eval_javascript")
    LocalToolOption.TimeInfo -> listOf("get_time_info")
    LocalToolOption.Clipboard -> listOf("clipboard_tool")
    LocalToolOption.Tts -> listOf("text_to_speech")
    LocalToolOption.AskUser -> listOf(ASK_USER_TOOL_NAME)
    LocalToolOption.ScreenTime -> listOf("get_screen_time")
    LocalToolOption.Calendar -> listOf("calendar_query", "calendar_create")
    LocalToolOption.ChartDisplay -> listOf("chart_display")
    LocalToolOption.SubAgent -> listOf(
        SUB_AGENT_TOOL_NAME,
        SUB_AGENT_AWAIT_TOOL_NAME,
        SUB_AGENT_LIST_TOOL_NAME,
    )
    LocalToolOption.PhoneUse -> listOf(PHONE_USE_TOOL_NAME)
    LocalToolOption.Todo -> listOf(TODO_WRITE_TOOL_NAME)
}
