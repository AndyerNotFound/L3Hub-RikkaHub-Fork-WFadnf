from pathlib import Path
import unittest


PAGES = Path(__file__).resolve().parents[2] / "app/src/main/java/me/rerere/rikkahub/ui/pages"


class HomeSearchTest(unittest.TestCase):
    def test_shared_catalog_input(self):
        home = (PAGES / "home/HomePage.kt").read_text()
        bar = (PAGES / "home/HomeSearchBar.kt").read_text()
        self.assertNotIn("Screen.MessageSearch", home + bar)
        self.assertIn("HomeSearchBar(", home)
        self.assertIn("ExpandedFullScreenSearchBar(", bar)
        self.assertEqual(bar.count("inputField = inputField"), 2)
        self.assertIn("onClick = if (showExpanded) null else onProfile", bar)
        self.assertIn("onProfile = { navController.navigate(Screen.Profile) }", home)
        self.assertIn("query.clearText()", bar)

    def test_icons_follow_native_progress_without_resizing_the_field(self):
        bar = (PAGES / "home/HomeSearchBar.kt").read_text()
        self.assertNotIn("state.currentValue", bar)
        self.assertEqual(bar.count("Box(Modifier.size(48.dp)"), 2)
        self.assertEqual(bar.count("alpha = 1f - state.progress"), 2)
        self.assertEqual(bar.count("alpha = state.progress"), 2)
        self.assertIn("state.progress < 1f", bar)
        self.assertIn("state.progress > 0f", bar)

    def test_search_entry_points_keep_message_position(self):
        for path in ("home/HomeSearchBar.kt", "search/SearchPage.kt"):
            with self.subTest(path=path):
                source = (PAGES / path).read_text()
                self.assertIn("MessageSearchActions(vm)", source)
                self.assertIn("MessageSearchResults(vm)", source)
                self.assertIn("chatId = Uuid.parse(result.conversationId)", source)
                self.assertIn("nodeId = Uuid.parse(result.nodeId)", source)
