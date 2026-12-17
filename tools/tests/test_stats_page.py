"""Source guards for the stats refresh animations, date range picker and profile heatmap."""
from pathlib import Path
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
APP = ROOT / "app/src/main/java/me/rerere/rikkahub/ui"
STATS = APP / "pages/stats"
RES = ROOT / "app/src/main/res"


class StatsPageTest(unittest.TestCase):
    def test_ranges_are_one_seven_thirty_and_all(self):
        vm = (STATS / "StatsVM.kt").read_text()
        block = vm.split("enum class UsageRange", 1)[1].split("}", 1)[0]
        self.assertIn("DAY(1)", block)
        self.assertIn("WEEK(7)", block)
        self.assertIn("MONTH(30)", block)
        self.assertIn("ALL(null)", block)
        self.assertNotIn("QUARTER", block)
        page = (STATS / "StatsPage.kt").read_text()
        self.assertIn("UsageRange.DAY -> R.string.stats_page_range_1d", page)
        self.assertIn("HugeIcons.Calendar03", page)
        self.assertIn("StatsDateRangeDialog(", page)
        self.assertIn("selectableDates = object : SelectableDates", (STATS / "StatsDateRangeDialog.kt").read_text())

    def test_custom_range_bounds_are_applied_to_queries(self):
        vm = (STATS / "StatsVM.kt").read_text()
        self.assertIn("resolveUsageWindow(range, customRange, today)", vm)
        self.assertIn("val before = window.beforeMillis(zone)", vm)
        self.assertIn("getTotals(since, before)", vm)
        self.assertIn("getTotalsByModel(since, before)", vm)
        self.assertIn("getTotalsBySourceModel(since, before)", vm)
        dao = (ROOT / "app/src/main/java/me/rerere/rikkahub/data/db/dao/UsageRecordDAO.kt").read_text()
        self.assertGreaterEqual(dao.count("created_at < :before"), 5)

    def test_cards_stay_in_place_with_counter_and_progress_refresh(self):
        page = (STATS / "StatsPage.kt").read_text()
        self.assertNotIn("MotionScrollSwap", page)
        self.assertIn("AnimatedCounterText(", page)
        self.assertIn("AnimatedRefreshText(", page)
        self.assertIn("LinearProgressIndicator(", page)
        self.assertIn("chartProgress.animateTo(1f", page)
        self.assertIn("pieProgress.animateTo(1f", page)
        self.assertIn("animateFloatAsState(", page)
        self.assertIn("setCustomRange", page)
        heatmap = (STATS / "StatsHeatmapCard.kt").read_text()
        self.assertIn("animateColorAsState", heatmap)

    def test_usage_board_sheet_is_scrollable(self):
        chat = (APP / "pages/chat/ChatPage.kt").read_text()
        sheet = chat.split("visible = showUsageSheet && !state.threePane", 1)[1].split("ConversationUsageDetails(", 1)[0]
        self.assertIn(".verticalScroll(rememberScrollState())", sheet)

    def test_profile_adds_stats_heatmap_below_settings(self):
        profile = (APP / "pages/home/ProfilePage.kt").read_text()
        settings = profile.split('item(key = "settings")', 1)[1]
        self.assertIn('item(key = "heatmap")', settings)
        self.assertIn("StatsHeatmapCard(", settings)
        self.assertIn("val statsVm: StatsVM = koinViewModel()", profile)

    def test_range_strings_exist(self):
        for locale in ("values", "values-zh", "values-zh-rTW"):
            entries = {
                entry.get("name")
                for entry in ET.parse(RES / locale / "strings.xml").getroot()
            }
            for key in ("stats_page_range_1d", "stats_page_range_custom"):
                self.assertIn(key, entries)


if __name__ == "__main__":
    unittest.main()
