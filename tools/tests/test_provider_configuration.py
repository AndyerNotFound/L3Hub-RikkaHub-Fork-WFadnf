"""Non-compiling UI guards for the provider detail page."""
from pathlib import Path
import unittest

SETTING = Path(__file__).resolve().parents[2] / 'app/src/main/java/me/rerere/rikkahub/ui/pages/setting'
COMPONENTS = SETTING / 'components'


class ProviderConfigurationTest(unittest.TestCase):
    def test_model_grid_and_provider_list_share_collapsible_headers(self):
        models = (SETTING / 'SettingProviderModels.kt').read_text()
        for page in [models, (SETTING / 'SettingProviderPage.kt').read_text()]:
            self.assertIn('ProviderGroupHeader(', page)
        self.assertNotIn('ModelKeyGroupStrip', models)
        self.assertIn('GridItemSpan(maxLineSpan)', models)
        self.assertIn('if (index in collapsed) return@forEachIndexed', models)
        self.assertIn('belongsToKeyGroup(', models)
        self.assertIn('belongsToAccountGroup(', models)
        self.assertIn('selectedModels = sections[targetIndex]', models)
        self.assertIn('groupKey = keyGroups.getOrNull(targetIndex)?.key', models)

    def test_protocol_options_precede_shared_connection_form(self):
        page = (COMPONENTS / 'ProviderConfigure.kt').read_text()
        positions = [page.index(token) for token in (
            'options = ProviderEditorType.entries', 'ProviderOptions(provider, onEdit)',
            'ProviderConnectionFields(provider, onEdit)', 'nameItem(provider, onEdit)',
            'setting_provider_page_api_base_url', 'setting_provider_page_api_keys_title',
            'setting_provider_page_api_path',
        )]
        self.assertEqual(sorted(positions), positions)
        self.assertEqual(page.count('setting_provider_page_api_keys_title'), 1)
        options = (COMPONENTS / 'ProviderOptions.kt').read_text()
        for token in ('sharedBounds(', 'slideInVertically(', 'slideOutVertically(',
                      'includeHistoryReasoning', 'promptCaching', 'vertexAI'):
            self.assertIn(token, options)

    def test_sheet_has_independent_masked_cards_and_explicit_confirmation(self):
        sheet = (COMPONENTS / 'ProviderApiKeysSheet.kt').read_text()
        for token in ('SheetDisplayMode.Bottom', 'SheetDetent.Large', '.imePadding()',
                      'row.id', 'PasswordVisualTransformation()', 'duplicates.isEmpty()',
                      'onDismissRequest = onDismiss', 'onEdit(provider.withKeyDrafts(rows))'):
            self.assertIn(token, sheet)
        self.assertNotIn('CardGroup(', sheet)
        self.assertNotIn('rememberSaveable(', sheet)
