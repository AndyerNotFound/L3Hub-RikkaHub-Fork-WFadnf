"""Non-compiling UI guards for the provider detail page."""
from pathlib import Path
import unittest

SETTING = Path(__file__).resolve().parents[2] / 'app/src/main/java/me/rerere/rikkahub/ui/pages/setting'
COMPONENTS = SETTING / 'components'


class ProviderConfigurationTest(unittest.TestCase):
    def test_only_current_builtins_are_restorable_and_cards_have_no_discount_badge(self):
        page = (SETTING / 'SettingProviderPage.kt').read_text()
        self.assertIn('DEFAULT_PROVIDERS.filter { it.id.toString() in settings.deletedBuiltInProviderIds }', page)
        self.assertIn('ProviderCategory.THIRD_PARTY', page)
        for card in (page, (SETTING / 'ProviderOpenAgwStyle.kt').read_text()):
            self.assertNotIn('setting_provider_page_aihubmix_discount', card)
            self.assertIn('setting_provider_page_locked', card)

    def test_media_creation_has_no_retired_relay_entry_or_presets(self):
        for path in (SETTING / 'SettingMediaPage.kt', COMPONENTS / 'MediaGenerationProviderConfigure.kt',
                     SETTING.parent / 'mediacreation/MediaCreationCommon.kt'):
            source = path.read_text()
            self.assertNotIn('MediaGenerationProviderSetting.ApiMart', source)
            self.assertIn('MediaGenerationProviderSetting.OpenRouter', source)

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
        left, right = config_wings.split('DockAction(')[1:]
        for token in ('HugeIcons.FloppyDisk', 'setting_provider_page_save', 'saveConfig(internalProvider)'):
            self.assertIn(token, center)
        self.assertIn('onEdit(draft.copyProvider(name = draft.name.trim()), avatarDraft)', page)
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
        for token in ('modelFabActions::openCatalog', 'HugeIcons.Add01', 'modelFabActions::addModel',
                      'HugeIcons.Tick01', 'modelFabActions::selectOrMove'):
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

    def test_provider_avatar_only_edits_the_base_url_draft(self):
        form = (COMPONENTS / 'ProviderConfigure.kt').read_text()
        url = form.split('label = R.string.setting_provider_page_api_base_url,', 1)[1].split('if (!vertex', 1)[0]
        self.assertIn('leadingIcon = baseUrlLeadingIcon', url)
        self.assertIn('trailingIcon = resetBaseUrlButton(provider)', url)
        self.assertEqual(form.count('leadingIcon = baseUrlLeadingIcon'), 1)
        self.assertNotIn('baseUrlLeadingIcon', (SETTING / 'SettingModelEditorPage.kt').read_text())
        page = (SETTING / 'SettingProviderDetailPage.kt').read_text()
        self.assertIn('ProviderAvatarButton(internalProvider, avatarDraft) { avatarDraft = it }', page)
        self.assertIn('edited.withProviderAvatar(newProvider.id, avatar)', page)
        self.assertIn('shareSheetState.show(provider)', page)
        self.assertIn('vm.discardUnusedProviderAvatar(it)', page)
        for path in (SETTING / 'ProviderOpenAgwStyle.kt', SETTING.parent.parent / 'components/ai/ProviderPianoCard.kt'):
            self.assertIn('ProviderAvatar(provider,', path.read_text())

    def test_protocol_options_precede_shared_connection_form(self):
        page = (COMPONENTS / 'ProviderConfigure.kt').read_text()
        positions = [page.index(token) for token in (
            'options = ProviderEditorType.entries', 'ProviderOptions(provider, onEdit)',
            'ProviderConnectionFields(provider, onEdit, baseUrlLeadingIcon)', 'nameItem(provider, onEdit)',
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
