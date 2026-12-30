package me.rerere.ai.ui

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.ai.core.ToolResultType

/**
 * 工具名到结果类型的兜底判定。
 *
 * 本轮注册的工具由 [me.rerere.ai.core.Tool.resultTypeForArguments] 自己回答，这张表只在两种情况下兜底：
 * 1. 历史消息里的工具已经不在注册表里（工作区被解绑、MCP 服务器被删掉、子代理工具被回收）；
 * 2. LLL Agent 自带、宿主这一侧没有定义的工具名（`read_file` / `run_command` / `workspace_map` ...）。
 *
 * 认不出来的工具按写入处理：判错一次只是少回传一段输出，反过来把写入当读取才会把刚写进去的内容整段
 * 送回模型。名字表覆盖了全部内置工具，剩下的只有第三方 MCP 工具，而它们的类型本来就由用户逐个标注。
 */
fun knownToolResultType(name: String, args: JsonElement? = null): ToolResultType = when {
    name in READ_TOOL_NAMES -> ToolResultType.READ
    name in COMMAND_TOOL_NAMES -> commandResultType(args)
    name == "phone_use" -> phoneResultType(args)
    else -> ToolResultType.WRITE
}

/** 只读工具：结果就是模型要读的内容，或者是它下一步必须拿到的句柄。 */
private val READ_TOOL_NAMES = setOf(
    // LLL Agent
    "read_file",
    "list_dir",
    "glob",
    "grep",
    "workspace_map",
    "inspect",
    "list_agents",
    "control_sub_agent",
    // 工作区
    "workspace_read_file",
    "workspace_list",
    "workspace_glob",
    "workspace_grep",
    "workspace_repo_map",
    "workspace_shell_output",
    "workspace_shell_kill",
    "workspace_test",
    // 本地工具与检索
    "search_web",
    "scrape_web",
    "use_skill",
    "get_time_info",
    "get_screen_time",
    "calendar_query",
    "conversation_read",
    "conversation_search",
    "recent_chats",
    "eval_javascript",
    "chart_display",
    "text_to_speech",
    "ask_user",
    "todo_write",
    // 子代理工具回传的是子会话 id / 状态 / 搜索结果，模型没有它就接不上后续；
    // 只有会改变子代理运行状态的 send / stop / patch 在下方按参数判 WRITE
    "review_subagent",
)

/** 命令类工具：读还是写取决于这条命令本身。 */
private val COMMAND_TOOL_NAMES = setOf("run_command", "workspace_shell")

/** 手机操作里只看屏幕的动作；其余动作会改变界面，历史调用按写入处理。 */
private val PHONE_OBSERVE_ACTIONS = setOf("observe", "screenshot", "list_apps")

private fun phoneResultType(args: JsonElement?): ToolResultType {
    val action = (args as? JsonObject)?.get("action")?.jsonPrimitive?.contentOrNull
    return if (action != null && action in PHONE_OBSERVE_ACTIONS) ToolResultType.READ else ToolResultType.WRITE
}

/**
 * 按命令判断读写。
 *
 * 这段只处理注册表里已经找不到定义的历史调用（正常调用由工具自己回答，见
 * `me.rerere.rikkahub.data.ai.tools.WorkspaceCommandPolicy`）。规则刻意保守：认不出的程序一律算写入。
 */
private fun commandResultType(args: JsonElement?): ToolResultType {
    val params = args as? JsonObject ?: return ToolResultType.WRITE
    val command = params["command"]?.jsonPrimitive?.contentOrNull
    if (!command.isNullOrBlank()) {
        return if (isReadOnlyShellCommand(command)) ToolResultType.READ else ToolResultType.WRITE
    }
    // LLL 的 run_command 用 program + args，没有 shell 语法
    val program = params["program"]?.jsonPrimitive?.contentOrNull ?: return ToolResultType.WRITE
    val argv = (params["args"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
    return if (isReadOnlyProgram(program, argv)) ToolResultType.READ else ToolResultType.WRITE
}

/** 会写文件或执行代码的语法：出现任意一个就不再按只读看待。 */
private val SHELL_WRITE_SYNTAX = listOf(">", "<", "`", "\$(")

/** 段与段的分隔符：管道和多条命令都能逐段判断，`cat a | head` 仍然是读。 */
private val SHELL_SEGMENT_SEPARATORS = Regex("\\|\\||&&|;|\\||\\n")

private val READ_ONLY_PROGRAMS = setOf(
    "ls", "cat", "head", "tail", "wc", "grep", "egrep", "fgrep", "rg", "find", "tree", "file", "stat",
    "du", "df", "pwd", "echo", "printf", "basename", "dirname", "realpath", "readlink", "sort", "uniq",
    "cut", "tr", "jq", "which", "type", "diff", "comm", "column", "nl", "od", "xxd", "strings",
    "md5sum", "sha256sum", "git",
)

private val READ_ONLY_GIT_SUBCOMMANDS = setOf(
    "status", "diff", "log", "show", "blame", "branch", "remote", "rev-parse", "ls-files", "grep",
    "describe", "shortlog", "show-ref", "cat-file", "whatchanged", "tag",
)

private fun isReadOnlyShellCommand(command: String): Boolean {
    if (SHELL_WRITE_SYNTAX.any { it in command }) return false
    val segments = command.split(SHELL_SEGMENT_SEPARATORS)
        .map { it.trim() }
        .filter(String::isNotEmpty)
    if (segments.isEmpty()) return false
    return segments.all(::isReadOnlySegment)
}

private fun isReadOnlySegment(segment: String): Boolean {
    val tokens = segment.split(Regex("\\s+")).filter(String::isNotEmpty)
    if (tokens.isEmpty()) return false
    // 单独的 `&` 是后台执行，段切分不处理它，出现就整条按写入看待
    if (tokens.any { it == "&" }) return false
    // `FOO=bar cmd` 的前缀赋值不影响真正跑的是哪个程序
    val start = tokens.indexOfFirst { !(it.contains('=') && !it.startsWith("/")) }.coerceAtLeast(0)
    val program = tokens.getOrNull(start) ?: return false
    return isReadOnlyProgram(program, tokens.drop(start + 1))
}

/** `find` 只有不带这些开关时才是纯读取：它们会删文件、执行命令或写报告。 */
private val FIND_WRITE_FLAGS = setOf(
    "-exec", "-execdir", "-ok", "-okdir", "-delete",
    "-fprint", "-fprint0", "-fprintf", "-fls",
)

private fun isReadOnlyProgram(program: String, args: List<String>): Boolean {
    val name = program.substringAfterLast('/')
    if (name !in READ_ONLY_PROGRAMS) return false
    return when (name) {
        "git" -> {
            val subcommand = args.firstOrNull { !it.startsWith("-") } ?: return false
            subcommand in READ_ONLY_GIT_SUBCOMMANDS
        }

        "find" -> args.none { it in FIND_WRITE_FLAGS }
        else -> true
    }
}
