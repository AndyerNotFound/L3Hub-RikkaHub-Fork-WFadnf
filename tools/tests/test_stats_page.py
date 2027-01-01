"""Source guards for the OpenAGW-inspired stats dashboard, export FAB and profile layout."""
from pathlib import Path
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
APP = ROOT / "app/src/main/java/me/rerere/rikkahub/ui"
STATS = APP / "pages/stats"
HOME = APP / "pages/home"
RES = ROOT / "app/src/main/res"


def read(path: Path) -> str:
    return path.read_text(encoding="utf-8")


class StatsPageTest(unittest.TestCase):
    def test_ranges_are_one_seven_thirty_and_all(self):
        vm = read(STATS / "StatsVM.kt")
        block = vm.split("enum class UsageRange", 1)[1].split("}", 1)[0]
        self.assertIn("DAY(1)", block)
        self.assertIn("WEEK(7)", block)
        self.assertIn("MONTH(30)", block)
        self.assertIn("ALL(null)", block)
        self.assertNotIn("QUARTER", block)
        metric_cards = read(STATS / "StatsMetricCards.kt")
        self.assertIn("UsageRange.DAY -> R.string.stats_page_range_1d", metric_cards)
        self.assertIn("HugeIcons.Calendar03", metric_cards)
        self.assertIn("StatsDateRangeDialog(", metric_cards)
        self.assertIn("selectableDates = object : SelectableDates", read(STATS / "StatsDateRangeDialog.kt"))

    def test_custom_range_bounds_are_applied_to_queries(self):
        vm = read(STATS / "StatsVM.kt")
        self.assertIn("resolveUsageWindow(range, customRange, today)", vm)
        self.assertIn("val before = window.beforeMillis(zone)", vm)
        self.assertIn("getTotals(since, before)", vm)
        self.assertIn("getTotalsByModel(since, before)", vm)
        self.assertIn("getTotalsBySourceModel(since, before)", vm)
        dao = read(ROOT / "app/src/main/java/me/rerere/rikkahub/data/db/dao/UsageRecordDAO.kt")
        self.assertGreaterEqual(dao.count("created_at < :before"), 5)

    def test_cards_stay_in_place_with_counter_and_progress_refresh(self):
        page = read(STATS / "StatsPage.kt")
        metric_cards = read(STATS / "StatsMetricCards.kt")
        chart_cards = read(STATS / "StatsChartCards.kt")
        combined = "\n".join((page, metric_cards, chart_cards))
        self.assertNotIn("MotionScrollSwap", combined)
        self.assertIn("AnimatedCounterText(", combined)
        self.assertIn("AnimatedRefreshText(", combined)
        self.assertIn("LinearProgressIndicator(", metric_cards)
        self.assertIn("chartProgress.animateTo(1f", chart_cards)
        self.assertIn("pieProgress.animateTo(1f", chart_cards)
        self.assertIn("animateFloatAsState(", chart_cards)
        self.assertIn("setCustomRange", page)
        self.assertIn("animateColorAsState", read(STATS / "StatsHeatmapCard.kt"))

    def test_conversation_dashboard_scrolls_inside_the_quota_card(self):
        # 顶栏使用限额卡片的统一滚动区；消息详情抽屉单独由 ChatList 持有。
        chat = read(APP / "pages/chat/ChatPage.kt")
        self.assertNotIn("showUsageSheet", chat)
        self.assertNotIn("SaltModalSheet(", chat)
        strip = read(APP / "components/ai/ChatQuotaStrip.kt")
        self.assertIn(".verticalScroll(rememberScrollState())", strip)
        self.assertIn("usageContent()", strip)

    def test_stats_uses_conversation_shell_and_export_fab_without_topbar_export(self):
        page = read(STATS / "StatsPage.kt")
        metric_cards = read(STATS / "StatsMetricCards.kt")
        chart_cards = read(STATS / "StatsChartCards.kt")

        # 与首页内嵌统计共用会话页外壳：固定紧凑页头、透明 DockScaffold、同色顶部渐隐。
        self.assertIn("HomeTabHeader(", page)
        self.assertIn("HomeHeaderScrim(", page)
        self.assertIn("containerColor = Color.Transparent", page)
        self.assertNotIn("navigationBarsPadding()", page)
        self.assertIn("val graphicsLayer = rememberGraphicsLayer()", page)

        # 导出 FAB 取代右上角导出按钮：内嵌由 HomePage 声明，独立统计页自己声明。
        self.assertEqual(page.count("ProvidePageDock("), 1)
        standalone_fab = page.split("if (!embedded) {", 1)[1].split("if (embedded) {", 1)[0]
        self.assertIn("ProvidePageDock(", standalone_fab)
        self.assertIn("icon = HugeIcons.Download04", page)
        self.assertIn("loading = exportController.exporting", page)
        self.assertIn("if (exportController.dialogVisible)", page)
        app_bar = page.split("LargeFlexibleTopAppBar(", 1)[1].split("containerColor = pageBackground", 1)[0]
        self.assertNotIn("actions =", app_bar)
        self.assertNotIn("Download04", app_bar)
        self.assertNotIn("CircularProgressIndicator", page)

        # OpenAGW m3 卡片顺序：数据总览 → Token 用量 → 趋势 → 模型 → 来源 → 热力图（末卡）。
        content = page.split("private fun StatsContent(", 1)[1]
        order = [
            content.index(token)
            for token in (
                "StatsOverviewCard(",
                "UsageSummaryCard(",
                "UsageTrendCard(",
                "UsageBreakdownCard(",
                "StatsHeatmapCard(",
            )
        ]
        self.assertEqual(order, sorted(order))
        self.assertEqual(content.count("StatsHeatmapCard("), 1)

        # OpenAGW 指标块与图表形态胶囊切换。
        self.assertIn("surfaceContainerLow", metric_cards)
        self.assertIn("titleMediumEmphasized", metric_cards)
        self.assertIn("titleLargeEmphasized", metric_cards)
        self.assertIn("StatsModeSwitch(", chart_cards)
        self.assertIn("UsageLineChart(", chart_cards)
        self.assertIn("UsagePieContent(", chart_cards)
        self.assertIn("BreakdownChartMode.BARS, BreakdownChartMode.PIE", chart_cards)

    def test_profile_uses_compact_card_shell_without_duplicate_heatmap(self):
        profile = read(HOME / "ProfilePage.kt")
        self.assertIn("HomeTabHeader(", profile)
        self.assertIn("HomeHeaderScrim(", profile)
        self.assertIn("rememberSettingsLauncher()", profile)
        self.assertIn("Settings03", profile)
        self.assertIn("ProfileSummaryCard(", profile)
        self.assertIn("Modifier.size(72.dp)", profile)
        self.assertIn("titleLargeEmphasized", profile)
        self.assertIn("CardGroupIcon(icon = icon)", profile)
        self.assertIn("onOpenStats", profile)
        self.assertIn("if (onOpenStats != null) onOpenStats()", profile)
        self.assertNotIn("navigate(Screen.Setting)", profile)
        self.assertNotIn("StatsHeatmapCard", profile)
        self.assertNotIn("StatsVM", profile)
        self.assertNotIn('item(key = "heatmap")', profile)
        # 设置入口恢复放在「我的」列表底部（tools 卡之后）。
        self.assertIn('item(key = "settings")', profile)
        self.assertLess(profile.index('item(key = "tools")'), profile.index('item(key = "settings")'))
        self.assertIn("openSettings(source)", profile)
        self.assertNotIn("MaterialShapes.Cookie4Sided", profile)

        # 导出控制器不允许 ready 门控把点击吞掉；统计加载失败也要结束 loading。
        controller = read(STATS / "StatsExportController.kt")
        request_block = controller.split("fun requestExport()", 1)[1].split("}", 1)[0]
        self.assertNotIn("ready", request_block)
        self.assertIn("if (!exporting) dialogVisible = true", request_block)
        self.assertIn("catch (_: Exception)", read(STATS / "StatsVM.kt"))

        # 独立 Profile 路由仍能导航到独立统计页。
        self.assertIn("navController.navigate(Screen.Stats)", profile)

    def test_strings_exist_in_supported_locales(self):
        keys = (
            "stats_page_range_1d",
            "stats_page_range_custom",
            "stats_page_overview_title",
            "stats_page_overview_subtitle",
            "stats_page_active_days",
            "stats_page_trend_title",
            "stats_page_chart_bar",
            "stats_page_chart_line",
            "stats_page_chart_bars",
            "stats_page_chart_pie",
        )
        for locale in ("values", "values-zh", "values-zh-rTW"):
            entries = {
                entry.get("name")
                for entry in ET.parse(RES / locale / "strings.xml").getroot()
            }
            for key in keys:
                self.assertIn(key, entries, locale)


if __name__ == "__main__":
    unittest.main()
