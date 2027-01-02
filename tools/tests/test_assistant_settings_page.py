"""Guards for the unified assistant settings form page and retired link-hub home page."""
from pathlib import Path
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
APP = ROOT / 'app/src/main/java/me/rerere/rikkahub'
DETAIL = APP / 'ui/pages/assistant/detail'
RES = ROOT / 'app/src/main/res'

TABS = (
    'AssistantBasicPage',
    'AssistantPromptPage',
    'AssistantExtensionsPage',
    'AssistantMemoryPage',
    'AssistantMcpPage',
    'AssistantLocalToolPage',
    'AssistantHeartbeatPage',
    'AssistantRequestPage',
)


class AssistantSettingsPageTest(unittest.TestCase):
    def test_sidebar_assistant_entry_keeps_management_list(self):
        entries = (APP / 'ui/pages/setting/SettingsEntries.kt').read_text(encoding='utf-8')
        self.assertIn('Assistants(R.string.setting_page_assistant, HugeIcons.LookTop, Screen.Assistant)', entries)

        pages = (APP / 'ui/navigation/ScreenPages.kt').read_text(encoding='utf-8')
        self.assertIn('Screen.Assistant -> { AssistantPage() }', pages)
        self.assertIn('is Screen.AssistantSettings -> { AssistantSettingsPage(id = screen.id) }', pages)
        logic = (APP / 'ui/pages/setting/SettingsSidebarLogic.kt').read_text(encoding='utf-8')
        self.assertIn('Screen.Assistant,', logic)
        self.assertIn('is Screen.AssistantSettings,', logic)
        self.assertNotIn('AssistantDetailPage(', pages)
        self.assertNotIn('AssistantBasicPage(screen.id)', pages)

    def test_sidebar_keeps_assistants_highlight_for_settings_and_management_routes(self):
        logic = (APP / 'ui/pages/setting/SettingsSidebarLogic.kt').read_text(encoding='utf-8')
        section = logic.split('private fun settingsEntryForSubpage', 1)[1].split('\n}', 1)[0]
        self.assertIn('Screen.Assistant,', section)
        self.assertIn('is Screen.MemoryFile,', section)
        self.assertIn('if (isAssistantSettingsEditor(screen)) SettingsEntry.Assistants', section)

    def test_link_hub_detail_page_is_removed_and_settings_entries_go_direct(self):
        hub = (DETAIL / 'AssistantDetailPage.kt').read_text(encoding='utf-8')
        for token in ('SettingsLinkGroup(', 'SettingsLink(', 'AssistantHeader(', 'navController', 'Screen.AssistantBasic'):
            self.assertNotIn(token, hub)
        self.assertIn('AssistantSettingsPage(id = id)', hub)

        home = (APP / 'ui/pages/home/HomePage.kt').read_text(encoding='utf-8')
        self.assertIn('navController.navigate(Screen.AssistantSettings(assistant.id.toString()))', home)
        self.assertIn('onOpenAssistantManagement = { navController.navigate(Screen.Assistant) }', home)

        page = (APP / 'ui/pages/assistant/AssistantPage.kt').read_text(encoding='utf-8')
        self.assertIn('navController.navigate(Screen.AssistantSettings(id = assistant.id.toString()))', page)

        picker = (APP / 'ui/components/ai/AssistantPicker.kt').read_text(encoding='utf-8')
        self.assertIn('navController.navigate(Screen.AssistantSettings(assistant.id.toString()))', picker)

        avatar = (APP / 'ui/components/message/ChatMessageAvatar.kt').read_text(encoding='utf-8')
        self.assertIn('Screen.AssistantSettings(id = it.toString())', avatar)

        chat = (APP / 'ui/pages/chat/ChatPage.kt').read_text(encoding='utf-8')
        self.assertIn('FloatingBarItem.ASSISTANT -> open(Screen.AssistantSettings())', chat)

        fab_activity = (APP / 'ui/activity/FabPageActivity.kt').read_text(encoding='utf-8')
        self.assertIn('Assistant(Screen.AssistantSettings()),', fab_activity)
        self.assertNotIn('Assistant(Screen.Assistant),', fab_activity)

    def test_editor_and_legacy_routes_use_categories_without_enabling_the_main_menu(self):
        logic = (APP / 'ui/pages/setting/SettingsSidebarLogic.kt').read_text(encoding='utf-8')
        pages = (APP / 'ui/navigation/ScreenPages.kt').read_text(encoding='utf-8')
        editor = logic.split('internal fun isAssistantSettingsEditor(', 1)[1].split('else -> false', 1)[0]
        routes = [line.strip().split(' -> ')[0] for line in pages.splitlines() if '-> { AssistantSettingsPage(' in line]
        self.assertEqual(len(routes), 10)
        for route in routes:
            self.assertIn(route + ',', editor)
        self.assertNotIn('Screen.Assistant,', editor)
        self.assertNotIn('Screen.MemoryFile', editor)

    def test_assistant_submenu_reuses_one_card_and_returns_to_the_main_level_in_place(self):
        side = (APP / 'ui/pages/setting/SettingsSidebar.kt').read_text(encoding='utf-8')
        self.assertIn('hasMainMenu || isAssistantSettingsEditor(backStack.lastOrNull())', side)
        self.assertIn('LocalAssistantSettingsMenu.current', side)
        self.assertIn('showAssistant && hasMainMenu', side)
        self.assertIn('showAssistant = false', side)
        self.assertIn('key == SettingsEntry.Assistants.name && assistantMenu != null', side)
        self.assertIn('showAssistant = true', side)
        self.assertIn('onManage = if (hasMainMenu)', side)
        self.assertIn('assistantMenu.onSelectTab(tab)', side)
        self.assertIn('AssistantSettingsRail(', side)
        self.assertIn('targetState = showAssistant', side)

    def test_unified_page_uses_the_floating_header_and_eight_full_width_forms(self):
        source = (DETAIL / 'AssistantSettingsPage.kt').read_text(encoding='utf-8')
        rail = (DETAIL / 'AssistantSettingsRail.kt').read_text(encoding='utf-8')
        self.assertIn('LargeFlexibleTopAppBar(', source)
        self.assertIn('selectedTab.label()', source)
        self.assertIn('LocalAssistantSettingsMenu provides menu', source)
        self.assertIn('CardGroup(', source)
        self.assertIn('Modifier.fillMaxSize().padding(innerPadding)', source)
        for token in ('ASSISTANT_RAIL_COLLAPSED_WIDTH', 'ASSISTANT_RAIL_EXPANDED_WIDTH', 'translationX',
                      'railExpanded', 'screenWidthDp', 'BackHandler(', 'settings_sidebar_expand'):
            self.assertNotIn(token, source + rail)
        self.assertNotIn('AssistantSettingsRail(', source)
        self.assertIn('SettingsMenuRow(', rail)
        self.assertIn('AssistantSettingsTab.entries', rail)
        self.assertIn('onSelectTab(tab)', rail)
        self.assertIn('selectedTab = tab', source)
        self.assertNotIn('PagerTabs(', source)
        self.assertNotIn('HorizontalPager(', source)
        self.assertIn('SaltModalSheet(', source)
        self.assertIn('Screen.Assistant', source)
        self.assertNotIn('SettingsLinkGroup', source)
        self.assertNotIn('SettingsLink(', source)
        self.assertIn('onClick = { showAssistantSwitcher = true },', source)
        for composable in TABS:
            self.assertIn(f'{composable}(', source)
        self.assertEqual(source.count('embedded = true'), len(TABS))

    def test_embedded_subpages_key_viewmodel_by_assistant_id(self):
        for composable in TABS:
            file = DETAIL / f'{composable}.kt'
            source = file.read_text(encoding='utf-8')
            self.assertIn('embedded: Boolean = false', source, composable)
            self.assertIn('key = "assistant-detail-$id"', source, composable)

    def test_manage_string_and_switch_string_exist_in_supported_locales(self):
        for locale in ('values', 'values-zh', 'values-zh-rTW'):
            root = ET.parse(RES / locale / 'strings.xml').getroot()
            names = {node.attrib['name'] for node in root.findall('string')}
            self.assertIn('assistant_settings_manage', names, locale)
            self.assertIn('safe_mode_switch_assistant', names, locale)


if __name__ == '__main__':
    unittest.main()
