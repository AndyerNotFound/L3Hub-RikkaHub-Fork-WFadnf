package me.rerere.ai.provider

import org.junit.Assert.assertEquals
import org.junit.Test

class SensitiveTextFilterTest {
    @Test
    fun `labeled credentials keep their labels but not quoted values or punctuation inside passwords`() {
        checkMask("密码是： 示例", "密码是： [SECRET]")
        checkMask("密码是示例，继续", "密码是[SECRET]，继续")
        checkMask("密码：`two words`", "密码：`[SECRET]`")
        checkMask("DB_PASSWORD='example & value'", "DB_PASSWORD='[SECRET]'")
        checkMask("password=abc&def", "password=[SECRET]")
        checkMask("API 密钥: 示例", "API 密钥: [SECRET]")
        checkMask("X-API-Key: sample", "X-API-Key: [SECRET]")
        checkMask("Authorization: Bearer demo", "Authorization: Bearer [SECRET]")
        checkMask("Bearer abc.def.ghi", "Bearer [SECRET]")
        checkMask("https://user:example@localhost/", "https://user:[SECRET]@localhost/")
        checkMask("sk-proj-abcdefghijklmnop", "[API_KEY]")
        checkMask("ghp_abcdefghijklmnop", "[API_KEY]")
        checkMask("token: sample", "token: [SECRET]")
    }

    @Test
    fun `IP literals including private ranges and IPv6 are masked without losing ports or paths`() {
        checkMask("http://192.168.1.9:8080/path", "http://[IP]:8080/path")
        checkMask("内网10.0.0.1，公网203.0.113.42。", "内网[IP]，公网[IP]。")
        checkMask("172.16.5.2/24", "[IP]/24")
        checkMask("https://[2001:db8::1]:8443/a", "https://[IP]:8443/a")
        checkMask("IP:2001:db8::1", "IP:[IP]")
        checkMask("fd12:3456:789a:1:2:3:4:5", "[IP]")
        checkMask("::ffff:192.0.2.100", "[IP]")
        checkMask("::1:2:3:4:5:6:7", "[IP]")
        checkMask("fe80::2%eth0", "[IP]%eth0")
    }

    @Test
    fun `personal identifiers at Chinese text boundaries`() {
        checkMask("邮箱alice+tag@sub.example.org。", "邮箱[EMAIL]。")
        checkMask("证件11010519491231002X或110105491231002", "证件[ID]或[ID]")
        checkMask("11010519491231002x", "[ID]")
        checkMask("+86 138-0000-0000", "[PHONE]")
        checkMask("电话13900000000。", "电话[PHONE]。")
    }

    @Test
    fun `preserves loopback ordinary prose invalid IPs times and unrelated numbers`() {
        listOf(
            "localhost http://127.0.0.1:8080 127.31.4.5 [::1]:9090 0:0:0:0:0:0:0:1",
            "12:34:56 256.0.0.1 1.2.3 1.2.3.4.5 12345678901234567890",
            "请解释密码和 API 密钥的区别。 password reset, token count, compass=ok",
            "2026-01-01 订单 12345678901",
            "a_".repeat(10_000),
        ).forEach { checkMask(it, it) }
    }

    private fun checkMask(input: String, expected: String) {
        assertEquals(expected, SensitiveTextFilter.mask(input))
        assertEquals(expected, SensitiveTextFilter.mask(expected))
    }
}
