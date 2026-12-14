package me.rerere.ai.provider

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Local, stateless matching. Never resolve a hostname or keep a cache of message contents. */
internal object SensitiveTextFilter {
    const val SECRET = "[SECRET]"
    const val API_KEY = "[API_KEY]"

    private const val FIELD = """(?:pass(?:word|wd)?|pwd|api[ _-]?(?:key|secret)|""" +
        """(?:(?:access|refresh|auth|id|bearer)[ _-]?)?token|client[_-]?secret|secret(?:[_-]?key)?|""" +
        """authorization|密码|密碼|口令|(?:api *)?(?:密钥|金鑰)|令牌)"""
    private val secretField = Regex("""(?i)(?:^|[_-])$FIELD$""")
    private val assignment = Regex(
        """(?i)(?<![a-z0-9])($FIELD["']?[ \t]*(?:[:=：]|[是为為][:：]?|\bis\b)[ \t]*(?:(?:bearer|basic)[ \t]+)?)""" +
            """(?:"(?:[^"\\\r\n]++|\\.)*+"|'(?:[^'\\\r\n]++|\\.)*+'|`[^`\r\n]*`|[^\s,;，；。"'`]+)"""
    )
    private val urlPassword = Regex("""(://[^\s/:@]+:)[^\s/@]+(?=@)""")
    private val bearer = Regex("""(?i)(?<![a-z0-9_])(bearer[ \t]+)[a-z0-9._~+/=-]+""")
    private val key = Regex(
        """(?<![A-Za-z0-9])(?:(?:sk-|rk-|gh[pousr]_|github_pat_|xox[baprs]-|hf_|glpat-)[A-Za-z0-9_-]{12,}|""" +
            """AIza[A-Za-z0-9_-]{35}|(?:AKIA|ASIA)[A-Z0-9]{16}|eyJ[A-Za-z0-9_-]{5,}\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+)"""
    )
    private val email = Regex(
        """(?i)(?<![a-z0-9._%+~-])[a-z0-9._%+~-]{1,64}@(?:[a-z0-9-]{1,63}\.){1,127}[a-z]{2,63}(?![a-z0-9-])"""
    )
    private const val MONTH_DAY = """(?:0[1-9]|1[0-2])(?:0[1-9]|[12]\d|3[01])"""
    private val identity = Regex(
        """(?<!\d)[1-9]\d{5}(?:(?:18|19|20)\d{2}$MONTH_DAY\d{3}[\dXx]|\d{2}$MONTH_DAY\d{3})(?!\d)"""
    )
    private val mobile = Regex("""(?<!\d)(?:(?:\+?86|0086)[ -]?)?1[3-9]\d[ -]?\d{4}[ -]?\d{4}(?!\d)""")
    private const val OCTET = """(?:25[0-5]|2[0-4]\d|[01]?\d?\d)"""
    private const val V4 = """(?:$OCTET\.){3}$OCTET"""
    private val ipv4 = Regex("""(?<!\d)(?<!\d\.)$V4(?!\d|\.\d)""")
    // Only pass numeric candidates with at least two colons to OkHttp's local IPv6 parser.
    private val ipv6 = Regex(
        """(?i)(?<![0-9a-f])(?=[0-9a-f]|::)(?:[0-9a-f]{0,4}:){2,8}(?:$V4|[0-9a-f]{0,4})(?![0-9a-f:])"""
    )

    fun isSecretField(name: String): Boolean = secretField.containsMatchIn(name)

    fun mask(text: String): String {
        if (text.isBlank()) return text
        var result = text
        if ("://" in result) result = urlPassword.replace(result) { it.groupValues[1] + SECRET }
        result = assignment.replace(result) { match ->
            val prefix = match.groupValues[1]
            val first = match.value[prefix.length]
            val value = if (first in "\"'`") "$first$SECRET$first" else SECRET
            prefix + value
        }
        result = bearer.replace(result) { it.groupValues[1] + SECRET }
        result = key.replace(result, API_KEY)
        if ('@' in result) result = email.replace(result, "[EMAIL]")
        if (':' in result) {
            val source = result
            result = ipv6.replace(source) { match ->
                val address = match.value
                // Avoid constructing an HttpUrl for ordinary timestamps and MAC addresses.
                if ("::" !in address && address.count { it == ':' } < 6) return@replace address
                val host = "http://[$address]/".toHttpUrlOrNull()?.host
                when {
                    host == null || host == "::1" || host.startsWith("127.") -> address
                    source.getOrNull(match.range.first - 1) == '[' &&
                        source.getOrNull(match.range.last + 1) == ']' -> "IP"
                    else -> "[IP]"
                }
            }
        }
        if ('.' in result) {
            result = ipv4.replace(result) { if (it.value.startsWith("127.")) it.value else "[IP]" }
        }
        result = identity.replace(result, "[ID]")
        return mobile.replace(result, "[PHONE]")
    }
}
