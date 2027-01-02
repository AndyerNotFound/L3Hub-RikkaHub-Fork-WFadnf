"""Guards for the full-width settings shell, floating header and container transform."""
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
        self.assertLess(route.index('NavDisplay('), route.index('DockHost(appFab'))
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

    def test_sidebar_overlays_the_full_width_page_and_closes_on_all_screen_sizes(self):
        side = (SETTING / 'SettingsSidebar.kt').read_text(encoding='utf-8')
        shell = side.split('internal fun SettingsSidebarShell(', 1)[1].split('private fun Modifier.', 1)[0]
        self.assertLess(shell.index('content = content'), shell.index('SettingsRail('))
        self.assertLess(shell.index('content = content'), shell.index('BackHandler(enabled = expanded)'))
        self.assertIn('shouldShowSettingsSidebar(', shell)
        self.assertIn('LocalFloatingNavigation provides navigation', shell)
        self.assertIn('Key.Escape', shell)
        self.assertIn('safeDrawingPadding()', shell)
        action = shell.split('onRowAction = { key ->', 1)[1]
        self.assertLess(action.index('sidebar.dismiss()'), action.index('when (key)'))
        for token in ('SETTINGS_COLLAPSED_WIDTH', 'translationX', 'screenWidthDp', 'rememberSharedPreferenceBoolean'):
            self.assertNotIn(token, side)
        self.assertIn('settingsRailRowSpecs()', side)
        self.assertIn('sidebarGliderOffsetDp(', side)

        logic = (SETTING / 'SettingsSidebarLogic.kt').read_text(encoding='utf-8')
        self.assertIn('SETTINGS_DEFAULT_SCREEN', logic)
        self.assertNotIn('SETTINGS_OVERVIEW_KEY', logic + side)
        self.assertNotIn('SETTINGS_SIDEBAR_EXPANDED_KEY', logic + side)

    def test_navigation_pill_transforms_into_the_floating_card(self):
        side = (SETTING / 'SettingsSidebar.kt').read_text(encoding='utf-8')
        pill = side.split('private fun SettingsNavigationPill(', 1)[1].split('private fun SettingsRail(', 1)[0]
        buttons = pill.split('Surface(', 1)[1]
        self.assertLess(buttons.index('settings_sidebar_expand'), buttons.index('back()'))
        for token in (
            'sidebar.open(key, assistantMenu)', '.navigationBounds(this, key)', '.navigationBounds(this, sidebar.source)',
            'sharedBounds(', 'rememberSharedContentState(key)', 'BoundsTransform { _, _ -> spatial }',
            'OverlayClip(SettingsNavigationShape)', 'rememberSpatialSpec<Rect>()', 'rememberEffectsSpec<Float>()',
            'if (!LocalAnimationsEnabled.current)', 'skipToLookaheadSize()',
        ):
            self.assertIn(token, side)
        self.assertNotIn('tween(', side)
        self.assertNotIn('spring(', side)

    def test_floating_header_is_opt_in_and_reuses_the_page_slots(self):
        style = APP / 'ui/style'
        components = (style / 'StyledComponents.kt').read_text(encoding='utf-8')
        self.assertEqual(components.count('FloatingPageHeader(navigation, navigationIcon, title, actions,'), 3)
        header = (style / 'FloatingPageHeader.kt').read_text(encoding='utf-8')
        for token in ('compositionLocalOf<FloatingNavigation?> { null }', 'Brush.verticalGradient(',
                      'windowInsetsPadding(windowInsets)', 'heightOffsetLimit = 0f', 'shape = CircleShape',
                      'navigation(navigationIcon)', 'content = actions', 'placeRelative('):
            self.assertIn(token, header)
        for page in ('extensions/ExtensionsPage.kt', 'quickstart/QuickStartPage.kt'):
            source = (SETTING.parent / page).read_text(encoding='utf-8')
            self.assertIn('ui.style.LargeFlexibleTopAppBar', source)

    def test_sidebar_switches_still_use_the_settings_stack(self):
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
