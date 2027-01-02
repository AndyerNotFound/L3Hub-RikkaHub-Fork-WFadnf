package me.rerere.rikkahub.data.ai.tools

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.workspace.WorkspaceLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class WorkspaceTargetsTest {
    @Test
    fun `upstream label cannot redirect a pending call to a reused name`() {
        val target = WorkspaceTarget(
            id = "12345678-112e-45ec-bd47-16f4407be0be",
            name = "prod",
            readyLayout = WorkspaceLayout(workspaceDir = "/work", writableRoots = listOf("/work")),
            toolModes = emptyMap(),
            supportsFileWrite = true,
        )
        val targets = WorkspaceToolTargets("workspace_read_file", listOf(target), target.id) { null }
        assertEquals(target, targets.resolve(buildJsonObject { put("workspace", "prod#12345678") }))
        assertThrows(IllegalStateException::class.java) {
            targets.resolve(buildJsonObject { put("workspace", "prod#98765432") })
        }
        assertEquals("issue #42", workspaceNameOfLabel("issue #42"))
    }
}
