"""Guards against option cards and settings rows blending into the page background."""
from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[2]
MAIN = ROOT / 'app/src/main/java/me/rerere/rikkahub/ui'
THEME = MAIN / 'theme'
UI_COMP = MAIN / 'components/ui'


def _srgb_linear(c: float) -> float:
    return c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4


def _luminance(hex_color: str) -> float:
    raw = int(hex_color.lstrip('#'), 16)
    r, g, b = (raw >> 16) & 0xFF, (raw >> 8) & 0xFF, raw & 0xFF
    return 0.2126 * _srgb_linear(r / 255) + 0.7152 * _srgb_linear(g / 255) + 0.0722 * _srgb_linear(b / 255)


def _contrast(h1: str, h2: str) -> float:
    l1, l2 = sorted((_luminance(h1), _luminance(h2)), reverse=True)
    return (l1 + 0.05) / (l2 + 0.05)


class SurfaceSeparationGuardsTest(unittest.TestCase):
    def test_custom_colors_map_cards_to_card_slot_and_pages_to_page_background(self):
        source = (THEME / 'Color.kt').read_text(encoding='utf-8')
        top_bar = source.split('val topBarColors:', 1)[1].split('val pageContainerColor:', 1)[0]
        page = source.split('val pageContainerColor:', 1)[1].split('val cardColors:', 1)[0]
        card = source.split('val cardColors:', 1)[1].split('val cardColorsOnSurfaceContainer:', 1)[0]
        on_surface = source.split('val cardColorsOnSurfaceContainer:', 1)[1].split('val listItemColors:', 1)[0]
        list_item = source.split('val listItemColors:', 1)[1].split('// 浅色模式下页面背景和悬浮工具栏', 1)[0]

        self.assertIn('LocalUiSlots.current.topBar', top_bar)
        self.assertIn('LocalUiSlots.current.pageBackground', page)
        self.assertIn('LocalUiSlots.current.card', card)
        self.assertIn('LocalUiSlots.current.card', on_surface)
        self.assertNotIn('listItem', on_surface)
        self.assertIn('LocalUiSlots.current.listItem', list_item)

    def test_ui_slots_defaults_keep_cards_and_rows_on_container_ladder(self):
        source = (THEME / 'UiSlots.kt').read_text(encoding='utf-8')
        block = source.split('fun uiSlotsFrom(', 1)[1].split('val LocalUiSlots', 1)[0]
        self.assertIn('pageBackground = scheme.background', block)
        self.assertIn('card = scheme.surfaceContainerHighest', block)
        self.assertIn('listItem = scheme.surfaceContainer', block)
        self.assertNotIn('listItem = scheme.surfaceBright', block)

    def test_no_scaffold_uses_top_bar_colors_as_its_page_container(self):
        offenders = []
        page_container_count = 0
        for path in (ROOT / 'app/src/main/java').rglob('*.kt'):
            text = path.read_text(encoding='utf-8')
            if 'containerColor = CustomColors.topBarColors.containerColor' in text:
                offenders.append(str(path))
            if 'containerColor = barColors.containerColor' in text:
                offenders.append(str(path) + ' (barColors alias)')
            page_container_count += text.count('containerColor = CustomColors.pageContainerColor')
        self.assertEqual([], offenders)
        self.assertEqual(50, page_container_count)

    def test_shared_rows_and_cards_use_adaptive_border_with_matching_shape(self):
        group = (UI_COMP / 'CardGroup.kt').read_text(encoding='utf-8')
        self.assertGreaterEqual(group.count('subpageCardBorder(containerColor = colors.containerColor)'), 2)
        self.assertIn('modifier.border(border, shapes.shape)', group)
        self.assertNotIn('modifier.border(border, pressedGridCardShape', group)

        styled = (MAIN / 'style/StyledComponents.kt').read_text(encoding='utf-8')
        self.assertEqual(2, styled.count('border = border ?: subpageCardBorder(colors.containerColor)'))

        expressive = (UI_COMP / 'ExpressiveGridCard.kt').read_text(encoding='utf-8')
        border_fn = expressive.split('internal fun subpageCardBorder(', 1)[1].split('internal fun subpageCardShape(', 1)[0]
        self.assertIn('separationBorder(containerColor = containerColor)', border_fn)
        self.assertIn('border = subpageCardBorder(containerColor = listColor)', expressive)

        for relative in (
            'components/ai/ExtensionContent.kt',
            'components/ai/McpPicker.kt',
        ):
            text = (MAIN / relative).read_text(encoding='utf-8')
            self.assertNotIn('Modifier.border(border, GridCardShape)', text)
            self.assertIn('subpageCardBorder(containerColor = colors.containerColor)', text)

        # 旧设置首页与 LocalSettingsCards 分支已经移除，子页统一使用普通列表布局。
        self.assertFalse((THEME / 'SettingsCards.kt').exists())
        self.assertNotIn('LocalSettingsCards', (MAIN / 'components/ui/CardGroup.kt').read_text(encoding='utf-8'))
        self.assertNotIn('LocalSettingsCards', (MAIN / 'pages/setting/SettingsLinks.kt').read_text(encoding='utf-8'))

    def test_all_preset_schemes_separate_card_row_and_inner_controls(self):
        presets_dir = THEME / 'presets'
        preset_files = sorted(presets_dir.glob('*.kt'))
        self.assertEqual(7, len(preset_files))

        for path in preset_files:
            text = path.read_text(encoding='utf-8')
            vals = {
                key: '#' + value[2:].upper()
                for key, value in re.findall(r'private val (\w+) = Color\(0x([0-9A-Fa-f]{8})\)', text)
            }
            for mode in ('Light', 'Dark'):
                get = lambda name: vals[name + mode]
                bg = get('background')
                card = get('surfaceContainerHighest')
                row = get('surfaceContainer')
                old_row = get('surfaceBright')

                with self.subTest(preset=path.stem, mode=mode):
                    # Old mapping on background pages reused surfaceBright, identical to bg in light mode.
                    if mode == 'Light':
                        self.assertLess(_contrast(old_row, bg), 1.06)
                    # New defaults are distinct roles from page background and from row background.
                    self.assertNotEqual(card, bg)
                    self.assertNotEqual(row, bg)
                    self.assertNotEqual(card, row)
                    # Inner controls defaulting to surfaceContainerHighest keep >= 1.10 contrast with row fill.
                    self.assertGreaterEqual(_contrast(card, row), 1.10)
                    # Strong tonal separation on the card slot for most themes; weak ones are caught by border.
                    self.assertGreater(_contrast(card, bg), 1.18)

    def test_search_bars_and_provider_cards_do_not_merge_with_page_background(self):
        for relative in (
            'pages/setting/SettingProviderPage.kt',
            'pages/assistant/AssistantPage.kt',
            'pages/extensions/skills/SkillsPage.kt',
        ):
            text = (MAIN / relative).read_text(encoding='utf-8')
            self.assertNotIn('focusedContainerColor = MaterialTheme.colorScheme.surfaceBright', text)
            self.assertNotIn('unfocusedContainerColor = MaterialTheme.colorScheme.surfaceBright', text)
            self.assertIn('focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh', text)

        pref_ui = (MAIN / 'pages/setting/SettingPreferencesUIPage.kt').read_text(encoding='utf-8')
        preview = pref_ui.split('val previewColor =', 1)[1].split('MarkdownBlock(', 1)[0]
        self.assertIn('border = separationBorder(', preview)
        self.assertIn('background = MaterialTheme.colorScheme.surfaceContainer', preview)

        sidebar = (MAIN / 'pages/setting/SettingsSidebar.kt').read_text(encoding='utf-8')
        self.assertIn('        color = colors.surfaceContainer,', sidebar)
        self.assertNotIn('        color = colors.surfaceContainerLow,', sidebar)

        style = (MAIN / 'pages/setting/ProviderOpenAgwStyle.kt').read_text(encoding='utf-8')
        card = style.split('internal fun ProviderOpenAgwCard(', 1)[1].split('private fun ProviderTypeTag(', 1)[0]
        self.assertIn('border = separationBorder(containerColor = cardContainer)', card)
        # Routing rows now use CardGroup's subpage border, not a second OpenAGW surface.
        detail = (MAIN / 'pages/setting/SettingProviderDetailPage.kt').read_text(encoding='utf-8')
        routing = detail.split('val openProxyDialog =', 1)[1].split('SettingProviderQuotaQuery(', 1)[0]
        self.assertIn('CardGroup {', routing)
        self.assertNotIn('containerColor = Color.Transparent', routing)
        piano = (MAIN / 'components/ai/ProviderPianoCard.kt').read_text(encoding='utf-8')
        self.assertIn('background = LocalUiSlots.current.card', piano)
        frame = (MAIN / 'components/ai/PianoCardFrame.kt').read_text(encoding='utf-8')
        self.assertIn('border = separationBorder(containerColor = fill)', frame)


if __name__ == '__main__':
    unittest.main()
