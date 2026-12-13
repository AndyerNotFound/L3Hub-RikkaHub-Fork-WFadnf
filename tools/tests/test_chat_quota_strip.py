"""Non-compiling layout and refresh guards. Timing is tested in ChatQuotaStripTest.kt."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[2]
UI = ROOT / "app/src/main/java/me/rerere/rikkahub/ui"
AI = UI / "components/ai"
QUOTA_BORDER = (
    r"\.border\(\s*width = 2\.dp,\s*"
    r"color = MaterialTheme\.colorScheme\.outlineVariant\.copy\(alpha = 0\.5f\),\s*"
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
        self.assertIn("key(quotaProvider.id)", content)
        self.assertIn("Modifier.align(Alignment.TopCenter).padding(innerPadding)", content)
        self.assertIn("if (detailsOverlayVisible || (quotaProvider != null && quotaExpanded))", content)
        self.assertIn("obscured = detailsOverlayVisible,", content)
        self.assertNotIn("ChatQuotaStripDashboard", page)

    def test_summary_and_dashboard_share_one_surface_in_all_background_modes(self):
        for modifier in (".appButtonShadow(", ".chatInputHaze(", ".border("):
            self.assertEqual(1, self.source.count(modifier))
        self.assertRegex(self.card, QUOTA_BORDER)
        self.assertNotIn("if (effect == BackgroundEffectType.BLUR)", self.card)
        self.assertIn("if (LocalFullWidthComponents.current)", self.card)
        self.assertIn("RoundedCornerShape(0.dp)", self.card)
        self.assertIn("RoundedCornerShape(20.dp)", self.card)
        self.assertLess(self.card.index(".clip(shape)"), self.card.index(".chatInputHaze("))
        self.assertLess(self.card.index(".chatInputHaze("), self.card.index(".border("))
        self.assertLess(self.card.index(".border("), self.card.index("QuotaSummary("))
        self.assertRegex(
            self.card,
            r"QuotaSummary\([^\n]+\n\s*MotionExpandCollapse\(visible = expanded\) \{\s*QuotaDashboard\(",
        )

    def test_card_slides_from_and_back_to_the_top_with_theme_motion(self):
        self.assertIn("rememberSlideSpec<IntOffset>()", self.card)
        self.assertIn("modifier = modifier.clipToBounds()", self.card)
        self.assertIn("enter = slideInVertically(slideSpec) { -it } + fadeIn(effectsSpec)", self.card)
        self.assertIn("exit = slideOutVertically(slideSpec) { -it } + fadeOut(effectsSpec)", self.card)
        self.assertIn("visible = visible && !obscured", self.card)

    def test_summary_keeps_spacing_and_clickable_content(self):
        self.assertIn("start = adaptiveHorizontalPaddingValue(12.dp),", self.card)
        self.assertIn("end = adaptiveHorizontalPaddingValue(12.dp),", self.card)
        self.assertIn("bottom = 6.dp,", self.card)
        self.assertIn(".appButtonShadow(shape, 2.dp)", self.card)
        self.assertIn(".clickable(onClick = onToggle)", self.summary)
        self.assertIn(".padding(horizontal = 14.dp, vertical = 9.dp)", self.summary)
        self.assertIn("text = provider.name,", self.summary)
        self.assertIn("text = summary,", self.summary)
        self.assertIn(".widthIn(max = BalanceCellMaxWidth)", self.summary)

    def test_only_dashboard_content_scrolls(self):
        self.assertNotIn(".verticalScroll(", self.card + self.summary)
        self.assertIn("private val DashboardMaxHeight = 280.dp", self.source)
        self.assertIn(".heightIn(max = DashboardMaxHeight)", self.dashboard)
        self.assertIn(".verticalScroll(rememberScrollState())", self.dashboard)
        self.assertIn(".padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 14.dp)", self.dashboard)
        for argument in ("status = data.status", "lockState = data.lockState", "quotaResult = data.quota"):
            self.assertIn(argument, self.card)

    def test_refresh_notifications_are_independent_of_amount_and_visibility(self):
        state = (AI / "ChatQuotaState.kt").read_text(encoding="utf-8")
        query = (AI / "ProviderQuotaText.kt").read_text(encoding="utf-8")
        self.assertLess(self.card.index("rememberChatQuotaStripData("), self.card.index("MotionExpandCollapse("))
        self.assertEqual(1, state.count("rememberProviderQuota("))
        self.assertIn("guard.quotaRefreshSeconds * 1_000L", state)
        self.assertIn("onRefreshed = { quotaRefreshId++ }", state)
        self.assertRegex(query, r"value = result\s+notifyRefresh\(\)")
        self.assertIn("if (guard.hasRateLimit || hasLocks)", state)
        self.assertIn("STATUS_REFRESH_MILLIS = 5_000L", state)
        self.assertIn("QUOTA_PREVIEW_MILLIS = 3_000L", state)


if __name__ == "__main__":
    unittest.main()
