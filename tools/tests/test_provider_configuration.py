"""Non-compiling UI guards for the provider detail page."""
from pathlib import Path
import unittest

SETTING = Path(__file__).resolve().parents[2] / 'app/src/main/java/me/rerere/rikkahub/ui/pages/setting'
COMPONENTS = SETTING / 'components'


class ProviderConfigurationTest(unittest.TestCase):
    def test_detail_owns_the_config_fab_even_when_the_pager_disposes_the_form(self):
        page = (SETTING / 'SettingProviderDetailPage.kt').read_text()
        detail, form = page.split('private fun SettingProviderConfigPage(', 1)
        self.assertEqual(page.count('ProvidePageDock('), 1)
        fab = detail.split('ProvidePageDock(', 1)[1].split('Scaffold(', 1)[0]
        self.assertLess(detail.index('ProvidePageDock('), detail.index('HorizontalPager('))
        self.assertIn('visible = (configTab || modelsTab) && !WindowInsets.isImeVisible', fab)
        self.assertNotIn('ProvidePageDock(', form)
        self.assertNotIn('HorizontalFloatingToolbar(', page)
        self.assertIn('.imePadding()', form)

    def test_config_fab_saves_the_draft_and_opens_the_existing_sheet_and_confirmation(self):
        page = (SETTING / 'SettingProviderDetailPage.kt').read_text()
        fab = page.split('ProvidePageDock(', 1)[1].split('Scaffold(', 1)[0]
        center = fab.split('sides = when {', 1)[0]
        config_wings = fab.split('configTab -> listOf(', 1)[1].split('modelsTab -> listOf(', 1)[0]
        left, right = config_wings.split('AppFabWheelItem(')[1:]
        for token in ('HugeIcons.FloppyDisk', 'setting_provider_page_save', 'saveConfig(internalProvider)'):
            self.assertIn(token, center)
        self.assertIn('onEdit(draft.copyProvider(name = draft.name.trim()))', page)
        self.assertIn('setting_provider_page_save_success', page)
        for token in ('HugeIcons.Connect', 'setting_provider_page_test_connection',
                      'SpectrumColors.first()', 'showTestSheet = true'):
            self.assertIn(token, left)
        for token in ('HugeIcons.Delete01', 'R.string.delete', 'SpectrumColors.last()', 'showDeleteDialog = true'):
            self.assertIn(token, right)
        self.assertNotIn('onDelete()', fab)
        sheet = page.split('ProviderConnectionTestSheet(', 1)[1].split('if (showDeleteDialog)', 1)[0]
        self.assertIn('visible = showTestSheet', sheet)
        self.assertIn('internalProvider = internalProvider', sheet)
        dialog = page.split('if (showDeleteDialog)', 1)[1].split('private fun SettingProviderConfigPage(', 1)[0]
        dismiss, confirm = dialog.split('confirmButton =', 1)
        self.assertIn('AnimatedAlertDialog(', dismiss)
        self.assertIn('R.string.confirm_delete', dismiss)
        self.assertNotIn('onDelete()', dismiss)
        self.assertIn('onDelete()', confirm)

    def test_model_page_uses_single_host_fab_and_bulk_moves_selected_ids(self):
        detail = (SETTING / 'SettingProviderDetailPage.kt').read_text()
        page = (SETTING / 'SettingProviderModels.kt').read_text()
        card = (SETTING / 'SettingProviderModelCard.kt').read_text()
        fab = detail.split('ProvidePageDock(', 1)[1].split('Scaffold(', 1)[0]
        self.assertIn('visible = (configTab || modelsTab) && !WindowInsets.isImeVisible', fab)
        self.assertIn('if (modelsTab) R.string.setting_provider_page_avaliable_models', fab)
        for token in ('modelFabActions[IP]openCatalog', 'HugeIcons.Add01', 'modelFabActions[IP]Model',
                      'HugeIcons.Tick01', 'modelFabActions[IP]selectOrMove'):
            self.assertIn(token, fab)
        self.assertNotIn('HorizontalFloatingToolbar(', page)
        self.assertIn('selectionMode = selectionMode', page)
        self.assertIn('selected = item.id in selectedModelIds', page)
        self.assertIn('moveModelsToGroup(', page)
        self.assertIn('model.copy(apiKeys = listOfNotNull(apiKey), accountIds = listOfNotNull(accountId))', page)
        self.assertIn('Checkbox(checked = selected', card)
        self.assertIn('if (selectionMode) Modifier else longPressReorder(isDragging)', page)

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
        self.assertIn('apiKeys = listOfNotNull(keyGroups.getOrNull(targetIndex)?.key)', models)
        self.assertIn('accountIds = listOfNotNull(accountGroups.getOrNull(targetIndex)?.key?.let { Uuid.parse(it) })', models)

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
