package me.rerere.rikkahub.data.ai.transformers

import kotlinx.coroutines.test.runTest
import me.rerere.rikkahub.data.db.entity.WorkspaceEntity
import me.rerere.rikkahub.data.workspace.AGENT_MD_OVERRIDE_PATH
import me.rerere.rikkahub.data.workspace.AgentMdSource
import me.rerere.rikkahub.data.model.SandboxService
import me.rerere.rikkahub.data.model.SandboxWorkspaceSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class WorkspaceReminderTransformerTest {

    private val workspace = WorkspaceEntity(
        id = "ws", name = "test", root = "ws", createdAt = 0, updatedAt = 0, pathMaskEnabled = true,
    )

    @Test
    fun `new workspaces and missing documents add no instructions`() {
        assertFalse(workspace.agentMdEnabled)
        assertFalse(workspace.agentMdAllowEdit)
        assertFalse(workspace.agentMdGitIgnore)
        assertEquals("AUTO", workspace.agentMdFile)
        assertEquals("", buildAgentMdPrompt(workspace, AgentMdSource(null, "hidden"), emptySet()))
        assertEquals("", buildAgentMdPrompt(workspace.copy(agentMdEnabled = true), null, emptySet()))
    }

    @Test
    fun `history hides real roots even when the workspace does not mask its prompt`() {
        val unmasked = workspace.copy(pathMaskEnabled = false)
        val receipt = unmasked.agentMdReceipt("/workspace/app/AGENTS.md")
        assertEquals("~/app/AGENTS.md", receipt.path)
        assertEquals(unmasked.name, receipt.name)
        assertNull(unmasked.agentMdReceipt(null).path)
        assertEquals("~/AGENT.md", unmasked.agentMdReceipt("/outside/private/AGENT.md").path)
    }

    @Test
    fun `project document is always read only and its source respects masking`() {
        val prompt = buildAgentMdPrompt(
            workspace.copy(agentMdEnabled = true, agentMdAllowEdit = true),
            AgentMdSource("/workspace/app/AGENTS.md", "one project only"),
            setOf("workspace_edit_file"),
        )
        assertTrue(prompt.contains("~/app/AGENTS.md"))
        assertFalse(prompt.contains("/workspace/app"))
        assertTrue(prompt.contains("one project only"))
        assertTrue(prompt.contains("read-only"))
        assertFalse(prompt.contains(AGENT_MD_OVERRIDE_PATH))
    }

    @Test
    fun `only the global override may advertise edits and only with permission and an edit tool`() {
        val source = AgentMdSource(null, "use UTF-8")
        val tools = setOf("workspace_edit_file")
        val enabled = workspace.copy(agentMdEnabled = true, agentMdOverride = source.content)
        assertFalse(buildAgentMdPrompt(enabled, source, tools).contains(AGENT_MD_OVERRIDE_PATH))
        val editable = enabled.copy(agentMdAllowEdit = true)
        assertFalse(buildAgentMdPrompt(editable, source, emptySet()).contains(AGENT_MD_OVERRIDE_PATH))
        assertTrue(buildAgentMdPrompt(editable, source, tools).contains(AGENT_MD_OVERRIDE_PATH))
    }

    @Test
    fun `sandbox links are only offered with public access`() {
        val settings = SandboxWorkspaceSettings(
            service = SandboxService.CUSTOM,
            apiUrl = "https://api.example.com",
            domain = "example.com",
            template = "base",
            workspaceDir = "/home/user",
        )
        assertTrue(!sandboxPortsLine(settings).contains("https://"))

        assertTrue(sandboxPortsLine(settings.copy(publicAccess = true)).contains("https://<port>-<sandbox host>"))
    }

    @Test
    fun `file links are only offered where the app can open them`() {
        val local = fileLinksLine("/workspace", canOpen = true, showsImages = true)
        assertTrue(local.contains("](/workspace/report.html)"))
        assertTrue(local.contains("![description](/workspace/chart.png)"))

        val remote = fileLinksLine("/home/user", canOpen = true, showsImages = false)
        assertTrue(remote.contains("](/home/user/report.html)"))
        assertTrue(!remote.contains("!["))

        assertTrue(!fileLinksLine("/home/user", canOpen = false, showsImages = false).contains("]("))
    }

    @Test
    fun `os-release should prefer pretty name`() {
        val content = """
            NAME="Alpine Linux"
            ID=alpine
            VERSION_ID=3.24.1
            PRETTY_NAME="Alpine Linux v3.24"
            HOME_URL="https://alpinelinux.org/"
        """.trimIndent()
        assertEquals("Alpine Linux v3.24", parseOsReleaseName(content))
    }

    @Test
    fun `os-release should fall back to name and version`() {
        val content = """
            # comment
            NAME='Ubuntu'
            VERSION_ID="24.04"
        """.trimIndent()
        assertEquals("Ubuntu 24.04", parseOsReleaseName(content))
    }

    @Test
    fun `os-release without name should return null`() {
        assertNull(parseOsReleaseName("ID=unknown\nnot a key value line\n"))
    }

    @Test
    fun `os-release name should be sanitized and truncated`() {
        val name = parseOsReleaseName("PRETTY_NAME=\"Distro\u0007 ${"x".repeat(200)}\"")!!
        assertEquals(80, name.length)
        assertEquals("Distro x", name.take(8))
    }

    @Test
    fun `remote environment should be loaded once per config`() = runTest {
        val cache = RemoteEnvironmentCache()
        var loads = 0
        val load = suspend { RemoteEnvironment("/bin/bash", "Debian ${++loads}") }

        assertEquals("Debian 1", cache.get("w", "config-a", load).getOrThrow().distro)
        assertEquals("Debian 1", cache.get("w", "config-a", load).getOrThrow().distro)
        // 连接配置改了, 可能已经换了一台机器
        assertEquals("Debian 2", cache.get("w", "config-b", load).getOrThrow().distro)
        assertEquals(2, loads)
    }

    @Test
    fun `remote failure should be reused until it expires`() = runTest {
        var now = 0L
        val cache = RemoteEnvironmentCache(failureTtlMillis = 60_000, now = { now })
        var loads = 0
        val failing = suspend {
            loads++
            throw IOException("unreachable")
        }

        assertTrue(cache.get("w", "config", failing).isFailure)
        now = 59_999
        assertTrue(cache.get("w", "config", failing).isFailure)
        assertEquals(1, loads)

        now = 60_000
        val recovered = cache.get("w", "config") { RemoteEnvironment("/bin/sh", null) }
        assertEquals("/bin/sh", recovered.getOrThrow().shell)
    }
}
