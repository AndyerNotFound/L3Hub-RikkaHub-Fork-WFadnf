from pathlib import Path
import re
import unittest


PAGES = Path(__file__).resolve().parents[2] / "app/src/main/java/me/rerere/rikkahub/ui/pages"


class HomeSearchTest(unittest.TestCase):
    def test_search_moves_to_fifth_wheel_slot(self):
        home = (PAGES / "home/HomePage.kt").read_text()
        self.assertNotIn("SearchBar(", home)
        items = home.split("AppFabWheelItem(")[1:]
        self.assertEqual(len(items), 7)
        fifth = items[4].split("}", 1)[0]
        self.assertIn("R.string.floating_bar_item_search", fifth)
        self.assertIn("navController.navigate(Screen.MessageSearch)", fifth)

    def test_home_sides_match_outer_wheel_colors(self):
        home = (PAGES / "home/HomePage.kt").read_text()
        sides, wheel = home.split("wheel = listOf(", 1)
        pattern = r"SpectrumColors\[(\d+)\]"
        self.assertEqual(re.findall(pattern, wheel), list("0123456"))
        self.assertEqual(re.findall(pattern, sides), list("0156"))

    def test_search_results_keep_message_position(self):
        source = (PAGES / "search/SearchPage.kt").read_text()
        self.assertIn("MessageSearchActions(vm)", source)
        self.assertIn("MessageSearchResults(vm)", source)
        self.assertIn("chatId = Uuid.parse(result.conversationId)", source)
        self.assertIn("nodeId = Uuid.parse(result.nodeId)", source)
