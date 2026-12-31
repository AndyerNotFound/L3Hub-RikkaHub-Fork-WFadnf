package me.rerere.rikkahub.data.model

import kotlin.uuid.Uuid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WorkspaceFolderBindingTest {
    @Test
    fun `normalizes absolute folders and rejects non-absolute paths`() {
        assertEquals(
            listOf("/root", "/workspace", "/workspace/src"),
            WorkspaceFolderBinding.normalizeSet(
                listOf("src", "/workspace/./src", "/workspace/other/../src", "/root", "/workspace"),
            ).toList(),
        )
        assertNull(WorkspaceFolderBinding.normalizeAbsolute("relative"))
        assertNull(WorkspaceFolderBinding.normalizeAbsolute("../outside"))
    }

    @Test
    fun `converts default folder only inside files root`() {
        assertEquals("src", WorkspaceFolderBinding.filesRelative("/workspace", "/workspace/src"))
        assertEquals("", WorkspaceFolderBinding.filesRelative("/workspace", "/workspace"))
        assertNull(WorkspaceFolderBinding.filesRelative("/workspace", "/workspace-other"))
        assertNull(WorkspaceFolderBinding.defaultCwdRelative("/workspace", "/workspace"))
        assertNull(WorkspaceFolderBinding.defaultCwdRelative("/workspace", "/tmp"))
        assertEquals("src", WorkspaceFolderBinding.defaultCwdRelative("/workspace", "/workspace/src"))
    }

    @Test
    fun `selection stores absolute folders and clears legacy cwd`() {
        val source = Conversation(
            assistantId = Uuid.random(),
            messageNodes = emptyList(),
            workspaceCwd = "legacy",
            workspaceCwds = mapOf("a" to "old"),
            workspaceFolderBindings = mapOf("a" to setOf("/workspace/old")),
        )
        val updated = source.withWorkspaceFolderSelection(
            workspaceId = "a",
            primaryWorkspaceId = "a",
            folders = setOf("/workspace/new", "/tmp/rootfs"),
            defaultCwdRelative = "new",
        )

        assertEquals(null, updated?.workspaceCwd)
        assertEquals(mapOf("a" to "new"), updated?.workspaceCwds)
        assertEquals(
            mapOf("a" to setOf("/tmp/rootfs", "/workspace/new")),
            updated?.workspaceFolderBindings,
        )
    }

    @Test
    fun `reset removes binding and does not resurrect legacy cwd`() {
        val source = Conversation(
            assistantId = Uuid.random(),
            messageNodes = emptyList(),
            workspaceCwd = "legacy",
            workspaceFolderBindings = mapOf("a" to setOf("/workspace/src")),
        )
        val updated = source.withWorkspaceFolderSelection(
            workspaceId = "a",
            primaryWorkspaceId = "a",
            folders = emptySet(),
            defaultCwdRelative = null,
        )

        assertEquals(null, updated?.workspaceCwd)
        assertEquals(emptyMap<String, String>(), updated?.workspaceCwds)
        assertEquals(emptyMap<String, Set<String>>(), updated?.workspaceFolderBindings)
    }

    @Test
    fun `display path respects path masking`() {
        assertEquals("~/src", WorkspaceFolderBinding.displayPath("/workspace", "/workspace/src", true))
        assertEquals("~/", WorkspaceFolderBinding.displayPath("/workspace", "/workspace", true))
        assertEquals("/rootfs/project", WorkspaceFolderBinding.displayPath("/workspace", "/rootfs/project", true))
        assertEquals("/workspace/src", WorkspaceFolderBinding.displayPath("/workspace", "/workspace/src", false))
    }
}