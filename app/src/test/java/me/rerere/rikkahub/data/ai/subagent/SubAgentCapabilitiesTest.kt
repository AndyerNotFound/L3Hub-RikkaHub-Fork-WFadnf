package me.rerere.rikkahub.data.ai.subagent

import me.rerere.rikkahub.data.ai.tools.local.LocalToolOption
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.ExecutionPermission
import org.junit.Assert.*
import org.junit.Test
import kotlin.uuid.Uuid

class SubAgentCapabilitiesTest {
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

    /**
     * 孙代理拿到的是两层的交集，不是中间那一层自己的设置。
     *
     * 派发时父会话如果已经带着快照，就从快照继续收；这条路径错了，孙代理会比祖父拿到更多能力。
     */
    @Test
    fun `a grandchild inherits the narrowed snapshot of its parent, not the parent's own profile`() {
        val shared = Uuid.random()
        val rootOnly = Uuid.random()
        val root = Assistant(enabledSkills = setOf("shared"), workspaceIds = setOf(shared))
        val middle = Assistant(enabledSkills = setOf("shared", "root-private"), workspaceIds = setOf(shared, rootOnly))
        val leaf = Assistant(
            enabledSkills = setOf("shared", "root-private", "leaf-private"),
            // leaf 自己要声明 shared，交集后才留得下来；没声明就一个工作区都不该继承
            workspaceIds = setOf(shared, rootOnly),
        )

        val middleSnapshot = delegatedCapabilities(root, middle)
        assertEquals(setOf("shared"), middleSnapshot.enabledSkills)

        val leafSnapshot = delegatedCapabilities(middleSnapshot, leaf)
        assertEquals(setOf("shared"), leafSnapshot.enabledSkills)
        assertEquals(setOf(shared), leafSnapshot.allWorkspaceIds)
    }
}
