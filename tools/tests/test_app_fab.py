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
        self.assertIn("AppFabHost(appFab, hidden = fabHider.hidden)", route)
        self.assertIn("Column(modifier = Modifier.fillMaxSize())", route)
        self.assertIn(".weight(1f)", route)
        self.assertIn("consumeWindowInsets(WindowInsets.navigationBars)", route)
        self.assertLess(route.index("NavDisplay("), route.index("AppFabHost(appFab"))

    def test_fab_strip_is_only_drawn_while_a_page_claims_it(self):
        fab = APP_FAB.read_text(encoding="utf-8")
        host = APP_FAB.with_name("AppFabHost.kt").read_text()
        self.assertNotIn("?: return", host)
        self.assertEqual(host.count(".testTag(APP_FAB_TAG)"), 1)
        self.assertIn("if (state.reservesStrip)", fab)
        self.assertIn("StripWithSides(spec, enabled = interactive)", host)
        self.assertNotIn("FloatingActionButton(", fab + host)
        self.assertIn("navigationBarsPadding()", fab)
        self.assertIn("claims[screen]?.owner === owner", fab)

    def test_scrolling_hides_the_fab_until_it_settles(self):
        fab = APP_FAB.read_text(encoding="utf-8")
        route = ROUTE.read_text(encoding="utf-8")
        self.assertIn("FAB_IDLE_REVEAL_MILLIS", fab)
        self.assertIn("rememberAppFabHider()", route)
        self.assertIn(".then(fabScroll)", route)
        fab_source = (Path(__file__).resolve().parents[2] / "app/src/main/java/me/rerere/rikkahub/ui/components/fab/AppFab.kt").read_text()
        self.assertIn("Modifier.nestedScroll(connection)", fab_source)
        self.assertIn("AppFabHost(appFab, hidden = fabHider.hidden)", route)
        self.assertIn("if (consumed.y != 0f) hider.onScroll()", fab)

    def test_fab_keeps_its_place_and_rolls_its_icon_across_pages(self):
        fab = APP_FAB.read_text(encoding="utf-8")
        self.assertIn("label = \"appFabIconRoll\"", fab)
        self.assertIn("slideInVertically { it }", fab)
        self.assertIn("slideOutVertically { -it }", fab)
        self.assertIn("SideButton(spec.sides[0], lit = nearest == 0, enabled = enabled)", fab)
        self.assertIn("SideButton(spec.sides[3], lit = nearest == 3, enabled = enabled)", fab)
        self.assertIn("app_fab_highlight", fab)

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
