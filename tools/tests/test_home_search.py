from pathlib import Path
import re
import unittest


PAGES = Path(__file__).resolve().parents[2] / "app/src/main/java/me/rerere/rikkahub/ui/pages"


class HomeSearchTest(unittest.TestCase):
    def test_search_moves_to_fifth_wheel_slot(self):
        home = (PAGES / "home/HomePage.kt").read_text()
        self.assertNotIn("SearchBar(", home)
        wheel = home.split("wheel = listOf(", 1)[1].split("),\n    )", 1)[0]
        items = wheel.split("AppFabWheelItem(")[1:]
        self.assertEqual(len(items), 7)
        fifth = items[4].split("}", 1)[0]
        self.assertIn("R.string.floating_bar_item_search", fifth)
        self.assertIn("openFromFab(Screen.MessageSearch)", fifth)
        # 新建会话回到会话页中央 FAB，不再占轮盘末格；最后一格仍是「我的」。
        self.assertIn("R.string.home_page_tab_mine", items[6])
        self.assertNotIn("R.string.history_page_new_conversation", wheel)

    def test_home_side_colors_follow_each_tab_spectrum_and_wheel_keeps_spectrum(self):
        home = (PAGES / "home/HomePage.kt").read_text()
        enum = home.split("internal enum class HomeTab", 1)[1].split("\n}\n", 1)[0]
        self.assertIn("Conversations(R.string.home_page_tab_conversations, HugeIcons.BubbleChat, 1)", enum)
        self.assertIn("Stats(R.string.stats_page_title, HugeIcons.ChartColumn, 0)", enum)
        self.assertIn("Profile(R.string.home_page_tab_mine, HugeIcons.UserCircle, 6)", enum)
        fab = home.split("ProvideAppFab(", 1)[1].split("HorizontalPager(", 1)[0]
        self.assertIn("color = SpectrumColors[target.spectrumIndex]", fab)
        wheel = fab.split("wheel = listOf(", 1)[1]
        pattern = r"SpectrumColors\[(\d+)\]"
        self.assertEqual(re.findall(pattern, wheel)[:7], list("0123456"))

    def test_search_results_keep_message_position(self):
        source = (PAGES / "search/SearchPage.kt").read_text()
        self.assertIn("MessageSearchActions(vm)", source)
        self.assertIn("MessageSearchResults(vm)", source)
        self.assertIn("chatId = Uuid.parse(result.conversationId)", source)
        self.assertIn("nodeId = Uuid.parse(result.nodeId)", source)
