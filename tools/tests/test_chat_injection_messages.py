"""Static guards for persistent context/tool injection messages; no Android build needed."""
from pathlib import Path
import re
import unittest
import xml.etree.ElementTree as ET

UI = Path(__file__).resolve().parents[2] / "app/src/main/java/me/rerere/rikkahub/ui"
CHAT = UI / "pages/chat"


class ChatInjectionMessagesTest(unittest.TestCase):
    def setUp(self) -> None:
        self.page = (CHAT / "ChatPage.kt").read_text(encoding="utf-8")
        self.list = (CHAT / "ChatList.kt").read_text(encoding="utf-8")
        self.empty = (CHAT / "ChatEmptyState.kt").read_text(encoding="utf-8")
        self.host = (CHAT / "ChatInjectionMessages.kt").read_text(encoding="utf-8")

    def test_both_entries_are_persistent_and_one_shared_index(self) -> None:
        self.assertEqual(1, self.list.count('item(key = "ChatInjectionMessages")'))
        self.assertLess(self.list.index('item(key = "ChatInjectionMessages")'),
                        self.list.index("itemsIndexed("))
        self.assertIn("injectionMessages: @Composable () -> Unit", self.list)
        self.assertNotIn("if (conversation.messageNodes.isNotEmpty())", self.list.split(
            'item(key = "ChatInjectionMessages")', 1)[1].split("itemsIndexed(", 1)[0])
        self.assertEqual(2, self.host.count("        InjectionMessage("))
        self.assertLess(self.host.index("R.string.chat_injection_tools"), self.host.index("R.string.prompt_page_title"))
        self.assertIn("injectionMessages = if (hasMessages) null else injectionMessages,", self.page)

    def test_empty_chat_host_is_scrollable_and_uses_same_messages(self) -> None:
        content = self.empty.split("internal fun EmptyChatContent(", 1)[1].split("\n@Composable", 1)[0]
        self.assertIn(".verticalScroll(rememberScrollState(), enabled = scrollEnabled)", content)
        self.assertEqual(1, content.count("injectionMessages()"))
        self.assertIn("ChatInjectionMessages(", self.page)
        self.assertIn("settings = state.setting,", self.page)
        self.assertIn("onClearOverride = { state.vm.updateConversationSystemPrompt(null) }", self.page)

    def test_archive_mode_never_edits_or_uses_stale_snapshot(self) -> None:
        self.assertIn("editable = canWrite && !generating", self.page)
        self.assertIn("state.assistant.id == conversationAssistantId", self.page)
        self.assertIn("editable: Boolean,", self.host)
        self.assertIn("onUpdate: ((Assistant) -> Assistant) -> Unit,", self.host)
        self.assertNotIn("onConversationSystemPromptChange", self.page + self.list)

    def test_preview_is_only_parsed_when_visible(self) -> None:
        self.assertIn("val needsRequestPreview = detailsOverlayVisible ||", self.page)
        self.assertIn("(toolsExpanded && messagesVisible && (!hasMessages || firstItemVisible))", self.page)
        self.assertIn("state.chatListState.firstVisibleItemIndex == 0", self.page)
        self.assertIn("if (quotaModal)", self.page)
        self.assertNotIn("LazyColumn(", self.host)


    def test_tool_cards_use_real_previews_and_the_same_permission_checks(self) -> None:
        tools = (CHAT / "ChatToolInjectionContent.kt").read_text()
        local = (UI / "pages/assistant/detail/AssistantLocalToolPage.kt").read_text()
        for text in (local, tools):
            self.assertIn("rememberLocalToolToggleGuard", text)
            self.assertIn("PhoneUseManager.isSupported", text)
        self.assertIn("calendarPermissionState.requestPermissions()", local)
        self.assertIn("guard.toggle(option, it)", tools)
        self.assertIn("ToolDescriptionRow(tool)", tools)
        self.assertIn("preview?.tools.orEmpty().groupBy", tools)
        self.assertIn("groups[null]", tools)
        self.assertIn("enabled = editable && options.enable", tools)
        self.assertIn("names + skill.name else names - skill.name", tools)
        self.assertNotIn("emptySet()", tools)
        self.assertNotIn("settingsStore.update", tools)

    def test_mcp_origin_survives_registration_and_preview_without_name_matching(self) -> None:
        root = Path(__file__).resolve().parents[2]
        core = (root / "ai/src/main/java/me/rerere/ai/core/Tool.kt").read_text()
        factory = (UI.parent / "data/ai/tools/ChatToolFactory.kt").read_text()
        preview = (UI.parent / "data/ai/ChatRequestFactory.kt").read_text()
        tools = (CHAT / "ChatToolInjectionContent.kt").read_text()
        details = (CHAT / "ConversationDetailsPanel.kt").read_text()
        self.assertRegex(core, r"@Transient\s+val mcpServerId: Uuid\? = null")
        self.assertIn("mcpServerId = serverId,", factory)
        self.assertIn("mcpServerId = tool.mcpServerId,", preview)
        self.assertIn("tool.mcpServerId != null -> tool.mcpServerId", tools)
        self.assertNotIn('substringBefore("__")', tools)
        self.assertNotIn("associateBy { it.commonOptions.name }", tools)
        self.assertIn("key(server.id)", tools)
        self.assertIn("if (checked) groups[server.id].orEmpty() else emptyList()", tools)
        self.assertEqual(2, details.count("key(tool.mcpServerId, tool.name)"))

    def test_resume_refreshes_skill_switches_and_visible_preview(self) -> None:
        tools = (CHAT / "ChatToolInjectionContent.kt").read_text()
        skills = tools.split("val skills by produceState", 1)[1].split("if (skills.isNotEmpty()", 1)[0]
        self.assertIn("skillManager, lifecycle", skills)
        self.assertIn("lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED)", skills)
        self.assertIn("withContext(Dispatchers.IO) { skillManager.listSkills()", skills)
        preview = self.page.split("val requestPreviewState by produceState", 1)[1]
        resume = preview.index("previewLifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED)")
        self.assertLess(preview.index("if (!needsRequestPreview)"), resume)
        self.assertLess(resume, preview.index("state.vm.buildRequestPreview()"))

    def test_prompt_explicit_save_and_independent_override(self) -> None:
        prompts = (CHAT / "ChatPromptInjectionContent.kt").read_text()
        editor = (CHAT / "ConversationSystemPromptCard.kt").read_text()
        self.assertIn("systemPrompt = assistant.systemPrompt", prompts)
        self.assertIn("assistant.allowConversationSystemPrompt && it.isNotBlank()", prompts)
        self.assertIn("onSave = { text -> onUpdate { it.copy(systemPrompt = text) } }", prompts)
        self.assertNotIn("rememberSaveable", editor)
        self.assertIn("readOnly = !editable", editor)
        self.assertIn("if (confirming && editable)", editor)
        self.assertEqual(1, editor.count("onClear()"))
        self.assertIn("onClick = { onSave(draft) }", editor)
        self.assertIn("cardGroupShapes(index, modes.size)", prompts)
        self.assertIn("cardGroupShapes(index, lorebooks.size)", prompts)
        self.assertIn("enabled = editable && mode.enabled", prompts)
        self.assertIn("enabled = editable && book.enabled", prompts)
        self.assertNotIn("LazyColumn(", prompts)

    def test_persistence_rechecks_owner_and_never_writes_whole_assistant(self) -> None:
        data = UI.parent / "data/model/ChatInjectionSettings.kt"
        snapshot = data.read_text()
        self.assertIn("if (isArchived || assistantId != stored.id) return null", snapshot)
        self.assertIn("config ?: return this", snapshot)
        self.assertIn("change(stored.withConversation(this))", snapshot)
        self.assertNotIn("customSystemPrompt =", snapshot)
        service = (UI.parent / "service/ChatService.kt").read_text()
        update = service.split("internal suspend fun updateInjectionSettings(", 1)[1].split("\n    }", 1)[0]
        self.assertIn("session.getJob() != null", update)
        self.assertIn("settingsStore.updateAssistant(assistantId, change)", update)
        self.assertIn("if (snapshotChanged) conversationRepo.updateConversationConfig(updated)", update)
        self.assertNotIn("getCurrentAssistant()", update)

    def test_restoration_and_map_use_the_same_index_conversion(self) -> None:
        page_map = (CHAT / "ChatListPreview.kt").read_text()
        anchor = (CHAT / "ChatScrollAnchor.kt").read_text()
        saved = (CHAT / "ChatPosition.kt").read_text()
        self.assertIn("messageIndexFromChatList(chatListState.firstVisibleItemIndex)", page_map)
        self.assertEqual(2, page_map.count("onJumpToMessage(chatListIndex(round.firstIndex))"))
        self.assertIn("chatListIndex(currentNodes.lastIndex)", anchor)
        self.assertIn("return minHeight", anchor)
        self.assertIn("index == null -> ChatPosition.Header", saved)
        self.assertEqual(2, saved.count("list.requestScrollToItem(chatListIndex(index)"))
        self.assertIn("state.chatListState.requestScrollToItem(chatListIndex(index))", self.page)

    def test_every_editor_string_is_localized(self) -> None:
        sources = [*CHAT.glob("*Injection*.kt"), CHAT / "ConversationSystemPromptCard.kt"]
        ids = set(re.findall(r"R\.string\.(\w+)", "".join(p.read_text() for p in sources)))
        self.assertIn("chat_injection_tools", ids)
        for locale in ("values", "values-zh", "values-zh-rTW"):
            resources = ET.parse(UI.parents[4] / "res" / locale / "strings.xml")
            names = [entry.get("name") for entry in resources.findall("string")]
            self.assertEqual([], sorted(name for name in ids if names.count(name) != 1), locale)


if __name__ == "__main__":
    unittest.main()
