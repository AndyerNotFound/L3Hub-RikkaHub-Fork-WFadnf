"""Non-compiling guards for the shared conversation usage entrypoint."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[2]
UI = ROOT / "app/src/main/java/me/rerere/rikkahub/ui"
CHAT = UI / "pages/chat"
MESSAGE = UI / "components/message"
CALLBACK = "onShowConversationUsage"


class ChatUsageEntrypointsTest(unittest.TestCase):
    def test_page_passes_one_usage_action_to_meter(self):
        source = (CHAT / "ChatPage.kt").read_text()
        self.assertIn(
            f"val {CALLBACK} = {{ openPane(ChatSidePane.Usage) }}",
            source,
        )
        self.assertEqual(1, source.count("openPane(ChatSidePane.Usage)"))
        meter = source.split("FabUsage(", 1)[1]
        self.assertIn(f"onShowUsage = {CALLBACK},", meter)
        self.assertIn("stats = if (tokenStatsDisplay == TokenStatsDisplay.OFF) null else historyStats,", meter)
        message_list = source.split("ChatList(", 1)[1]
        self.assertNotIn(CALLBACK, message_list)
        self.assertIn("val reading = view == ChatPageView.Reading", source)

    def test_generation_region_stats_are_owned_by_the_meter(self):
        listing = (CHAT / "ChatList.kt").read_text()
        self.assertNotIn("usageMeter", listing)
        self.assertNotIn("SlotPlaceholder", listing)
        message = (MESSAGE / "ChatMessage.kt").read_text()
        self.assertNotIn("ChatMessageNerdLine", message)
        self.assertNotIn(CALLBACK, message)

    def test_chat_metrics_line_does_not_open_a_second_local_sheet(self):
        source = (MESSAGE / "ChatMessageNerdLine.kt").read_text()
        self.assertNotIn("SaltModalSheet", source)
        self.assertNotIn(CALLBACK, source)
        self.assertNotIn("LocalStatsLauncher", source)

    def test_long_press_transforms_the_meter_to_stats(self):
        host = (UI / 'activity/SettingsCardActivity.kt').read_text()
        self.assertIn('STATS -> Screen.Stats', host)
        self.assertIn('rememberContainerLauncher(STATS,', host)
        self.assertIn('name == STATS', host)
        self.assertIn('LocalStatsLauncher provides launchStats', (CHAT / 'ChatPage.kt').read_text())
        source = (UI / 'components/ai/ContextUsageMeter.kt').read_text()
        self.assertIn('LocalStatsLauncher.current', source)
        self.assertIn('.then(source.modifier)', source)
        self.assertIn('layer.toImageBitmap()', source)
        # 读数区直接用文字，不套底框；上下文、输入、缓存、输出、合计都列出来
        self.assertNotIn('slots.scrim.copy(alpha = 0.16f)', source)
        self.assertNotIn('Σ', source)
        self.assertIn('chat_message_usage_cached', source)
        self.assertIn('chat_message_usage_total', source)
        self.assertIn('opaqueSnapshot(bounds, image, opaqueColor)', source)
        self.assertIn('ContainerSnapshot(bounds, output)', source)
        self.assertIn('onLongClickLabel = stringResource(R.string.stats_page_title)', source)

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
        self.assertIn("conversation = state.conversationState.value,", sheet)
        self.assertIn("inputLimit = state.currentChatModel?.inputTokenLimit,", sheet)
        pane = (CHAT / "ChatPaneHost.kt").read_text().split("ChatSidePane.Usage ->", 1)[1]
        self.assertIn("conversation = conversationState.value,", pane)
        self.assertIn("inputLimit = chatModel?.inputTokenLimit,", pane)

    def test_all_context_displays_use_input_max_not_the_compression_budget(self):
        for path in (CHAT / "ChatPage.kt", CHAT / "ChatPaneHost.kt",
                     CHAT / "ConversationDetailsPanel.kt", UI / "components/ai/FilesPicker.kt"):
            with self.subTest(path=path):
                source = path.read_text()
                self.assertIn("?.inputTokenLimit", source)
                self.assertNotIn("effectiveContextWindow", source)
        metrics = (MESSAGE / "ChatMessageNerdLine.kt").read_text()
        self.assertIn("conversation.currentTokenBreakdown()", metrics)
        chart = metrics.split("private fun ContextUsageBar(", 1)[1].split("private fun UsagePie(", 1)[0]
        self.assertIn("contextUsagePercent(contextTokens, limit)", chart)
        self.assertIn("val contextTokens = breakdown.promptTotal", chart)
        self.assertNotIn("completion", chart)
        self.assertNotIn("stats.lastUsage", metrics)
        self.assertNotIn("last.promptTokens + last.completionTokens", metrics)

    def test_one_tap_action_and_no_model_test_on_hold(self):
        source = (UI / 'components/ai/ContextUsageMeter.kt').read_text()
        self.assertEqual(1, source.count('onClick = onShowUsage,'))
        self.assertNotIn('onTestModel', source)


if __name__ == "__main__":
    unittest.main()
