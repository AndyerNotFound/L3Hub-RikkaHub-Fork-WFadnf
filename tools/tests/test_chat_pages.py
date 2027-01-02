"""Non-building layout contract checks; gestures still need device verification."""
from pathlib import Path
import unittest
import xml.etree.ElementTree as ET

CHAT = Path(__file__).resolve().parents[2] / "app/src/main/java/me/rerere/rikkahub/ui/pages/chat"
PAGE = (CHAT / "ChatPage.kt").read_text(encoding="utf-8")
LIST = (CHAT / "ChatList.kt").read_text(encoding="utf-8")


class ChatPagesTest(unittest.TestCase):
    def test_position_is_restored_once_per_mount_not_on_resume(self):
        position = (CHAT / "ChatPosition.kt").read_text(encoding="utf-8")
        self.assertNotIn("LifecycleResumeEffect", position)
        self.assertNotIn("withTimeoutOrNull", position)
        self.assertNotIn("LaunchedEffect(vm, nodeId)", PAGE)
        effect = position.split("DisposableEffect(vm, list) {", 1)[1]
        self.assertLess(effect.index("restoreChatPosition("), effect.index("onDispose {"))
        self.assertIn("list.captureViewport(", effect.split("onDispose {", 1)[1])
        self.assertIn("if (messagesVisible) ChatPositionEffect(", PAGE)
        self.assertLess(PAGE.index("ChatPositionEffect("), PAGE.index("ChatList("))

    def test_map_selection_disarms_follow_before_requesting_position(self):
        jump = PAGE.split("onJumpToMessage = { index ->", 1)[1].split("onToolApproval =", 1)[0]
        self.assertLess(jump.index("onReadingJump()"), jump.index("requestScrollToItem(index)"))
        self.assertNotIn("scope.launch", jump)
        self.assertLess(LIST.index("ChatFollowLock("), LIST.index("scrollAnchor.restoringReading = false"))

    def test_new_chat_pull_setting_is_a_separate_switch_item(self):
        settings_page = (
            CHAT.parent / "setting/SettingPreferencesGeneralPage.kt"
        ).read_text(encoding="utf-8")
        self.assertNotIn('swipeToConversationMap', settings_page)
        self.assertNotIn('.previewSwipeGesture(', LIST)
        self.assertIn('checked = displaySetting.swipeUpToNewChat', settings_page)

    def test_chat_view_swipe_opens_tree_and_map_on_opposite_sides(self):
        swipe = (CHAT / "ChatListSwipe.kt").read_text(encoding="utf-8")
        call = PAGE.split(".chatViewSwipe(", 1)[1].split("),", 1)[0]
        self.assertIn("progress = previewProgress", call)
        self.assertIn("onViewChange = actions.onViewChange", call)
        self.assertIn("enabled = hasMessages && !reading && !selectionState.selecting && !archived && !fullscreen", call)
        self.assertIn("actions.onViewChange(view.back())", PAGE)
        self.assertIn("Map(-1f), TaskTree(1f)", swipe)
        self.assertIn("viewConfiguration.touchSlop", swipe)
        self.assertIn(".changes.singleOrNull()", swipe)
        self.assertIn("if (change.isConsumed) break", swipe)
        self.assertIn("completed = change.changedToUp()", swipe)
        self.assertIn("tracker.calculateVelocity()", swipe)
        self.assertIn("onPostScroll(", swipe)
        self.assertLess(swipe.index("progress.snapTo("), swipe.index("finally {"))
        self.assertLess(swipe.index("finally {"), swipe.index("changeView(target)"))
        top = (CHAT / "ChatTopBar.kt").read_text(encoding="utf-8")
        self.assertNotIn("chat_page_conversation_map", top)
        self.assertNotIn("chat_task_tree_button", top)

    def test_more_features_terminal_uses_one_bottom_sheet_in_both_layouts(self):
        route = PAGE.split("FloatingBarItem.TERMINAL ->", 1)[1].split("FloatingBarItem.SEARCH", 1)[0]
        self.assertIn("showTerminalSheet = true", route)
        self.assertIn("Screen.Workspaces", route)
        self.assertNotIn("Screen.WorkspaceTerminal", route)
        self.assertNotIn("threePane", route)
        self.assertIn("visible = showTerminalSheet && canWrite", PAGE)
        sheet = (CHAT / "ChatPickerSheets.kt").read_text().split("fun ChatTerminalSheet(", 1)[1]
        self.assertIn("SheetDisplayMode.Bottom", sheet)
        self.assertIn("containerDpSize.height / 2", sheet)
        self.assertIn("SheetDetent.Height(halfHeight", sheet)
        self.assertIn("workspaces.singleOrNull()", sheet)
        self.assertIn("selectedId = candidate.id", sheet)
        self.assertIn("WorkspaceTerminalPane(", sheet)
        self.assertNotIn("closeTab(", sheet)

    def test_composer_tracks_messages_not_the_scaffold(self):
        self.assertNotIn("treeProgress", PAGE)
        bottom = PAGE.split("bottomBar = {", 1)[1].split("containerColor = Color.Transparent", 1)[0]
        self.assertIn(".messagePageMotion(previewProgress,", bottom)
        self.assertIn("previewProgress = previewProgress,", PAGE)
        self.assertEqual(1, LIST.count(".messagePageMotion(previewProgress,"))
        self.assertIn(".messagePageMotion(previewProgress,", LIST.split("ChatListNormal(", 1)[0])

    def test_message_content_sampling_is_disabled_only_while_map_is_visible(self):
        self.assertIn("contentSource = contentSource.takeUnless { showMap }", LIST)

    def test_browsing_pages_share_insets_and_open_the_selected_conversation(self):
        preview = PAGE.split("val browsePadding = PaddingValues(", 1)[1].split("Box(", 1)[0]
        self.assertIn("bottom = maxOf(", preview)
        self.assertIn("safeArea.calculateBottomPadding()", preview)
        self.assertIn("insets.asPaddingValues().calculateBottomPadding() + PageDockClearance", preview)
        arguments = LIST.split("ChatListPreview(", 1)[1].split(")", 1)[0]
        self.assertIn("innerPadding = browsePadding", arguments)
        tree = LIST.split("SubAgentTaskTree(", 1)[1].split(")", 1)[0]
        self.assertIn("innerPadding = browsePadding", tree)
        self.assertIn("onOpenConversation = onOpenConversation", tree)
        self.assertIn("navigateToChatPage(state.navController, chatId = id)", PAGE)
        self.assertIn('SaveableStateProvider("tree")', LIST)
        self.assertIn('SaveableStateProvider("map")', LIST)
        self.assertIn("previewProgress.value < 0f", LIST)
        self.assertIn("previewProgress.value > 0f", LIST)


class RetiredSubAgentEntryPointsTest(unittest.TestCase):
    def test_legacy_web_conversation_entrypoints_stay_removed(self):
        root = Path(__file__).resolve().parents[2]
        app = root / "app/src/main/java/me/rerere/rikkahub"
        web = root / "web-ui/app"
        routes = (app / "web/routes/ConversationRoutes.kt").read_text(encoding="utf-8")
        dto = (app / "web/dto/WebDto.kt").read_text(encoding="utf-8")
        self.assertNotIn("/subagents", routes)
        self.assertNotIn("SubAgentConversationDto", dto)

        web_route = (web / "routes/conversations.tsx").read_text(encoding="utf-8")
        web_message = (web / "components/message/chat-message.tsx").read_text(encoding="utf-8")
        self.assertNotIn("useSubAgents", web_route)
        self.assertNotIn("SubAgentDialog", web_route)
        self.assertNotIn("SubAgentNoticeCard", web_message)
        for retired in (
            web / "hooks/use-subagents.ts",
            web / "components/chat/subagent-dialog.tsx",
        ):
            self.assertFalse(retired.exists(), str(retired))


class SubAgentConfigurationEntryPointsTest(unittest.TestCase):
    def setUp(self):
        root = Path(__file__).resolve().parents[2]
        self.app = root / "app/src/main/java/me/rerere/rikkahub"

    def test_model_settings_reuses_multi_select_drawer_and_shows_selected_icons(self):
        model_page = (self.app / "ui/pages/setting/SettingModelPage.kt").read_text(encoding="utf-8")
        self.assertIn("setting_model_page_sub_agent_models", model_page)
        self.assertIn("ModelMultiListSheet(", model_page)
        self.assertIn("state = subAgentModels", model_page)
        self.assertIn("selectedSubAgentModels.take(DisplayedSubAgentIcons)", model_page)
        self.assertIn("AutoAIIcon(", model_page)
        self.assertIn("subAgentModelIds = ordered", model_page)

        model_list = (self.app / "ui/components/ai/ModelList.kt").read_text(encoding="utf-8")
        self.assertIn("fun ModelMultiListSheet(", model_list)
        self.assertIn("onMultiSelect = { selected ->", model_list)
        self.assertIn("onSelectionChange(selected)", model_list)
        self.assertIn("if (onMultiSelect == null) {", model_list)
        self.assertIn("onSelect = onSelect,", model_list)

        picker = (self.app / "ui/components/ai/ModelPickerTwoPane.kt").read_text(encoding="utf-8")
        self.assertIn("selectedModelIds: Set<Uuid>? = null", picker)
        self.assertIn("model.id in selectedModelIds", picker)
        self.assertIn("selectedIds - model.id", picker)
        self.assertIn("selectedIds + model.id", picker)

    def test_assistant_local_tools_restore_dispatch_switch_and_return_details(self):
        page = (self.app / "ui/pages/assistant/detail/AssistantLocalToolPage.kt").read_text(encoding="utf-8")
        self.assertIn("checked = LocalToolOption.SubAgent in assistant.localTools", page)
        self.assertIn("onLongClick = { openRuntime(LocalToolOption.SubAgent) }", page)
        self.assertIn("assistant_page_local_tools_sub_agent_title", page)
        self.assertIn("assistant_page_local_tools_sub_agent_send", page)
        self.assertIn("assistant_page_local_tools_sub_agent_stop", page)
        self.assertIn("assistant_page_local_tools_sub_agent_patch", page)
        self.assertIn("assistant_page_local_tools_sub_agent_review", page)

        options = (self.app / "data/ai/tools/local/LocalToolOptionNames.kt").read_text(encoding="utf-8")
        self.assertIn(
            'LocalToolOption.SubAgent -> listOf("send_subagent", "stop_subagent", "patch_subagent", "review_subagent")',
            options,
        )

    def test_new_subagent_labels_exist_in_supported_locales(self):
        root = Path(__file__).resolve().parents[2] / "app/src/main/res"
        keys = {
            "sub_agent_badge",
            "home_page_show_sub_agent_conversations",
            "task_tree_title",
            "task_tree_state_awaiting_approval",
            "task_tree_state_stopped",
            "task_tree_state_interrupted",
            "setting_model_page_sub_agent_models",
            "setting_model_page_sub_agent_models_desc",
            "setting_model_page_sub_agent_models_empty",
            "assistant_page_local_tools_sub_agent_title",
            "assistant_page_local_tools_sub_agent_desc",
            "assistant_page_local_tools_sub_agent_send",
            "assistant_page_local_tools_sub_agent_stop",
            "assistant_page_local_tools_sub_agent_patch",
            "assistant_page_local_tools_sub_agent_review",
        }
        for locale in ("values", "values-zh", "values-zh-rTW"):
            names = {node.attrib["name"] for node in ET.parse(root / locale / "strings.xml").getroot().findall("string")}
            self.assertTrue(keys <= names, (locale, keys - names))
