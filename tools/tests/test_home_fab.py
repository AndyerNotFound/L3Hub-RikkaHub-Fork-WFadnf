from pathlib import Path
import unittest


ROOT = Path(__file__).resolve().parents[2]
HOME_DIR = ROOT / "app/src/main/java/me/rerere/rikkahub/ui/pages/home"
HOME = HOME_DIR / "HomePage.kt"
HEADER = HOME_DIR / "HomeTabHeader.kt"


class HomeFabTest(unittest.TestCase):
    def test_center_fab_binds_real_primary_actions_and_wheel_keeps_seven_colors(self):
        page = HOME.read_text(encoding="utf-8")
        scaffold = page.split("Scaffold(", 1)[1].split(") { innerPadding ->", 1)[0]
        self.assertNotIn("floatingActionButton", scaffold)
        self.assertEqual(page.count("ProvideDock("), 1)
        fab = page.split("val statsExport =", 1)[1].split("HorizontalPager(", 1)[0]

        # 中央 FAB 只绑主操作：统计页导出，会话/我的页新建会话；不再绑 showTab(tab) 空操作。
        self.assertIn("val centerAction = homeCenterAction(tab)", fab)
        self.assertIn("val exportOnStats = centerAction == HomeCenterAction.StatsExport", fab)
        self.assertIn("HomeCenterAction.StatsExport -> ({ statsExport.requestExport() })", fab)
        self.assertIn("HomeCenterAction.NewChat -> ({ newConversation() })", fab)
        self.assertIn("icon = if (exportOnStats) HugeIcons.Download04 else HugeIcons.MessageAdd01", fab)
        self.assertIn("R.string.stats_page_export else R.string.history_page_new_conversation", fab)
        self.assertNotIn("{ showTab(tab) }", fab)
        self.assertIn("onClick = onFabClick", fab)
        self.assertIn("loading = exportOnStats && statsExport.exporting", fab)
        self.assertIn("rememberStatsExportController()", page)
        self.assertIn("StatsPage(embedded = true, exportController = statsExport)", page)
        self.assertNotIn("ArrowLeft01", page)
        self.assertNotIn("ArrowRight01", page)

        self.assertIn("topActions = topActions", fab)
        self.assertIn("HomeTab.Conversations -> listOf(search, newConversationAction, viewConversationsAction)", fab)
        self.assertIn("HomeTab.Stats -> listOf(statsImageAction, statsPdfAction)", fab)
        self.assertIn("HomeTab.Profile -> emptyList()", fab)
        self.assertIn("tabs = HomeTab.entries.map { target ->", fab)
        self.assertIn("icon = target.icon", fab)
        self.assertIn("label = stringResource(target.labelRes)", fab)
        self.assertIn("color = SpectrumColors[target.spectrumIndex]", fab)
        self.assertIn("onClick = { showTab(target) }", fab)
        self.assertIn("position = { pager.currentPage + pager.currentPageOffsetFraction }", fab)

        # 轮盘回到纯七格七色（0..6 不重复），新建会话不再作为第八格撞绿色塞进轮盘。
        wheel = fab.split("wheel = listOf(", 1)[1].split("),\n    )", 1)[0]
        self.assertEqual(wheel.count("DockAction("), 5)
        self.assertIn("search,\n            providers,", wheel)
        self.assertNotIn("R.string.history_page_new_conversation", wheel)
        self.assertNotIn("HugeIcons.MessageAdd01", wheel)
        for token in (
            "R.string.stats_page_title",
            "R.string.home_page_tab_conversations",
            "R.string.home_page_tab_mine",
            "R.string.setting_page_providers",
            "openFromFab(Screen.SettingProvider)",
            "openFromFab(Screen.Translator)",
            "openFromFab(Screen.MediaCreationSessions)",
            "openFromFab(Screen.MessageSearch)",
        ):
            self.assertIn(token, fab)

        # 纯逻辑映射同样保证三页中央 FAB 都有动作。
        self.assertIn("internal enum class HomeCenterAction { NewChat, StatsExport }", page)
        self.assertIn("HomeTab.Stats -> HomeCenterAction.StatsExport", page)
        self.assertIn("HomeTab.Conversations, HomeTab.Profile -> HomeCenterAction.NewChat", page)

    def test_dock_has_three_actions_and_persistent_pager_tabs(self):
        components = HOME_DIR.parents[1] / "components/dock"
        dock = (components / "HomeDock.kt").read_text()
        host = (components / "DockHost.kt").read_text()
        top = dock.split("visible = !collapsed && actions.isNotEmpty(),", 1)[1].split("HomeTabs(dock, active)", 1)[0]
        self.assertIn("DockActionRow(", top)
        row = dock.split("private fun DockActionRow(", 1)[1].split("private fun DockAction(", 1)[0]
        self.assertIn("actions.getOrNull(index)", row)
        self.assertIn("Modifier.weight(fraction)", row)
        self.assertIn("actions.size == 3 && index == 1", row)
        self.assertIn("DockAction(", row)
        self.assertIn(".selectableGroup()", dock)
        self.assertIn("role = Role.Tab", dock)
        self.assertIn("step * position", dock)
        self.assertIn("val collapsed = hidden && !holding", host)
        self.assertIn("docked && holding", host)
        self.assertIn("lastBar = readyBar.presentationOnly()", host)
        floating = (components / "DockContent.kt").read_text()
        self.assertIn("sides = emptyList(),", floating)
        self.assertIn("val home = (bar?.content as? FloatingBarContent.HomeNavigation)?.dock", host)
        self.assertIn("fabClearance = HomeDockClearance", HOME.read_text())
        self.assertIn("if (embedded) HomeDockTabsClearance else 0.dp", (HOME_DIR / "ProfilePage.kt").read_text())
        stats = (HOME_DIR.parent / "stats/StatsPage.kt").read_text()
        self.assertEqual(stats.count("fabClearance = HomeDockClearance"), 1)
        self.assertEqual(stats.count("fabClearance = PageDockClearance"), 1)

    def test_dock_primary_tabs_and_action_transitions(self):
        dock = (HOME_DIR.parents[1] / "components/dock/HomeDock.kt").read_text()
        actions, tabs = dock.split("private fun HomeTabs(")
        self.assertIn("tint = colors.primary", tabs)
        self.assertIn("color = colors.primary", tabs)
        self.assertIn("lerp(colors.surfaceContainerHigh, colors.primary,", tabs)
        self.assertNotIn("tab.color", tabs)
        self.assertIn("graphicsLayer { alpha = fraction }", actions)
        self.assertIn("enabled = active && !collapsed && action != null", actions)
        icon, label = actions.split("targetState = action.label")
        self.assertIn("targetState = action.icon to action.color", icon)
        self.assertIn("primary -> colors.onPrimary", icon)
        self.assertIn("Icon(icon, null, Modifier.size(DockDimensions.IconSize), tint = content)", icon)
        self.assertIn("transitionSpec = { fade }", icon)
        self.assertIn("modifier = Modifier.weight(1f, fill = false)", label)
        self.assertIn("slideInVertically(slide) { it }", label)
        self.assertIn("slideOutVertically(slide) { -it }", label)

    def test_home_pager_order_and_shared_shell(self):
        page = HOME.read_text(encoding="utf-8")
        header_file = HEADER.read_text(encoding="utf-8")
        self.assertIn("internal fun HomeTabHeader(", header_file)
        self.assertIn("titleLargeEmphasized", header_file)
        self.assertIn("internal fun HomeHeaderScrim(", header_file)

        tabs = page.split("internal enum class HomeTab", 1)[1].split("\n}\n", 1)[0]
        entries = tabs.split(") {\n", 1)[1]
        positions = [entries.index(name + "(") for name in ("Conversations", "Stats", "Profile")]
        self.assertEqual(positions, sorted(positions))
        self.assertIn("initialPage = HomeTab.Conversations.ordinal", page)
        self.assertNotIn("homeSideTabs", page)

        # 三页底色统一走调色板 pageBackground，不再在会话 surface 和 topBar 之间插值。
        self.assertIn("val pageBackground = LocalUiSlots.current.pageBackground", page)
        self.assertIn("drawRect(pageBackground)", page)
        self.assertNotIn("sideSurface", page)
        self.assertNotIn("backgroundColor()", page)

        # 会话页非多选态也走同一个 HomeTabHeader。
        conversation_header = page.split("internal fun HomeConversationHeader(", 1)[1].split("\nprivate fun PagerState", 1)[0]
        self.assertIn("HomeTabHeader(", conversation_header)
        self.assertIn("ConversationSelectionBar(", conversation_header)

        pager = page.split("HorizontalPager(", 1)[1].split("SaltModalSheet(", 1)[0]
        branch_order = [pager.index(name + " ->") for name in ("HomeTab.Conversations", "HomeTab.Stats", "HomeTab.Profile")]
        self.assertEqual(branch_order, sorted(branch_order))
        self.assertIn("HomeConversationHeader(", pager)
        self.assertIn("HomeTab.Stats -> StatsPage(embedded = true, exportController = statsExport)", pager)
        self.assertIn("onOpenStats = { showTab(HomeTab.Stats) }", pager)
        self.assertIn("HomeHeaderScrim(", pager)
        self.assertNotIn("NewChatAssistantSheet", page)


if __name__ == "__main__":
    unittest.main()
