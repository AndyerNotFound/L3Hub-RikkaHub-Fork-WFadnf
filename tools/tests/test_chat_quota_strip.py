"""Non-compiling guards for quota strip and dashboard appearance.

Source checks complement, but do not replace, Compose UI tests and Kotlin
compilation in the approved toolchain.
"""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[2]
AI = ROOT / "app/src/main/java/me/rerere/rikkahub/ui/components/ai"
QUOTA_BORDER = (
    r"\.border\(\s*width = 2\.dp,\s*"
    r"color = MaterialTheme\.colorScheme\.outlineVariant\.copy\(alpha = 0\.5f\),\s*"
    r"shape = shape,\s*\)"
)


class ChatQuotaStripTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.source = (AI / "ChatQuotaStrip.kt").read_text(encoding="utf-8")
        cls.strip = cls.source.split("\nfun ChatQuotaStrip(", 1)[1].split(
            "\n@Composable", 1
        )[0]
        cls.dashboard = cls.source.split("\nfun ChatQuotaStripDashboard(", 1)[1].split(
            "\n@Composable", 1
        )[0]

    def test_summary_border_is_two_dp_in_all_background_modes(self):
        self.assertRegex(self.strip, QUOTA_BORDER)
        self.assertNotIn("if (effect == BackgroundEffectType.BLUR)", self.strip)

    def test_expanded_dashboard_border_is_two_dp_in_all_background_modes(self):
        self.assertRegex(self.dashboard, QUOTA_BORDER)
        self.assertNotIn("if (effect == BackgroundEffectType.BLUR)", self.dashboard)

    def test_borders_follow_haze_and_keep_existing_shapes(self):
        for name, section in (("summary", self.strip), ("dashboard", self.dashboard)):
            with self.subTest(component=name):
                self.assertIn("if (LocalFullWidthComponents.current)", section)
                self.assertIn("RoundedCornerShape(0.dp)", section)
                self.assertIn("RoundedCornerShape(20.dp)", section)
                self.assertLess(section.index(".clip(shape)"), section.index(".chatInputHaze("))
                self.assertLess(section.index(".chatInputHaze("), section.index(".border("))
                self.assertIn("shape = shape,", section.split(".border(", 1)[1])
                self.assertIn("start = adaptiveHorizontalPaddingValue(12.dp),", section)
                self.assertIn("end = adaptiveHorizontalPaddingValue(12.dp),", section)

    def test_summary_keeps_spacing_and_clickable_content(self):
        modifier = self.strip.split("modifier = modifier", 1)[1].split(
            "verticalAlignment =", 1
        )[0]
        self.assertEqual(2, modifier.count(".padding("))
        self.assertIn("bottom = 6.dp,", modifier)
        self.assertIn(".appButtonShadow(shape, 2.dp)", modifier)
        self.assertIn(".padding(horizontal = 14.dp, vertical = 9.dp)", modifier)
        self.assertLess(modifier.index(".border("), modifier.index(".clickable(onClick = onToggle)"))
        self.assertIn("text = provider.name,", self.strip)
        self.assertIn("text = summary,", self.strip)
        self.assertIn(".widthIn(max = BalanceCellMaxWidth)", self.strip)

    def test_dashboard_keeps_animation_and_scroll_bounds(self):
        modifier = self.dashboard.split("modifier = modifier", 1)[1].split("enter =", 1)[0]
        self.assertEqual(1, modifier.count(".padding("))
        self.assertIn(".appButtonShadow(shape, 4.dp)", modifier)
        self.assertNotRegex(modifier, r"\.(?:height|heightIn|size|requiredSize)\(")
        self.assertIn("MotionExpandCollapse(", self.dashboard)
        self.assertIn("visible = expanded,", self.dashboard)
        self.assertIn("enter = expandVertically(", self.dashboard)
        self.assertIn("expandFrom = Alignment.Top,", self.dashboard)
        self.assertIn("exit = shrinkVertically(", self.dashboard)
        self.assertIn("shrinkTowards = Alignment.Top,", self.dashboard)
        self.assertIn("fadeIn(animationSpec = rememberEffectsSpec())", self.dashboard)
        self.assertIn("fadeOut(animationSpec = rememberEffectsSpec())", self.dashboard)
        self.assertIn("private val DashboardMaxHeight = 280.dp", self.source)
        content = self.source.split("\nprivate fun QuotaDashboard(", 1)[1]
        self.assertIn(".heightIn(max = DashboardMaxHeight)", content)
        self.assertIn(".verticalScroll(rememberScrollState())", content)
        self.assertIn(".padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 14.dp)", content)
        for argument in ("status = data.status,", "lockState = data.lockState,", "quotaResult = data.quota,"):
            self.assertIn(argument, self.dashboard)


if __name__ == "__main__":
    unittest.main()
