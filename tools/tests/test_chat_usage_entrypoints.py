"""Non-compiling guards for the shared conversation usage entrypoint."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[2]
UI = ROOT / "app/src/main/java/me/rerere/rikkahub/ui"
CHAT = UI / "pages/chat"
MESSAGE = UI / "components/message"
CALLBACK = "onShowConversationUsage"


class ChatUsageEntrypointsTest(unittest.TestCase):
    def test_page_passes_one_usage_action_to_meter_and_message_list(self):
        source = (CHAT / "ChatPage.kt").read_text()
        self.assertIn(
            f"val {CALLBACK} = {{ openPane(ChatSidePane.Usage) }}",
            source,
        )
        self.assertEqual(1, source.count("openPane(ChatSidePane.Usage)"))
        meter = source.split("ContextUsageMeter(", 1)[1]
        message_list = source.split("ChatList(", 1)[1]
        self.assertIn(f"onShowUsage = {CALLBACK},", meter)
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

    def test_long_press_transforms_message_and_meter_to_stats(self):
        host = (UI / 'activity/SettingsCardActivity.kt').read_text()
        self.assertIn('STATS -> Screen.Stats', host)
        self.assertIn('rememberContainerLauncher(STATS)', host)
        self.assertIn('name == STATS', host)
        self.assertIn('LocalStatsLauncher provides launchStats', (CHAT / 'ChatPage.kt').read_text())
        for path in (MESSAGE / 'ChatMessageNerdLine.kt', UI / 'components/ai/ContextUsageMeter.kt'):
            source = path.read_text()
            self.assertIn('LocalStatsLauncher.current', source)
            self.assertIn('.then(source.modifier)', source)
            self.assertIn('onLongClickLabel = stringResource(R.string.stats_page_title)', source)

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

    def test_one_tap_action_and_no_model_test_on_hold(self):
        source = (UI / 'components/ai/ContextUsageMeter.kt').read_text()
        self.assertEqual(1, source.count('onClick = onShowUsage,'))
        self.assertNotIn('onTestModel', source)


if __name__ == "__main__":
    unittest.main()
