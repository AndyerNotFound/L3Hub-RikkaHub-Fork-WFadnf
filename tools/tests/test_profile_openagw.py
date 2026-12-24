"""Guards for the OpenAGW overview-style 'My' (Profile) page."""
from pathlib import Path
import re
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
HOME = ROOT / 'app/src/main/java/me/rerere/rikkahub/ui/pages/home'
RES = ROOT / 'app/src/main/res'


class ProfileOpenAgwTest(unittest.TestCase):
    def test_page_keeps_shell_and_guarded_tokens(self):
        page = (HOME / 'ProfilePage.kt').read_text(encoding='utf-8')
        for token in (
            'HomeTabHeader(',
            'HomeHeaderScrim(',
            'rememberSettingsLauncher()',
            'Settings03',
            'ProfileSummaryCard(',
            'Modifier.size(72.dp)',
            'titleLargeEmphasized',
            'CardGroupIcon(icon = icon)',
            'ProfileProvidersOverviewCard(',
            'ProfileUsageOverviewCard(',
            'LifecycleResumeEffect(vm)',
            'vm.refreshOverviewStats()',
            'if (onOpenStats != null) onOpenStats()',
            'navController.navigate(Screen.Stats)',
        ):
            self.assertIn(token, page)
        for forbidden in ('StatsVM', 'StatsHeatmapCard', 'navigate(Screen.Setting)'):
            self.assertNotIn(forbidden, page)

        # 底部列表保留独立的设置入口卡片（不只顶栏小图标）。
        self.assertIn('item(key = "settings")', page)
        settings_block = page.split('item(key = "settings")', 1)[1].split('\n                }', 1)[0]
        for token in ('CardGroup {', 'CardGroupIcon(HugeIcons.Settings03)', 'openSettings(source)', 'R.string.settings'):
            self.assertIn(token, settings_block)

    def test_providers_overview_routes_and_avoids_network_quota_queries(self):
        cards = (HOME / 'ProfileOpenAgwCards.kt').read_text(encoding='utf-8')
        page = (HOME / 'ProfilePage.kt').read_text(encoding='utf-8')
        self.assertIn('Screen.SettingProviderDetail(', page)
        self.assertIn('Screen.SettingProvider)', page)
        self.assertIn('LazyRow(', cards)
        self.assertIn('ProfileStatBox(', cards)
        self.assertNotIn('ProviderQuotaText(', cards)

    def test_view_model_uses_lightweight_totals_on_io_without_changing_daos(self):
        vm = (HOME / 'ProfileVM.kt').read_text(encoding='utf-8')
        for token in ('UsageRecordDAO', 'ConversationDAO', 'MessageNodeDAO', 'Dispatchers.IO', 'usageRecordDAO.getTotals()'):
            self.assertIn(token, vm)

    def test_all_referenced_profile_strings_exist_in_all_locales(self):
        sources = (HOME / 'ProfilePage.kt').read_text(encoding='utf-8') + (
            (HOME / 'ProfileOpenAgwCards.kt').read_text(encoding='utf-8')
        )
        referenced = {
            name for name in re.findall(r'R\.string\.(profile_page_\w+)', sources)
        }
        self.assertTrue(referenced, 'expected profile_page_* string references')
        for locale in ('values', 'values-zh', 'values-zh-rTW'):
            root = ET.parse(RES / locale / 'strings.xml').getroot()
            names = {node.attrib['name'] for node in root.findall('string')}
            self.assertTrue(referenced.issubset(names), f'{locale} missing {referenced - names}')


if __name__ == '__main__':
    unittest.main()
