package me.rerere.rikkahub.data.ai.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NoDiagnosticsHintTest {
    @Test
    fun `a failing run with no diagnostics keeps the last output line`() {
        val output = "collecting ...\n/usr/bin/python3: No module named pytest\n"

        assertEquals(
            "/usr/bin/python3: No module named pytest",
            noDiagnosticsHint(output, exitCode = 1, timedOut = false, diagnosticCount = 0),
        )
    }

    @Test
    fun `a clean run or a parseable failure needs no hint`() {
        assertNull(noDiagnosticsHint("ok", exitCode = 0, timedOut = false, diagnosticCount = 0))
        assertNull(noDiagnosticsHint("boom", exitCode = 1, timedOut = false, diagnosticCount = 2))
        // 超时是另一条路径，别拿半截输出当线索
        assertNull(noDiagnosticsHint("boom", exitCode = -1, timedOut = true, diagnosticCount = 0))
        assertNull(noDiagnosticsHint("", exitCode = 1, timedOut = false, diagnosticCount = 0))
    }
}
