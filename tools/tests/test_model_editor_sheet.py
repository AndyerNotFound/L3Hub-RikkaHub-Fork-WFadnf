"""Source guards for the model editor; no Android build required."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[2]
APP = ROOT / 'app/src/main/java/me/rerere/rikkahub'
SETTING = APP / 'ui/pages/setting'
EDITOR = (SETTING / 'SettingModelEditorPage.kt').read_text()
OPTIONS = (SETTING / 'components/ModelOptionCard.kt').read_text()
PICKER = (APP / 'ui/components/ai/ModelList.kt').read_text()


class ModelEditorSheetTest(unittest.TestCase):
    def test_provider_and_picker_share_full_height_editor(self):
        for source in (PICKER, (SETTING / 'SettingProviderModels.kt').read_text()):
            self.assertNotIn('Screen.ModelEditor', source)
            self.assertIn('ModelEditorSheet(', source)
        host = EDITOR.split('private enum class ModelFormTab')[0]
        self.assertIn('SaltModalSheet(', host)
        self.assertIn('SheetDisplayMode.Bottom', host)
        self.assertIn('SheetDetent.Large', host)
        self.assertIn('.imePadding()', host)
        self.assertNotIn('.padding(horizontal', host)

    def test_modalities_have_input_output_controls_and_tags(self):
        model = (ROOT / 'ai/src/main/java/me/rerere/ai/provider/Model.kt').read_text()
        enum = model.split('enum class Modality {')[1].split('}')[0]
        for name in ('TEXT', 'IMAGE', 'VIDEO', 'AUDIO'):
            self.assertIn(name + ',', enum)
            self.assertIn(f'Modality.{name} ->', OPTIONS)
            self.assertIn(f'Modality.{name} ->', PICKER)
        for direction in ('input', 'output'):
            self.assertIn(f'R.string.setting_provider_page_{direction}_modality', OPTIONS)
            self.assertIn(f'model.copy({direction}Modalities = ', OPTIONS)

    def test_basic_options_use_the_editor_window_floating_menu(self):
        self.assertIn('ModelOptionCard(', EDITOR)
        self.assertIn('allowOcr = parentProvider.supportsOcrModels()', EDITOR)
        self.assertNotIn('ConnectedChoiceButtons(', EDITOR + OPTIONS)
        self.assertNotIn('ConnectedMultiChoiceButtons(', EDITOR + OPTIONS)
        self.assertIn('Role.DropdownList', OPTIONS)
        self.assertIn('AnchoredActionMenu(', OPTIONS)
        self.assertIn('ActionMenuItemShapes', OPTIONS)
        self.assertIn('R.string.setting_provider_page_model_type', OPTIONS)
        self.assertIn('R.string.setting_provider_page_abilities', OPTIONS)
        form = EDITOR.split('private fun ModelSettingsForm(', 1)[1].split('private fun ModelSettingsPagerForm(', 1)[0]
        self.assertLess(form.index('ModelEditorMenuHost('), form.index('ModelSettingsPagerForm('))
        host = EDITOR.split('fun ModelEditorMenuHost(', 1)[1]
        self.assertIn('rememberActionMenuHost()', host)
        self.assertIn('LocalActionMenuHost provides host', host)
        self.assertLess(host.index('actionMenuBackdrop(host)'), host.index('ActionMenuOverlay(host)'))

    def test_rule_exit_is_keyed_separately_from_draft_removal(self):
        source = (SETTING / 'components/PriceRuleSettings.kt').read_text()
        self.assertIn('key(modelKey, row.id)', source)
        self.assertIn('MotionSlideReveal(visible = entered && live != null)', source)
        self.assertIn('onRulesChange(rules.removedAt(live.index))', source)
        self.assertIn('onDispose { rows.remove(row) }', source)
