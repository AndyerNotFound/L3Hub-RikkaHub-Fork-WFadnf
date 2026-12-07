package me.rerere.rikkahub.data.ai.bridge

import me.rerere.rikkahub.data.ai.tools.local.LocalToolOption
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.ExecutionPermission
import org.junit.Assert.*
import org.junit.Test
import kotlin.uuid.Uuid

class BridgeCapabilitiesTest {
    @Test
    fun `every permission pair takes the stricter level`() {
        ExecutionPermission.entries.forEach { parent -> ExecutionPermission.entries.forEach { target ->
            val result = delegatedCapabilities(Assistant(executionPermission = parent), Assistant(executionPermission = target))
            assertEquals(ExecutionPermission.entries[minOf(parent.ordinal, target.ordinal)], result.executionPermission)
        } }
    }

    @Test
    fun `target persona is preserved while all capability selectors intersect`() {
        val common = Uuid.random()
        val targetOnly = Uuid.random()
        val parent = Assistant(workspaceIds = setOf(common), mcpServers = setOf(common),
            enabledSkills = setOf("shared"), localTools = listOf(LocalToolOption.TimeInfo),
            allowedSubAgentIds = setOf(common))
        val target = Assistant(systemPrompt = "Target persona", workspaceId = targetOnly, workspaceIds = setOf(common),
            mcpServers = setOf(common, targetOnly), enabledSkills = setOf("shared", "private"),
            localTools = listOf(LocalToolOption.TimeInfo, LocalToolOption.SubAgent),
            enableWebSearch = true, enableRecentChatsReference = true, allowedSubAgentIds = setOf(common, targetOnly))
        val actual = delegatedCapabilities(parent, target)
        assertEquals(target.id, actual.id)
        assertEquals(target.systemPrompt, actual.systemPrompt)
        assertEquals(setOf(common), actual.allWorkspaceIds)
        assertEquals(setOf(common), actual.mcpServers)
        assertEquals(setOf("shared"), actual.enabledSkills)
        assertEquals(listOf(LocalToolOption.TimeInfo), actual.localTools)
        assertEquals(setOf(common), actual.allowedSubAgentIds)
        assertFalse(actual.enableWebSearch)
        assertFalse(actual.enableRecentChatsReference)
    }

    @Test
    fun `private memory cannot be gained through delegation`() {
        val enabled = Assistant(enableMemory = true, useGlobalMemory = true)
        assertTrue(delegatedCapabilities(enabled, enabled).enableMemory)
        assertFalse(delegatedCapabilities(enabled.copy(useGlobalMemory = false), enabled).enableMemory)
        assertFalse(delegatedCapabilities(enabled, enabled.copy(useGlobalMemory = false)).enableMemory)
        assertFalse(delegatedCapabilities(enabled.copy(enableMemoryWrite = false), enabled).enableMemoryWrite)
    }

    @Test
    fun `an empty parent target list remains empty through every generation`() {
        val target = Assistant(isSubAgent = true, allowedSubAgentIds = setOf(Uuid.random()))
        assertTrue(delegatedCapabilities(Assistant(), target).allowedSubAgentIds.isEmpty())
    }
}
