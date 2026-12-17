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
        self.assertNotIn("FabStripSpace", route)
        self.assertNotIn("consumeWindowInsets(WindowInsets.navigationBars)", route)
        self.assertLess(route.index("NavDisplay("), route.index("AppFabHost(appFab"))

    def test_fab_strip_is_only_drawn_while_a_page_claims_it(self):
        fab = APP_FAB.read_text(encoding="utf-8")
        host = APP_FAB.with_name("AppFabHost.kt").read_text()
        self.assertNotIn("state.active ?: return", host)
        self.assertEqual(host.count(".testTag(APP_FAB_TAG)"), 1)
        self.assertNotIn("reservesStrip", fab)
        self.assertNotIn("FabStripSpace", fab)
        self.assertIn("StripWithSides(", host)
        self.assertIn("wheelCenters = wheelTargets", host)
        self.assertIn("FabWheelTargets(", host)
        self.assertNotIn("FloatingActionButton(", fab + host)
        self.assertIn("navigationBars.getBottom(density)", host)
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
        host = APP_FAB.with_name("AppFabHost.kt").read_text()
        self.assertIn("label = \"appFabIconRoll\"", fab)
        self.assertIn("slideInVertically { it }", fab)
        self.assertIn("slideOutVertically { -it }", fab)
        self.assertIn("SideButton(spec.sides[0], lit = lit(0), enabled = sideEnabled, modifier = travelTo(0))", fab)
        self.assertIn("SideButton(spec.sides[3], lit = lit(3), enabled = sideEnabled, modifier = travelTo(3))", fab)
        self.assertIn("app_fab_highlight", fab)
        # 固定坐标：不再按 owner 插值滑动，也不再跟页面锚点走
        self.assertNotIn("rememberFabPosition", fab + host)
        self.assertIn("FabDockOffset", fab)
        self.assertIn("val restCenter = Offset(centerX, stripCenter)", host)
        self.assertIn("holding = holding", host)
        # 侧键和轮盘格子是同一颗悬浮按钮：同一个组件、同一条光谱描边、同一档阴影
        self.assertIn("fun FabSpectrumButton(", fab)
        self.assertIn("fabSidesToWheel", fab)
        self.assertIn("wheelCenters.getOrNull(slot)", fab)
        self.assertIn("translationX = dx * travel", fab)
        self.assertIn("translationY = dy * travel", fab)
        wheel = APP_FAB.with_name("FabWheel.kt").read_text(encoding="utf-8")
        self.assertIn("FabSpectrumButton(", wheel)
        self.assertEqual(fab.count("FabSpectrumButton("), 2, "side button + definition only")
        self.assertIn("shadowElevation = if (emphasis > 0.5f) 6.dp else 2.dp", fab)
        self.assertNotIn("shadowElevation = if (active) 6.dp else 2.dp", wheel)
        # 侧键占的轮盘格子不再重复画，由侧键自己滑上去
        self.assertIn("carriedBySides", host)
        self.assertIn("skip = carriedBySides", host)
        self.assertIn("internal fun FabWheelTargets(", wheel)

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
