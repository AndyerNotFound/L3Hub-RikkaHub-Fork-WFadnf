"""Non-compiling guards for the shared conversation usage entrypoint."""
from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[2]
UI = ROOT / "app/src/main/java/me/rerere/rikkahub/ui"
CHAT = UI / "pages/chat"
MESSAGE = UI / "components/message"
CALLBACK = "onShowConversationUsage"


class ChatUsageEntrypointsTest(unittest.TestCase):
    def test_page_passes_one_usage_action_to_input_and_message_list(self):
        source = (CHAT / "ChatPage.kt").read_text()
        self.assertIn(
            f"val {CALLBACK} = {{ openPane(ChatSidePane.Usage) }}",
            source,
        )
        self.assertEqual(1, source.count("openPane(ChatSidePane.Usage)"))
        input_content = source.split("ChatInput(", 1)[1].split("ChatList(", 1)[0]
        message_list = source.split("ChatList(", 1)[1]
        self.assertIn(f"onShowUsage = {CALLBACK},", input_content)
        self.assertIn(f"{CALLBACK} = {CALLBACK}.takeUnless {{ reading }},", message_list)
        self.assertIn("val reading = view == ChatPageView.Reading", source)

    def test_usage_action_reaches_the_message_statistics_line(self):
        source = (CHAT / "ChatList.kt").read_text()
        public_list, normal_list = source.split("private fun ChatListNormal(", 1)
        for section in (public_list, normal_list):
            self.assertIn(f"{CALLBACK}: (() -> Unit)?", section)
            self.assertIn(f"{CALLBACK} = {CALLBACK},", section)
        message = (MESSAGE / "ChatMessage.kt").read_text()
        nerd_line = message.split("ChatMessageNerdLine(", 1)[1].split(")", 1)[0]
        self.assertIn(f"{CALLBACK}: (() -> Unit)? = null,", message)
        self.assertIn(f"{CALLBACK} = {CALLBACK},", nerd_line)

    def test_chat_statistics_do_not_open_a_second_local_sheet(self):
        source = (MESSAGE / "ChatMessageNerdLine.kt").read_text()
        self.assertRegex(
            source,
            rf"if \({CALLBACK} == null\)\s*\{{\s*SaltModalSheet\(",
        )
        self.assertRegex(
            source,
            rf"onClick =\s*\{{\s*if \({CALLBACK} != null\)\s*\{{\s*"
            rf"{CALLBACK}\(\)\s*\}} else \{{\s*showUsage = true",
        )

    def test_long_press_routes_to_stats_and_current_model_test(self):
        line = (MESSAGE / "ChatMessageNerdLine.kt").read_text()
        self.assertIn("onLongClick = { navController.navigate(Screen.Stats) }", line)
        composer = (UI / "components/ai/ChatInput.kt").read_text()
        self.assertIn("chatModel.findModelProviderFromList(settings.providers)", composer)
        self.assertRegex(composer, r"onTestModel = .*showTestSheet = true")
        sheet = composer.split("ProviderConnectionTestSheet(", 1)[1].split(")", 1)[0]
        self.assertIn("visible = showTestSheet,", sheet)
        self.assertIn("internalProvider = provider,", sheet)
        self.assertIn("initialModel = chatModel,", sheet)
        self.assertIn("onDismissRequest = { showTestSheet = false }", sheet)
        tester = (UI / "pages/setting/components/ProviderConnectionTester.kt").read_text()
        self.assertIn("initialModel ?: internalProvider.models.firstOrNull", tester)

    def test_standalone_previews_keep_the_existing_message_details(self):
        source = (MESSAGE / "ChatMessageNerdLine.kt").read_text()
        self.assertIn(f"{CALLBACK}: (() -> Unit)? = null,", source)
        self.assertIn("UsageDetails(stats, contextLength, cost)", source)
        for relative_path in (
            "pages/chat/SubAgentConversationWindow.kt",
            "pages/assistant/detail/AssistantPromptPage.kt",
        ):
            self.assertNotIn(CALLBACK, (UI / relative_path).read_text())

    def test_shared_usage_host_preserves_portrait_and_landscape_routing(self):
        source = (CHAT / "ChatPage.kt").read_text()
        open_pane = source.split("fun openPane(pane: ChatSidePane)", 1)[1].split(
            f"val {CALLBACK}", 1
        )[0]
        self.assertRegex(
            open_pane,
            r"if \(state.threePane\)\s*\{\s*paneTabs.open\(pane\)\s*return",
        )
        self.assertIn("ChatSidePane.Usage -> showUsageSheet = true", open_pane)
        self.assertIn("visible = showUsageSheet && !state.threePane,", source)
        sheet = source.split("visible = showUsageSheet && !state.threePane,", 1)[1]
        self.assertIn("onDismissRequest = { showUsageSheet = false },", sheet)
        self.assertIn("messages = state.conversationState.value.currentMessages,", sheet)
        self.assertIn("contextLength = state.currentChatModel?.effectiveContextWindow,", sheet)
        pane = (CHAT / "ChatPaneHost.kt").read_text().split("ChatSidePane.Usage ->", 1)[1]
        self.assertIn("messages = conversationState.value.currentMessages,", pane)
        self.assertIn("contextLength = chatModel?.effectiveContextWindow,", pane)

    def test_bar_and_ring_keep_the_same_input_usage_action(self):
        source = (UI / "components/ai/ContextUsageMeter.kt").read_text()
        self.assertEqual(2, source.count("onTestModel = onTestModel,"))
        self.assertEqual(2, len(re.findall(r"onShowUsage = onShowUsage,", source)))


if __name__ == "__main__":
    unittest.main()
