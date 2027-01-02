"""Guards for the OpenAGW provider card style, its switch and container transform."""
from pathlib import Path
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
SETTING = ROOT / 'app/src/main/java/me/rerere/rikkahub/ui/pages/setting'
STYLE = SETTING / 'ProviderOpenAgwStyle.kt'
PAGE = SETTING / 'SettingProviderPage.kt'
DETAIL = SETTING / 'SettingProviderDetailPage.kt'
OPENAGW_UI_SOURCES = (
    'app/src/main/java/me/rerere/rikkahub/ui/pages/setting/ProviderOpenAgwStyle.kt',
    'app/src/main/java/me/rerere/rikkahub/ui/pages/setting/SettingsSidebar.kt',
    'app/src/main/java/me/rerere/rikkahub/ui/pages/setting/SettingsSidebarLogic.kt',
    'app/src/main/java/me/rerere/rikkahub/ui/pages/home/ProfileOpenAgwCards.kt',
    'app/src/main/java/me/rerere/rikkahub/ui/pages/home/ProfilePage.kt',
    'app/src/main/java/me/rerere/rikkahub/ui/pages/stats/StatsChartCards.kt',
    'app/src/main/java/me/rerere/rikkahub/ui/pages/stats/StatsMetricCards.kt',
    'app/src/main/java/me/rerere/rikkahub/ui/pages/stats/StatsFormats.kt',
    'app/src/main/java/me/rerere/rikkahub/ui/pages/stats/StatsPage.kt',
)


def _emoji_chars(text: str) -> list[str]:
    """Emoji presentation blocks plus text-default dingbats/misc symbols; no third-party deps."""
    found: list[str] = []
    for ch in text:
        cp = ord(ch)
        if (
            0x1F000 <= cp <= 0x1FAFF
            or 0x2600 <= cp <= 0x27BF
            or 0x2B00 <= cp <= 0x2BFF
            or cp in (0xFE0F, 0x200D, 0x20E3)
        ) and ch not in found:
            found.append(ch)
    return found


class ProviderOpenAgwStyleTest(unittest.TestCase):
    def test_style_switch_persists_and_uses_material3_switch(self):
        style = STYLE.read_text(encoding='utf-8')
        page = PAGE.read_text(encoding='utf-8')
        self.assertIn('PROVIDER_OPENAGW_STYLE_KEY', style)
        self.assertIn('androidx.compose.material3.Switch', style)
        self.assertIn('androidx.compose.material3.Surface', style)
        self.assertIn('ProviderStyleSwitchRow(', page)
        self.assertIn('rememberSharedPreferenceBoolean(PROVIDER_OPENAGW_STYLE_KEY, defaultValue = false)', page)
        self.assertIn('onDetailedChange = { detailedStylePref.value = it }', page)

    def test_switching_style_uses_material3_container_transform(self):
        style = STYLE.read_text(encoding='utf-8')
        transition = style.split('internal fun AnimatedProviderCard(', 1)[1].split('internal fun ProviderOpenAgwCard(', 1)[0]
        for token in (
            'SharedTransitionLayout(',
            'AnimatedContent(',
            'targetState = detailed',
            'Modifier.sharedBounds(',
            'rememberSharedContentState(transitionKey)',
            'this@AnimatedContent',
            'BoundsTransform { _, _ -> spatial }',
            'clipInOverlayDuringTransition = OverlayClip(',
            'if (!LocalAnimationsEnabled.current)',
            'rememberSpatialSpec<Rect>()',
            'rememberEffectsSpec<Float>()',
        ):
            self.assertIn(token, transition)
        self.assertNotIn('tween(', transition)
        self.assertNotIn('spring(', transition)

    def test_compact_piano_card_stays_default_and_detailed_keeps_piano_stripes(self):
        page = PAGE.read_text(encoding='utf-8')
        item = page.split('private fun ProviderItem(', 1)[1]
        self.assertIn('AnimatedProviderCard(', item)
        self.assertIn('compact = {', item)
        self.assertIn('ProviderPianoCard(', item)
        self.assertIn('ItemActionMenu(', item)
        self.assertIn('detailedContent = {', item)
        self.assertIn('ProviderOpenAgwCard(', item)
        self.assertIn('val canReorder = searchQuery.isBlank() && activeCategory == null', page)
        self.assertIn('if (!canReorder) return@rememberReorderableLazyListState', page)
        self.assertIn('longPressReorder(isDragging, enabled = canReorder)', page)
        self.assertIn('ProviderGroupHeader(', page)

        style = STYLE.read_text(encoding='utf-8')
        card = style.split('internal fun ProviderOpenAgwCard(', 1)[1].split('private fun ProviderTypeTag(', 1)[0]
        self.assertIn('modelBandFraction(', card)
        self.assertIn('.drawBehind {', card)
        self.assertIn('PianoTone.GREEN.color', card)
        self.assertIn('separationBorder(containerColor = cardContainer)', card)
        self.assertIn('HorizontalDivider(', card)
        self.assertIn('ProviderQuotaText(', card)
        self.assertIn('JetbrainsMono', card)
        for token in ('onToggleEnabled', 'onTest', 'onDelete'):
            self.assertIn(token, card)

    def test_list_actions_and_connection_sheet_are_wired(self):
        page = PAGE.read_text(encoding='utf-8')
        self.assertIn('current.copyProvider(enabled = enabled)', page)
        self.assertIn('ProviderConnectionTestSheet(', page)
        self.assertIn('visible = testSheetVisible', page)
        self.assertIn('onDismissRequest = { testSheetVisible = false }', page)
        self.assertIn('deleteTarget = entry.provider', page)
        self.assertIn('RikkaConfirmDialog(', page)

    def test_detail_uses_one_standard_group_and_proxy_card_for_both_list_styles(self):
        detail = DETAIL.read_text(encoding='utf-8')
        form = detail.split('private fun SettingProviderConfigPage(', 1)[1]
        routing = form.split('ProviderConfigure(', 1)[1].split('SettingProviderQuotaQuery(', 1)[0]
        self.assertNotIn('PROVIDER_OPENAGW_STYLE_KEY', form)
        self.assertNotIn('ProviderOpenAgwSectionCard(', routing)
        self.assertEqual(1, routing.count('CardGroup {'))
        card = routing.split('CardGroup {', 1)[1]
        self.assertEqual(2, card.count('item('))
        self.assertIn('onClick = { showGroupDialog = true }', card)
        self.assertIn('onClick = openProxyDialog', card)
        self.assertEqual(1, routing.count('group ?: stringResource(R.string.setting_provider_group_none)'))
        self.assertIn('proxyUrl ?: stringResource(R.string.setting_provider_proxy_desc_short)', card)
        self.assertNotIn('ProvideDock(', form)

    def test_strings_exist_in_all_locales_and_xml_is_valid(self):
        keys = {
            'setting_provider_openagw_style',
            'setting_provider_openagw_style_desc',
            'setting_provider_card_no_models',
            'setting_provider_group_title',
            'setting_provider_proxy_title',
        }
        for folder in ('values', 'values-zh', 'values-zh-rTW'):
            path = ROOT / 'app/src/main/res' / folder / 'strings.xml'
            names = {node.attrib['name'] for node in ET.parse(path).getroot().findall('string')}
            self.assertTrue(keys.issubset(names), f'{folder} missing {keys - names}')

    def test_openagw_ui_sources_do_not_embed_emoji(self):
        for relative in OPENAGW_UI_SOURCES:
            path = ROOT / relative
            source = path.read_text(encoding='utf-8')
            offenders = _emoji_chars(source)
            codes = ', '.join(f'U+{ord(c):04X}' for c in offenders)
            self.assertEqual([], offenders, f'{relative} contains emoji characters: {codes}')

        style = STYLE.read_text(encoding='utf-8')
        card = style.split('internal fun ProviderOpenAgwCard(', 1)[1].split('private fun ProviderTypeTag(', 1)[0]
        self.assertIn('label = "Responses"', card)


if __name__ == '__main__':
    unittest.main()
