from pathlib import Path
import unittest


ROOT = Path(__file__).resolve().parents[2]
APP = ROOT / "app/src/main/java/me/rerere/rikkahub"
ROUTE = APP / "RouteActivity.kt"
APP_FAB = APP / "ui/components/fab/AppFab.kt"
PAGES = APP / "ui/pages"


class AppFabHostTest(unittest.TestCase):
    def test_route_hosts_the_fab_and_reserves_its_height(self):
        route = ROUTE.read_text(encoding="utf-8")
        self.assertIn("LocalAppFab provides appFab", route)
        self.assertIn("AppFabHost(appFab)", route)
        self.assertIn("Column(modifier = Modifier.fillMaxSize())", route)
        self.assertIn(".weight(1f)", route)
        self.assertIn("consumeWindowInsets(WindowInsets.navigationBars)", route)
        self.assertLess(route.index("NavDisplay("), route.index("AppFabHost(appFab)"))

    def test_fab_strip_is_only_drawn_while_a_page_claims_it(self):
        fab = APP_FAB.read_text(encoding="utf-8")
        self.assertIn("val spec = state.current ?: return", fab)
        self.assertIn("navigationBarsPadding()", fab)
        self.assertIn("if (current === spec) current = null", fab)

    def test_pages_hand_their_primary_action_to_the_global_fab(self):
        pages = [
            "home/HomePage.kt",
            "extensions/QuickMessagesPage.kt",
            "extensions/skills/SkillsPage.kt",
            "extensions/skills/SkillDetailPage.kt",
            "extensions/workspace/WorkspacePage.kt",
            "mediacreation/MediaCreationSessionsPage.kt",
            "setting/SettingWebPage.kt",
        ]
        for page in pages:
            source = (PAGES / page).read_text(encoding="utf-8")
            self.assertIn("ProvideAppFab(", source, page)
            self.assertNotIn("floatingActionButton = {", source, page)
