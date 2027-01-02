"""Source guards for the OpenAGW-inspired stats dashboard, export FAB and profile layout."""
from pathlib import Path
import re
import sqlite3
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

    def test_trend_sql_groups_real_usage_into_24_half_open_intervals(self):
        dao = read(APP.parent / "data/db/dao/UsageRecordDAO.kt")

        def query(name):
            block = dao.split(f"suspend fun {name}(", 1)[0].rsplit("@Query(", 1)[1]
            return "".join(re.findall(r'"([^"\n]+)"', block))

        db = sqlite3.connect(":memory:")
        self.addCleanup(db.close)
        db.execute("CREATE TABLE usage_record(created_at INTEGER, prompt_tokens INTEGER, "
                   "completion_tokens INTEGER, cached_tokens INTEGER, cost REAL)")
        since = 1_800_000_000_000
        for span in (24 * 3600000, 7 * 86400000, 30 * 86400000, 23 * 3600000, 25 * 3600000, 123456789):
            with self.subTest(span=span):
                db.execute("DELETE FROM usage_record")
                args = dict(since=since, before=since + span, bucketCount=24)
                self.assertEqual([], db.execute(query("getTotalsByTimeBucket"), args).fetchall())
                self.assertIsNone(db.execute(query("getTotals"), args).fetchone()[-1])
                # 每个分界线两侧各放一条，窗口外再放两条；有效记录必须不重不漏。
                for i in range(25):
                    boundary = since + (span * i + 23) // 24
                    db.execute("INSERT INTO usage_record VALUES (?, 1, 2, 1, NULL)", (boundary - 1,))
                    db.execute("INSERT INTO usage_record VALUES (?, ?, 5, 3, 0.25)", (boundary, 10 + i))
                rows = db.execute(query("getTotalsByTimeBucket"), args).fetchall()
                self.assertEqual([(i, i + 11, 7, 4, 0.25) for i in range(24)], rows)
                totals = db.execute(query("getTotals"), args).fetchone()
                self.assertEqual(since, totals[-1])
                self.assertEqual(totals[:-1], tuple(sum(col) for col in list(zip(*rows))[1:]))

    def test_both_charts_use_the_same_time_intervals_and_smooth_lines(self):
        window = read(STATS / "StatsUsageWindow.kt")
        self.assertIn("TREND_BUCKET_COUNT = 24", window)
        self.assertIn("List(TREND_BUCKET_COUNT)", window)
        vm = read(STATS / "StatsVM.kt")
        self.assertIn("getTotalsByTimeBucket(trendStart, before, TREND_BUCKET_COUNT)", vm)
        charts = read(STATS / "StatsChartCards.kt")
        self.assertEqual(charts.count("rememberTrendLabels(points, textMeasurer, labelStyle)"), 2)
        self.assertIn("selected?.intervalLabel()", charts)
        self.assertIn("path.cubicTo(", charts)
        self.assertIn("drawSeries(input, colorScheme.primary)", charts)
        self.assertIn("drawSeries(output, colorScheme.tertiary)", charts)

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

    def test_chart_mode_slides_only_the_plot(self):
        charts = read(STATS / "StatsChartCards.kt")
        slide = charts.split("StatsChartSlide(", 1)[1].split("internal fun UsageTrendCard(", 1)[0]
        self.assertIn("targetState = mode", slide)
        self.assertIn("SlideDirection.Start", slide)
        self.assertIn("SlideDirection.End", slide)
        self.assertIn("slideIntoContainer(direction, slideSpec)", slide)
        self.assertIn("slideOutOfContainer(direction, slideSpec)", slide)
        self.assertIn("SizeTransform(clip = true)", slide)
        self.assertIn("rememberSlideSpec<IntOffset>()", slide)
        self.assertIn("rememberSlideSpec<IntSize>()", slide)

        # 读数和空态不随图表出入；新旧图表分别读取自己的模式。
        trend = charts.split("internal fun UsageTrendCard(", 1)[1].split("private fun UsageReadout(", 1)[0]
        breakdown = charts.split("internal fun UsageBreakdownCard(", 1)[1].split("private fun UsagePieContent(", 1)[0]
        for card, fixed, mode in (
            (trend, "UsageReadout(", "StatsChartMode.BAR"),
            (breakdown, "if (rows.isEmpty())", "BreakdownChartMode.BARS"),
        ):
            before, content = card.split("StatsChartSlide(mode) { current ->", 1)
            self.assertIn(fixed, before)
            self.assertIn(f"current == {mode}", content)

    def test_chart_switch_is_compact_and_slides_one_indicator(self):
        charts = read(STATS / "StatsChartCards.kt")
        switch = charts.split("StatsModeSwitch(", 1)[1].split("StatsChartSlide(", 1)[0]
        # 选项不能再嵌可点击 Surface，否则默认的 48dp 最小高度会撑开外框。
        self.assertEqual(switch.count("Surface("), 1)
        self.assertIn(".selectable(", switch)
        self.assertIn("role = Role.Tab", switch)
        self.assertIn(".width(IntrinsicSize.Max)", switch)
        self.assertIn(".weight(1f)", switch)
        self.assertIn("minHeight = 28.dp", switch)
        self.assertIn(".padding(2.dp)", switch)
        self.assertIn("animationSpec = rememberSlideSpec()", switch)
        self.assertIn(".drawBehind", switch)
        self.assertIn("LayoutDirection.Rtl", switch)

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
        # 选项顺序和滑动方向都以枚举声明顺序为准。
        self.assertIn("enum class StatsChartMode { BAR, LINE }", chart_cards)
        self.assertIn("options = StatsChartMode.entries", chart_cards)
        self.assertIn("enum class BreakdownChartMode { BARS, PIE }", chart_cards)
        self.assertIn("options = BreakdownChartMode.entries", chart_cards)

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
