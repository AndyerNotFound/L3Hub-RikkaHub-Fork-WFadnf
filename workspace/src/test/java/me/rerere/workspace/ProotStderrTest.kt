package me.rerere.workspace

import org.junit.Assert.assertEquals
import org.junit.Test

class ProotStderrTest {
    private val warning = "proot warning: can't sanitize binding \"/dev/full\": Permission denied"

    @Test
    fun `the known binding warning is dropped`() {
        assertEquals("", "$warning\n".withoutProotBindingWarning())
        assertEquals(
            "ls: cannot access 'nope'",
            "$warning\nls: cannot access 'nope'".withoutProotBindingWarning(),
        )
    }

    @Test
    fun `real stderr is returned untouched`() {
        // 只认这一条前缀：别的 proot warning 不能顺手吃掉
        assertEquals(
            "proot warning: something else",
            "proot warning: something else".withoutProotBindingWarning(),
        )
        val text = "ls: cannot access 'nope'\n"
        assertEquals(text, text.withoutProotBindingWarning())
    }
}
