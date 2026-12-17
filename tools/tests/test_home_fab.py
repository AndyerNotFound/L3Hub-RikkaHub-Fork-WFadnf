from pathlib import Path
import unittest


HOME = Path(__file__).resolve().parents[2] / "app/src/main/java/me/rerere/rikkahub/ui/pages/home/HomePage.kt"


class HomeFabTest(unittest.TestCase):
    def test_new_chat_lives_on_the_global_fab_with_four_sides(self):
        page = HOME.read_text(encoding="utf-8")
        scaffold = page.split("Scaffold(", 1)[1].split(") { innerPadding ->", 1)[0]
        self.assertNotIn("floatingActionButton", scaffold)
        self.assertEqual(page.count("ProvideAppFab("), 1)
        fab = page.split("ProvideAppFab(", 1)[1].split("Scaffold(", 1)[0]
        self.assertIn("HugeIcons.MessageAdd01", fab)
        self.assertIn("onClick = { newConversation() }", fab)
        self.assertIn("showAssistantPicker = true", page)
        self.assertIn("highlight = highlight", fab)

        sides = fab.split("sides = listOf(", 1)[1].split("wheel = listOf(", 1)[0]
        self.assertEqual(sides.count("AppFabSide("), 4)
        order = [
            "R.string.stats_page_title",
            "R.string.home_page_tab_conversations",
            "R.string.home_page_tab_assistants",
            "R.string.home_page_tab_mine",
        ]
        positions = [sides.index(token) for token in order]
        self.assertEqual(positions, sorted(positions))

        wheel = fab.split("wheel = listOf(", 1)[1]
        self.assertEqual(wheel.count("AppFabWheelItem("), 7)
        self.assertIn("SpectrumColors[0]", wheel)
        self.assertIn("SpectrumColors[6]", wheel)

    def test_home_is_four_swipeable_pages(self):
        page = HOME.read_text(encoding="utf-8")
        self.assertIn("Stats(R.string.stats_page_title", page)
        self.assertIn("Conversations(R.string.home_page_tab_conversations", page)
        self.assertIn("Assistants(R.string.home_page_tab_assistants", page)
        self.assertIn("Profile(R.string.home_page_tab_mine", page)
        self.assertIn("initialPage = HomeTab.Conversations.ordinal", page)
        # 四个 tab 都是铺满整页的完整视图，不再给 Stats/Profile 单独套 padding 小窗
        self.assertIn("HomeTab.Stats -> StatsPage(embedded = true)", page)
        self.assertIn("HomeTab.Profile -> ProfilePage(embedded = true)", page)
        self.assertNotIn("Box(Modifier.fillMaxSize().padding(innerPadding))", page)
        self.assertIn("beyondViewportPageCount = 1", page)
        self.assertNotIn("HomeToolbar(", page)
