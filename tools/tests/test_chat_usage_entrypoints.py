"""Non-compiling guards for the top-bar usage dashboard entrypoints.

顶栏看板展示当次用量和渠道限额；点消息下方的指标行打开会话用量详情。
这些源码检查不替代编译、lint 和真机布局验证。
"""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[2]
UI = ROOT / "app/src/main/java/me/rerere/rikkahub/ui"
CHAT = UI / "pages/chat"
AI = UI / "components/ai"
MESSAGE = UI / "components/message"


class ChatUsageEntrypointsTest(unittest.TestCase):
    def test_page_wires_one_usage_button_and_one_dashboard(self):
        source = (CHAT / "ChatPage.kt").read_text()
        self.assertEqual(1, source.count("ChatUsageButton("))
        self.assertEqual(1, source.count("ChatQuotaStrip("))
        self.assertIn("usageAction = {", source)
        self.assertIn("usageContent = if (fabUsage != null) {", source)
        self.assertIn("ContextUsageMeter(fabUsage)", source)
        # 消息列表拥有详情抽屉，输入栏下方不再挂常驻浮层。
        self.assertNotIn("ChatUsageOverlay(", source)
        self.assertNotIn("showUsageSheet", source)
        self.assertNotIn("usageInset", source)
        self.assertIn("val reading = view == ChatPageView.Reading", source)

    def test_top_bar_offers_the_usage_action_slot(self):
        source = (CHAT / "ChatTopBar.kt").read_text()
        self.assertIn("usageAction: @Composable () -> Unit = {},", source)
        self.assertIn("actions = { usageAction() },", source)

    def test_usage_button_routes_tap_and_hold_separately(self):
        source = (AI / "ChatUsageOverlay.kt").read_text()
        self.assertIn("fun ChatUsageButton(", source)
        self.assertIn("onClick = onToggle,", source)
        self.assertIn("onLongClick = onShowStats,", source)
        self.assertIn("onLongClickLabel = stringResource(R.string.stats_page_title)", source)
        for retired in ("rememberStatsLauncher", "opaqueSnapshot", "toImageBitmap", "ContainerSource", "onTestModel"):
            self.assertNotIn(retired, source)
        page = (CHAT / "ChatPage.kt").read_text()
        self.assertIn("onShowStats = { state.navController.navigate(Screen.Stats) }", page)

    def test_per_message_metrics_line_is_gated_by_the_detailed_setting(self):
        message = (MESSAGE / "ChatMessage.kt").read_text()
        self.assertIn("ChatMessageNerdLine(", message)
        self.assertIn(
            "appSettings.displaySetting.effectiveTokenStatsDisplay == TokenStatsDisplay.DETAILED",
            message,
        )
        self.assertIn("onClick = onShowUsage,", message)
        # 指标行不自己持有弹窗或导航。
        self.assertNotIn("SaltModalSheet", message)

    def test_chat_metrics_line_does_not_open_a_second_local_sheet(self):
        source = (MESSAGE / "ChatMessageNerdLine.kt").read_text()
        self.assertNotIn("SaltModalSheet", source)
        self.assertIn("onClick: (() -> Unit)? = null", source)
        self.assertIn("onClickLabel = stringResource(R.string.usage_conversation)", source)
        self.assertNotIn("LocalStatsLauncher", source)

    def test_one_scrollable_sheet_follows_the_displayed_conversation(self):
        listing = (CHAT / "ChatList.kt").read_text()
        host, items = listing.split("private fun ChatListNormal(", 1)
        self.assertEqual(1, listing.count("ConversationUsageDetails("))
        self.assertIn("var showUsageSheet by remember(conversationId)", host)
        self.assertIn("onShowUsage = { showUsageSheet = true }", host)
        self.assertIn("onShowUsage = onShowUsage.takeUnless { selectionState.selecting }", items)
        sheet = host.split("SaltModalSheet(", 1)[1]
        for part in ("visible = showUsageSheet", "onDismissRequest = { showUsageSheet = false }",
                     "val conversation = displayedState.value", "ConversationUsageDetails(",
                     "settings.getChatModelOf(conversation)?.inputTokenLimit", ".verticalScroll("):
            self.assertIn(part, sheet)

    def test_action_stays_mounted_and_animates_the_width_available_to_the_title(self):
        page = (CHAT / "ChatPage.kt").read_text()
        self.assertRegex(page, r"usageAction = \{\s*ChatUsageButton\(")
        self.assertIn("visible = hasDashboard && view == ChatPageView.Messages", page)
        self.assertEqual(2, page.count("dashboard = dashboard,"))
        button = (AI / "ChatUsageOverlay.kt").read_text()
        self.assertIn("dashboard.animateColor(", button)
        self.assertIn("contentAlignment = Alignment.CenterEnd", button)
        self.assertIn("SizeTransform(clip = true)", button)
        self.assertIn("rememberSizeSpec()", button)
        self.assertEqual(1, button.count(".combinedClickable("))
        self.assertIn("if (!visible) Modifier.clearAndSetSemantics {}", button)

    def test_no_floating_usage_layer_remains_under_the_composer(self):
        for relative in ("pages/chat/ChatList.kt", "pages/chat/ChatListFadingEdge.kt",
                         "components/ai/ChatInputContainer.kt", "components/dock/Dock.kt",
                         "components/dock/DockAnchor.kt"):
            with self.subTest(path=relative):
                source = (UI / relative).read_text()
                self.assertNotIn("usageInset", source)
                self.assertNotIn("usageHeightPx", source)
                self.assertNotIn("usageStripOffset", source)
        listing = (CHAT / "ChatList.kt").read_text()
        self.assertNotIn("ChatUsageButton", listing)
        self.assertNotIn("usageMeter", listing)

    def test_all_context_displays_use_input_max_not_the_compression_budget(self):
        for path in (CHAT / "ChatPage.kt",
                     CHAT / "ConversationDetailsPanel.kt", AI / "FilesPicker.kt"):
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


if __name__ == "__main__":
    unittest.main()