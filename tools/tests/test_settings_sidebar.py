"""Guards for the sidebar-only settings shell and its OpenAGW motion."""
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
        self.assertIn('settingsSidebarSceneSwitchForward(', route)
        self.assertIn('rememberSettingsPagePushSpec()', route)
        self.assertIn('settingsPagePush(sidebarForward, settingsPagePushOffset)', route)
        self.assertIn('childHost.isSettingsHomeWindow', route)
        self.assertNotIn('childHost.root == Screen.Setting', route)

    def test_nav_entry_uses_bundle_saveable_default_content_key(self):
        route = (APP / 'RouteActivity.kt').read_text(encoding='utf-8')
        self.assertIn('NavEntry<NavKey>(screen, metadata = metadata)', route)
        self.assertNotIn('contentKey = screen', route)

    def test_sidebar_pushes_fixed_width_content_and_animates_all_parts(self):
        side = (SETTING / 'SettingsSidebar.kt').read_text(encoding='utf-8')
        for token in (
            'androidx.compose.material3.Surface',
            'animateDpAsState(',
            'animateFloatAsState(',
            'rememberSlideSpec',
            'rememberFixedSpec<Float>(200',
            'MotionExpandCollapse(',
            'graphicsLayer {',
            'SETTINGS_COLLAPSED_WIDTH',
            'SETTINGS_EXPANDED_WIDTH',
            'settingsRailRowSpecs()',
            'sidebarGliderOffsetDp(',
            'rememberSharedPreferenceBoolean(SETTINGS_SIDEBAR_EXPANDED_KEY',
            'shouldShowSettingsSidebar(',
            'LocalConfiguration.current.screenWidthDp >= 840',
            'BackHandler(enabled = expanded)',
            'Key.Escape',
        ):
            self.assertIn(token, side)
        self.assertNotIn('tween(', side)
        self.assertNotIn('spring(', side)
        self.assertNotIn('SETTINGS_OVERVIEW_KEY', side)
        self.assertNotIn('Row(modifier = modifier.fillMaxSize())', side)

        logic = (SETTING / 'SettingsSidebarLogic.kt').read_text(encoding='utf-8')
        self.assertIn('SETTINGS_DEFAULT_SCREEN', logic)
        self.assertNotIn('SETTINGS_OVERVIEW_KEY', logic)

        nav_context = (APP / 'ui/context/NavContext.kt').read_text(encoding='utf-8')
        self.assertIn('settingsSidebarTargetStack', nav_context)
        self.assertNotIn('val prefix = stack.subList', nav_context)

    def test_settings_home_page_is_removed_and_legacy_route_redirects(self):
        self.assertFalse((SETTING / 'SettingPage.kt').exists())
        pages = (APP / 'ui/navigation/ScreenPages.kt').read_text(encoding='utf-8')
        self.assertNotIn('SettingPage()', pages)
        self.assertIn('Screen.Setting -> ScreenContent(SETTINGS_DEFAULT_SCREEN)', pages)

        activity = (APP / 'ui/activity/SettingsCardActivity.kt').read_text(encoding='utf-8')
        self.assertIn('HOME -> SETTINGS_DEFAULT_SCREEN', activity)
        self.assertIn('override val isSettingsHomeWindow: Boolean by lazy { entryName == HOME }', activity)

    def test_strings_exist_in_all_locales_without_overview(self):
        keys = {
            'settings_sidebar_expand',
            'settings_sidebar_collapse',
            'settings_sidebar_switch_theme',
        }
        for locale in ('values', 'values-zh', 'values-zh-rTW'):
            root = ET.parse(ROOT / 'app/src/main/res' / locale / 'strings.xml').getroot()
            names = {node.attrib['name'] for node in root.findall('string')}
            self.assertTrue(keys.issubset(names), locale)
            self.assertNotIn('settings_sidebar_overview', names, locale)


if __name__ == '__main__':
    unittest.main()
