"""Guards for the OpenAGW sidebar inside the settings shell."""
from pathlib import Path
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
APP = ROOT / 'app/src/main/java/me/rerere/rikkahub'
SETTING = APP / 'ui/pages/setting'


class SettingsSidebarTest(unittest.TestCase):
    def test_route_wraps_navdisplay_once_without_touching_fab_order(self):
        route = (APP / 'RouteActivity.kt').read_text(encoding='utf-8')
        self.assertEqual(route.count('SettingsSidebarShell('), 1)
        self.assertEqual(route.count('NavDisplay('), 1)
        self.assertLess(route.index('SettingsSidebarShell('), route.index('NavDisplay('))
        self.assertLess(route.index('NavDisplay('), route.index('AppFabHost(appFab'))
        self.assertIn('navigator.selectSettingsDestination(target)', route)

    def test_sidebar_uses_material3_surface_and_motion_helpers(self):
        side = (SETTING / 'SettingsSidebar.kt').read_text(encoding='utf-8')
        for token in (
            'androidx.compose.material3.Surface',
            'motionDpAsState(',
            'motionFloatAsState(',
            'SETTINGS_COLLAPSED_WIDTH',
            'SETTINGS_EXPANDED_WIDTH',
            'settingsRailRowSpecs(',
            'sidebarGliderOffsetDp(',
            'rememberSharedPreferenceBoolean(SETTINGS_SIDEBAR_EXPANDED_KEY',
            'shouldShowSettingsSidebar(',
        ):
            self.assertIn(token, side)
        self.assertNotIn('tween(', side)
        self.assertNotIn('spring(', side)
        # 手机浮层点选收起，宽屏右推不遮挡
        self.assertIn('LocalConfiguration.current.screenWidthDp >= 840', side)

    def test_setting_page_list_and_card_activity_guards_untouched(self):
        page = (SETTING / 'SettingPage.kt').read_text(encoding='utf-8')
        self.assertIn('SettingsListGroup(', page)
        self.assertIn('ColorModeChoices(colorMode, onColorModeChange)', page)
        self.assertNotIn('SettingsSidebarShell(', page)

    def test_strings_exist_in_all_locales(self):
        keys = {
            'settings_sidebar_overview',
            'settings_sidebar_expand',
            'settings_sidebar_collapse',
            'settings_sidebar_switch_theme',
        }
        for locale in ('values', 'values-zh', 'values-zh-rTW'):
            root = ET.parse(ROOT / 'app/src/main/res' / locale / 'strings.xml').getroot()
            names = {node.attrib['name'] for node in root.findall('string')}
            self.assertTrue(keys.issubset(names), locale)


if __name__ == '__main__':
    unittest.main()
