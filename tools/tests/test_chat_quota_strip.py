"""Guards for generation-scoped quota display and polling."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[2]
UI = ROOT / "app/src/main/java/me/rerere/rikkahub/ui"
AI = UI / "components/ai"
QUOTA_BORDER = (
    r"\.border\(\s*width = 1\.dp,\s*"
    r"color = MaterialTheme\.colorScheme\.outlineVariant\.copy\(alpha = 0\.64f\),\s*"
    r"shape = shape,\s*\)"
)


class ChatQuotaStripTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.source = (AI / "ChatQuotaStrip.kt").read_text(encoding="utf-8")
        cls.card, content = cls.source.split("private fun QuotaSummary(", 1)
        cls.summary, cls.dashboard = content.split("private fun QuotaDashboard(", 1)

    def test_whole_card_overlays_chat_without_changing_scaffold_padding(self):
        page = (UI / "pages/chat/ChatPage.kt").read_text(encoding="utf-8")
        bars, content = page.split("topBar = {", 1)[1].split(") { innerPadding ->", 1)
        self.assertNotIn("Quota", bars)
        self.assertIn("state.setting.displaySetting.showQuotaBar", page)
        self.assertIn("takeIf { it.hasChatQuota }", page)
        self.assertEqual(1, page.count("ChatQuotaStrip("))
        self.assertIn("key(quotaProvider?.id)", content)
        self.assertIn("Modifier.align(Alignment.TopCenter).padding(innerPadding)", content)
        self.assertIn("val quotaModal = dashboard.targetState == ChatQuotaView.Expanded", page)
        self.assertIn("val hasDashboard = quotaProvider != null || fabUsage != null", page)
        self.assertIn("if (quotaModal)", content)
        self.assertIn("running = generating,", content)
        self.assertIn("BackHandler { quotaExpanded = false }", content)
        self.assertIn("obscured = detailsOverlayVisible || showApprovals || view != ChatPageView.Messages", page)
        self.assertNotIn("ChatQuotaStripDashboard", page)

    def test_quota_and_dismiss_layer_follow_only_messages(self):
        page = (UI / "pages/chat/ChatPage.kt").read_text(encoding="utf-8")
        self.assertRegex(page, r"val messagesVisible by remember\(previewProgress\) \{\s*derivedStateOf \{ kotlin.math.abs\(previewProgress.value\) < 1f \}")
        self.assertRegex(page, r"if \(view != ChatPageView.Messages\) \{\s*quotaExpanded = false")
        layer = page.split("if (showChrome && messagesVisible && (hasDashboard || showNotices)) {", 1)[1].split("if (showChrome) ApprovalOverlay(", 1)[0]
        self.assertIn("Box(Modifier.fillMaxSize().messagePageMotion(previewProgress, direction))", layer)
        self.assertIn("if (quotaModal)", layer)
        self.assertIn("detectTapGestures { quotaExpanded = false }", layer)
        self.assertIn("ChatQuotaStrip(", layer)

    def test_summary_and_dashboard_share_one_surface_in_all_background_modes(self):
        for modifier in (".chatInputHaze(", ".border("):
            self.assertEqual(1, self.source.count(modifier))
        self.assertRegex(self.card, QUOTA_BORDER)
        self.assertNotIn("if (effect == BackgroundEffectType.BLUR)", self.card)
        self.assertIn("if (LocalFullWidthComponents.current)", self.card)
        self.assertIn("RoundedCornerShape(0.dp)", self.card)
        self.assertIn("RoundedCornerShape(20.dp)", self.card)
        self.assertLess(self.card.index(".clip(shape)"), self.card.index(".chatInputHaze("))
        self.assertLess(self.card.index(".chatInputHaze("), self.card.index(".border("))
        self.assertLess(self.card.index(".border("), self.card.index("QuotaSummary("))
        # 有 provider 时折叠条是 QuotaSummary；没有时用「会话统计」标题行，展开后共用同一滚动区。
        self.assertIn("QuotaSummary(provider, data, expanded, rotation, onToggle)", self.card)
        self.assertIn("Text(stringResource(R.string.usage_conversation)", self.card)
        self.assertEqual(2, self.card.count("dashboard.AnimatedVisibility("))
        self.assertLess(self.card.index("visible = { it == ChatQuotaView.Expanded }"), self.card.index("QuotaDashboard("))

    def test_card_slides_from_and_back_to_the_top_with_theme_motion(self):
        self.assertIn("rememberSlideSpec<IntOffset>()", self.card)
        self.assertIn("modifier = modifier.clipToBounds()", self.card)
        self.assertIn("enter = slideInVertically(slideSpec) { -it } + fadeIn(effectsSpec)", self.card)
        self.assertIn("exit = slideOutVertically(slideSpec) { -it } + fadeOut(effectsSpec)", self.card)
        self.assertIn("visible = { it != ChatQuotaView.Hidden }", self.card)
        self.assertIn("expanded && (hasProvider || hasUsage) -> ChatQuotaView.Expanded", self.card)
        self.assertIn("hasProvider && running -> ChatQuotaView.Summary", self.card)
        self.assertIn("obscured -> ChatQuotaView.Hidden", self.card)

    def test_usage_content_shares_the_dashboard_with_the_provider_card(self):
        page = (UI / "pages/chat/ChatPage.kt").read_text(encoding="utf-8")
        self.assertIn("usageContent = if (fabUsage != null) {", page)
        self.assertIn("ContextUsageMeter(fabUsage)", page)
        self.assertIn("GenerationSpeedRow(it, running = generating)", page)
        self.assertIn("usageContent: (@Composable () -> Unit)? = null", self.source)
        # 会话用量在上、限额详情在下，中间一条分隔线；没有 provider 时不加分隔。
        self.assertIn("if (provider != null) SectionLabel(stringResource(R.string.usage_conversation))", self.card)
        self.assertIn("usageContent()", self.card)
        self.assertIn("if (provider != null) HorizontalDivider()", self.card)

    def test_summary_keeps_spacing_and_clickable_content(self):
        self.assertIn("start = adaptiveHorizontalPaddingValue(12.dp),", self.card)
        self.assertIn("end = adaptiveHorizontalPaddingValue(12.dp),", self.card)
        self.assertIn("bottom = 6.dp,", self.card)
        self.assertNotIn(".appButtonShadow(", self.card)
        self.assertIn(".clickable(onClick = onToggle)", self.summary)
        self.assertIn(".padding(horizontal = 14.dp, vertical = 9.dp)", self.summary)
        self.assertIn("text = provider.name,", self.summary)
        self.assertIn("text = summary,", self.summary)
        self.assertIn(".widthIn(max = BalanceCellMaxWidth)", self.summary)

    def test_only_dashboard_content_scrolls(self):
        # 滚动收进卡片的统一区域：会话用量与限额详情共用一个滚动区，内部不再嵌套。
        self.assertNotIn(".verticalScroll(", self.summary)
        self.assertNotIn(".verticalScroll(", self.dashboard)
        self.assertIn("private val DashboardMaxHeight = 280.dp", self.source)
        self.assertIn(".heightIn(max = if (usageContent == null) DashboardMaxHeight else 480.dp)", self.card)
        self.assertIn(".verticalScroll(rememberScrollState())", self.card)
        self.assertIn(".padding(horizontal = 16.dp, vertical = 12.dp)", self.card)
        for argument in ("status = data.status", "lockState = data.lockState", "quotaResult = data.quota"):
            self.assertIn(argument, self.card)

    def test_polling_follows_visible_content_without_triggering_preview(self):
        state = (AI / "ChatQuotaState.kt").read_text(encoding="utf-8")
        self.assertLess(self.card.index("rememberChatQuotaStripData("), self.card.index("dashboard.AnimatedVisibility("))
        # 生成中或看板展开时都要轮询：展开的看板停着不动就不是看板了。
        self.assertIn("rememberChatQuotaStripData(provider, enabled = dashboard.targetState != ChatQuotaView.Hidden)", self.card)
        self.assertIn("VisibleLaunchedEffect(provider.id, guard, enabled = enabled)", state)
        self.assertIn("enabled = enabled,", state.split("rememberProviderQuota(", 1)[1])
        self.assertEqual(1, state.count("rememberProviderQuota("))
        self.assertIn("guard.quotaRefreshSeconds * 1_000L", state)
        self.assertNotIn("quotaRefreshId", state)
        self.assertIn("if (guard.hasRateLimit || hasLocks)", state)
        self.assertIn("STATUS_REFRESH_MILLIS = 5_000L", state)
        self.assertNotIn("QUOTA_PREVIEW_MILLIS", state)


if __name__ == "__main__":
    unittest.main()
