package me.rerere.rikkahub.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import kotlin.uuid.Uuid

class ChatInjectionSettingsTest {
    private val storedMode = Uuid.random()
    private val chatMode = Uuid.random()
    private val server = Uuid.random()
    private val stored = Assistant(
        modeInjectionIds = setOf(storedMode),
        enabledSkills = setOf("shared", "assistant-only"),
        allowConversationSystemPrompt = true,
        systemPrompt = "original",
    )
    private val chat = Conversation(
        assistantId = stored.id,
        messageNodes = emptyList(),
        modeInjectionIds = setOf(chatMode),
        lorebookIds = setOf(Uuid.random()),
        customSystemPrompt = "legacy override",
        config = ConversationConfig(
            chatModelId = Uuid.random(),
            workspaceId = Uuid.random(),
            mcpServers = setOf(server),
            enabledSkills = setOf("shared", "chat-only"),
            builtInSearch = true,
        ),
    )

    @Test
    fun sameAdditionPreservesDivergentModeSelections() {
        val added = Uuid.random()
        val change: (Assistant) -> Assistant = { it.copy(modeInjectionIds = it.modeInjectionIds + added) }
        assertEquals(chat.copy(modeInjectionIds = setOf(chatMode, added)), chat.withInjectionUpdate(stored, change))
        assertEquals(stored.copy(modeInjectionIds = setOf(storedMode, added)), change(stored))
    }

    @Test
    fun toolChangesComposeWithoutReplacingWorkspaceOrBuiltInSearch() {
        val removeShared: (Assistant) -> Assistant = { it.copy(enabledSkills = it.enabledSkills - "shared") }
        val first = requireNotNull(chat.withInjectionUpdate(stored, removeShared))
        val second = requireNotNull(first.withInjectionUpdate(stored) { it.copy(mcpServers = it.mcpServers - server) })
        val result = second.withInjectionUpdate(stored) { it.copy(enableWebSearch = true) }
        assertEquals(setOf("assistant-only"), removeShared(stored).enabledSkills)
        assertEquals(
            chat.copy(config = requireNotNull(chat.config).copy(
                enableWebSearch = true,
                enabledSkills = setOf("chat-only"),
                mcpServers = emptySet(),
            )),
            result,
        )
    }

    @Test
    fun editingAssistantPromptDoesNotEraseExistingConversationOverride() {
        val edit: (Assistant) -> Assistant = { it.copy(systemPrompt = "new") }
        assertSame(chat, chat.withInjectionUpdate(stored, edit))
        assertEquals("new", edit(stored).systemPrompt)
        assertEquals("legacy override", chat.customSystemPrompt)
    }

    @Test
    fun emptyConversationDoesNotAcquireSnapshotUntilFirstSend() {
        val empty = Conversation(assistantId = stored.id, messageNodes = emptyList())
        assertSame(empty, empty.withInjectionUpdate(stored) { it.copy(enableWebSearch = true) })
    }

    @Test
    fun removingOneLorebookKeepsDifferentAssistantAndConversationSelections() {
        val shared = Uuid.random()
        val assistantOnly = Uuid.random()
        val owner = stored.copy(lorebookIds = setOf(shared, assistantOnly))
        val current = chat.copy(lorebookIds = chat.lorebookIds + shared)
        val remove: (Assistant) -> Assistant = { it.copy(lorebookIds = it.lorebookIds - shared) }
        assertEquals(chat, current.withInjectionUpdate(owner, remove))
        assertEquals(owner.copy(lorebookIds = setOf(assistantOnly)), remove(owner))
        assertSame(chat, chat.withInjectionUpdate(owner, remove))
    }

    @Test
    fun assistantOnlyTogglesLeavePinnedSettingsAndOverrideUntouched() {
        val change: (Assistant) -> Assistant = {
            it.copy(enableMemory = true, enableTimeReminder = true, enableRecentChatsReference = true)
        }
        assertSame(chat, chat.withInjectionUpdate(stored, change))
        assertEquals(change(stored.withConversation(chat)), change(stored).withConversation(chat))
    }

    @Test
    fun archivedOrMovedChatRejectsPendingChange() {
        assertNull(chat.copy(isArchived = true).withInjectionUpdate(stored) { error("archived") })
        assertNull(chat.copy(assistantId = Uuid.random()).withInjectionUpdate(stored) { error("moved") })
    }
}
