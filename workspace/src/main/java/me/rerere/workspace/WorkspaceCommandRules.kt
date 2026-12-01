package me.rerere.workspace

/**
 * 工作区命令拦截规则。
 *
 * 每行一条规则，空行和 `#` 开头的注释忽略：
 * - `glob:rm -rf *`：通配符匹配整段命令，`*` 和 `?` 有效；
 * - `regex:\brm\s+-rf\b`：正则表达式，使用包含匹配；
 * - 不写前缀时按 glob 处理，因此 `rm -rf *` 与 `glob:rm -rf *` 等价。
 *
 * 同时检查整条命令和 `;`、换行、`|`、`&&` 等操作符分出的片段，避免
 * `echo ok; rm -rf /` 这类拼接命令绕过。通配符和正则默认都不区分大小写。
 *
 * 这是文本层面的启发式拦截，不是沙箱：引号、`$(...)` 里的命令用整段通配符匹配不到，
 * 包含匹配的 `regex:` 覆盖面更广；写成脚本再执行更是任何按命令名写的规则都拦不住。
 * 拦截点在 app 的 WorkspaceRepository（每次执行前读库），workspace 模块的 backend/manager 不检查。
 */
object WorkspaceCommandRules {
    /** 保存设置前校验规则文本；返回可解析的规则数量，运行时由 [requireAllowed] 再次解析。 */
    fun validate(text: String): Int = parse(text).size

    internal fun parse(text: String): List<CommandRule> {
        val rules = mutableListOf<CommandRule>()
        text.lineSequence().forEachIndexed { index, rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) return@forEachIndexed

            val rule = when {
                line.startsWith("regex:", ignoreCase = true) -> {
                    val pattern = line.substring("regex:".length).trim()
                    require(pattern.isNotEmpty()) { "Empty regex command rule at line ${index + 1}" }
                    val regex = runCatching { Regex(pattern, RegexOption.IGNORE_CASE) }
                        .getOrElse { error ->
                            throw IllegalArgumentException(
                                "Invalid regex command rule at line ${index + 1}: ${error.message}",
                                error,
                            )
                        }
                    CommandRule(index + 1, line, RegexRuleMatcher(regex))
                }

                line.startsWith("glob:", ignoreCase = true) -> {
                    val pattern = line.substring("glob:".length).trim()
                    require(pattern.isNotEmpty()) { "Empty glob command rule at line ${index + 1}" }
                    CommandRule(index + 1, line, GlobRuleMatcher(globToRegex(pattern)))
                }

                else -> CommandRule(index + 1, line, GlobRuleMatcher(globToRegex(line)))
            }
            rules += rule
        }
        return rules
    }

    /** 返回第一条命中的规则；没有规则或没有命中时返回 null。 */
    internal fun findBlocked(command: String, rules: List<CommandRule>): WorkspaceCommandRuleMatch? {
        if (rules.isEmpty() || command.isBlank()) return null
        val candidates = commandSegments(command) + command.trim()
        return rules.firstNotNullOfOrNull { rule ->
            candidates.firstOrNull { rule.matcher.matches(it) }?.let { segment ->
                WorkspaceCommandRuleMatch(
                    line = rule.line,
                    rule = rule.source,
                    segment = segment,
                )
            }
        }
    }

    /** 执行前检查；关闭开关时不解析规则，保持旧行为。 */
    fun requireAllowed(command: String, enabled: Boolean, rulesText: String) {
        if (!enabled) return
        val rules = parse(rulesText)
        val match = findBlocked(command, rules)
        if (match != null) throw WorkspaceCommandBlockedException(match)
    }

    private fun commandSegments(command: String): List<String> {
        val segments = mutableListOf<String>()
        val current = StringBuilder()
        var quote: Char? = null
        var escaped = false

        fun flush() {
            val segment = current.toString().trim()
            if (segment.isNotEmpty()) segments += segment
            current.clear()
        }

        for (char in command) {
            when {
                escaped -> {
                    // 反斜杠紧跟换行是续行，shell 会把两个字符一起吞掉，这里也一样，
                    // 免得 `rm -r\<换行>f /` 既拆不出片段又躲过正则
                    if (char != '\n') current.append('\\').append(char)
                    escaped = false
                }

                char == '\\' -> escaped = true

                quote != null -> {
                    current.append(char)
                    if (char == quote) quote = null
                }

                char == '\'' || char == '"' -> {
                    quote = char
                    current.append(char)
                }

                char == ';' || char == '\n' || char == '|' || char == '&' -> flush()
                else -> current.append(char)
            }
        }
        if (escaped) current.append('\\')
        flush()
        return segments
    }

    private fun globToRegex(pattern: String): Regex {
        val expression = StringBuilder("^")
        pattern.forEach { char ->
            when (char) {
                '*' -> expression.append(".*")
                '?' -> expression.append('.')
                else -> expression.append(Regex.escape(char.toString()))
            }
        }
        expression.append('$')
        return Regex(expression.toString(), RegexOption.IGNORE_CASE)
    }
}

internal data class CommandRule(
    val line: Int,
    val source: String,
    val matcher: RuleMatcher,
)

internal fun interface RuleMatcher {
    fun matches(value: String): Boolean
}

private class RegexRuleMatcher(private val regex: Regex) : RuleMatcher {
    override fun matches(value: String): Boolean = regex.containsMatchIn(value)
}

private class GlobRuleMatcher(private val regex: Regex) : RuleMatcher {
    override fun matches(value: String): Boolean = regex.matches(value)
}

data class WorkspaceCommandRuleMatch(
    val line: Int,
    val rule: String,
    val segment: String,
)

class WorkspaceCommandBlockedException(val match: WorkspaceCommandRuleMatch) :
    IllegalArgumentException(
        "Command blocked by workspace rule at line ${match.line}: ${match.rule}"
    )
