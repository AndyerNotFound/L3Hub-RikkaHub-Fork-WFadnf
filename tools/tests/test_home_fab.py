from pathlib import Path
import unittest


HOME = Path(__file__).resolve().parents[2] / "app/src/main/java/me/rerere/rikkahub/ui/pages/home/HomePage.kt"


class HomeFabTest(unittest.TestCase):
    def test_new_chat_lives_on_the_global_fab_with_two_side_shortcuts(self):
        page = HOME.read_text(encoding="utf-8")
        scaffold = page.split("Scaffold(", 1)[1].split(") { innerPadding ->", 1)[0]
        self.assertNotIn("floatingActionButton", scaffold)
        self.assertEqual(page.count("ProvideAppFab("), 1)
        fab = page.split("ProvideAppFab(", 1)[1].split("Scaffold(", 1)[0]
        self.assertIn("icon = fabIcon", fab)
        self.assertIn("HugeIcons.MessageAdd01", page)
        self.assertIn("HomeTab.Stats -> HugeIcons.ArrowRight01", page)
        self.assertIn("HomeTab.Profile -> HugeIcons.ArrowLeft01", page)
        self.assertIn("if (tab == HomeTab.Conversations) newConversation()", fab)
        self.assertIn("else showTab(HomeTab.Conversations)", fab)
        self.assertNotIn("NewChatAssistantSheet", page)
        self.assertIn("highlight = highlight", fab)

        sides = fab.split("sides = listOf(", 1)[1].split("wheel = listOf(", 1)[0]
        self.assertEqual(sides.count("AppFabSide("), 2)
        order = ["R.string.stats_page_title", "R.string.home_page_tab_mine"]
        positions = [sides.index(token) for token in order]
        self.assertEqual(positions, sorted(positions))
        self.assertNotIn("home_page_tab_assistants", sides)

        wheel = fab.split("wheel = listOf(", 1)[1]
        self.assertEqual(wheel.count("AppFabWheelItem("), 7)
        self.assertIn("R.string.setting_page_providers", wheel)
        self.assertIn("openFromFab(Screen.SettingProvider)", wheel)
        self.assertIn("SpectrumColors[0]", wheel)
        self.assertIn("SpectrumColors[6]", wheel)

    def test_home_is_three_swipeable_pages_with_assistants_inside_conversations(self):
        page = HOME.read_text(encoding="utf-8")
        tabs = page.split("private enum class HomeTab", 1)[1].split("}", 1)[0]
        self.assertEqual(tabs.count("R.string."), 3)
        self.assertIn("Stats(R.string.stats_page_title", tabs)
        self.assertIn("Conversations(R.string.home_page_tab_conversations", tabs)
        self.assertIn("Profile(R.string.home_page_tab_mine", tabs)
        self.assertNotIn("Assistants(", tabs)
        self.assertIn("initialPage = HomeTab.Conversations.ordinal", page)
        # 统计和我的保持整页视图；助手头像栏嵌在会话页，而非独立 Pager 页面。
        self.assertIn("HomeTab.Stats -> StatsPage(embedded = true)", page)
        conversations = page.split("HomeTab.Conversations -> Scaffold(", 1)[1].split("HomeTab.Profile ->", 1)[0]
        self.assertIn("HomeConversationHeader(", conversations)
        self.assertIn("HomeConversationColumn(", conversations)
        self.assertIn("HomeTab.Profile -> ProfilePage(embedded = true)", page)
        self.assertNotIn("Box(Modifier.fillMaxSize().padding(innerPadding))", page)
        self.assertIn("beyondViewportPageCount = 1", page)
        self.assertNotIn("HomeToolbar(", page)
