package me.rerere.rikkahub.data.workspace

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class WorkspaceAgentMdTest {
    @Test
    fun `auto reads only pwd and stops at the first nonblank document`() = runTest {
        val paths = mutableListOf<String>()
        val first = resolveAgentMd("/workspace/", "project/app", "", AgentMdFile.AUTO) {
            paths += it
            "first"
        }
        assertEquals(listOf("/workspace/project/app/AGENT.md"), paths)
        assertEquals(AgentMdSource(paths.single(), "first"), first)
        paths.clear()
        val fallback = resolveAgentMd("/workspace", "/workspace/project/app/.", "  ", AgentMdFile.AUTO) {
            paths += it
            if (it.endsWith("/AGENT.md")) "\uFEFF  \n" else "second"
        }
        assertEquals(listOf("/workspace/project/app/AGENT.md", "/workspace/project/app/AGENTS.md"), paths)
        assertEquals(AgentMdSource(paths.last(), "second"), fallback)
    }

    @Test
    fun `missing or invalid cwd never searches ancestors or home`() = runTest {
        val paths = mutableListOf<String>()
        for (cwd in listOf("app", "../other", "/old/remote", "dir\u0000")) {
            assertNull(resolveAgentMd("/workspace", cwd, "", AgentMdFile.AUTO) { paths += it; null })
        }
        assertEquals(listOf("/workspace/app/AGENT.md", "/workspace/app/AGENTS.md"), paths)
        assertEquals("/", agentMdDirectory("/", null))
        assertEquals("/home/me", agentMdDirectory("/home/me/", ""))
    }

    @Test
    fun `explicit filename never falls back and global override bypasses IO`() = runTest {
        val paths = mutableListOf<String>()
        assertNull(resolveAgentMd("/repo", null, "", AgentMdFile.AGENT) { paths += it; "" })
        assertNull(resolveAgentMd("/repo", null, "", AgentMdFile.AGENTS) { paths += it; throw IOException() })
        val global = resolveAgentMd("/repo", "sub", "override", AgentMdFile.AGENTS) { paths += it; "file" }
        assertEquals(AgentMdSource(null, "override"), global)
        assertEquals(listOf("/repo/AGENT.md", "/repo/AGENTS.md"), paths)
    }

    @Test
    fun `limit is in UTF-8 bytes and cancellation propagates`() = runTest {
        assertTrue("a".repeat(AGENT_MD_MAX_BYTES).fitsAgentMdLimit())
        assertFalse("喵".repeat(AGENT_MD_MAX_BYTES / 3 + 1).fitsAgentMdLimit())
        val error = runCatching {
            resolveAgentMd("/", null, "", AgentMdFile.AUTO) { throw CancellationException() }
        }.exceptionOrNull()
        assertTrue(error is CancellationException)
    }

    @Test
    fun `ignore appends only anchored missing lines once with original line endings`() {
        assertEquals("/AGENT.md\n/AGENTS.md\n", agentMdIgnoreSuffix(""))
        val before = "# test\r\n/AGENT.md\r\n/other"
        val suffix = agentMdIgnoreSuffix(before)
        assertEquals("\r\n/AGENTS.md\r\n", suffix)
        assertEquals("", agentMdIgnoreSuffix(before + suffix))
        assertEquals("/AGENT.md\n", agentMdIgnoreSuffix("# /AGENT.md\n/AGENTS.md\n"))
    }
}
