"""Non-compiling guards for model attribute colors and provider inheritance."""
from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[2]
APP = ROOT / "app/src/main/java/me/rerere/rikkahub"
AI_UI = APP / "ui/components/ai"
SETTING = APP / "ui/pages/setting"
MAPPING = (AI_UI / "ModelPiano.kt").read_text()
CARD = (AI_UI / "ModelPianoCard.kt").read_text()


class ModelPianoTest(unittest.TestCase):
    def test_provider_settings_and_filters_share_compact_layout(self):
        panel = (AI_UI / "ModelFilterPanel.kt").read_text()
        settings = (SETTING / "SettingProviderPage.kt").read_text()
        frame = (AI_UI / "PianoCardFrame.kt").read_text()
        for source in (panel, settings):
            self.assertIn("ProviderPianoCard(", source)
        self.assertIn("GridCells.Adaptive(", panel)
        self.assertIn("onLongClick = { onOpenProvider(provider) }", panel)
        self.assertIn("selected = provider.id in filters.providers", panel)
        self.assertIn(".heightIn(min = 56.dp)", frame)
        self.assertIn("Modifier.size(32.dp)", frame)
        self.assertIn(".drawBehind(drawAttributes)", frame)
        self.assertNotIn("provider.shortDescription()", settings)
        self.assertIn("setting_provider_page_locked", settings)

    def test_compact_card_keeps_single_line_title_and_action_area(self):
        title = CARD.split("text = title.ifBlank", 1)[1].split("if (detail.isNotEmpty())", 1)[0]
        self.assertIn("maxLines = 1,", title)
        self.assertNotIn("minLines = 2", title)
        self.assertIn("overflow = TextOverflow.Ellipsis", title)
        self.assertIn(".heightIn(min = 56.dp)", CARD)
        self.assertLess(CARD.index("AutoAIIcon("), CARD.index("Column(Modifier.weight(1f)"))
        self.assertLess(CARD.index("text = detail"), CARD.index("content = tail"))

    def test_wider_borderless_keys_share_space_with_actions(self):
        self.assertIn("val keyWidth = 4.dp", CARD)
        self.assertIn("width.coerceAtMost(32f)", CARD)
        self.assertNotIn("Stroke(", CARD)
        self.assertIn(".widthIn(min = inset + 4.dp)", CARD)
        self.assertNotIn("end = inset", CARD)

    def test_every_modality_has_a_color_and_accessibility_label(self):
        model = (ROOT / "ai/src/main/java/me/rerere/ai/provider/Model.kt").read_text()
        enum = model.split("enum class Modality {", 1)[1].split("}", 1)[0]
        modalities = set(re.findall(r"^\s+(\w+),", enum, re.M))
        mappings = {
            name: (tone, label)
            for name, tone, label in re.findall(
                r"Modality\.(\w+)\s*->\s*PianoKey\(PianoTone\.(\w+),\s*R.string\.(\w+)\)",
                MAPPING,
            )
        }
        self.assertEqual(modalities, set(mappings))
        self.assertEqual(
            {
                "TEXT": ("WHITE", "setting_provider_page_text"),
                "IMAGE": ("BLUE", "setting_provider_page_image"),
                "VIDEO": ("GREEN", "video"),
                "AUDIO": ("ORANGE", "audio"),
            },
            mappings,
        )

    def test_input_and_output_share_stable_deduplicated_mapping(self):
        self.assertIn("Modality.entries.filter { it in this }.map", MAPPING)
        self.assertIn("inputModalities.keys()", MAPPING)
        self.assertIn("outputModalities.keys()", MAPPING)

    def test_model_override_wins_over_inherited_protocol(self):
        self.assertIn("parentProvider: ProviderSetting? = null", MAPPING)
        self.assertIn("when (val provider = providerOverwrite ?: parentProvider)", MAPPING)
        self.assertIn("if (provider.useResponseApi) PianoTone.BLUE else PianoTone.WHITE", MAPPING)
        self.assertIn("is ProviderSetting.Account, null -> null", MAPPING)

    def test_provider_changes_invalidate_card_colors_and_description(self):
        self.assertIn("provider: ProviderSetting? = null", CARD)
        self.assertIn("val effectiveProvider = model.providerOverwrite ?: provider", CARD)
        self.assertIn(
            "remember(model, effectiveProvider) { model.pianoGroups(effectiveProvider) }", CARD
        )
        self.assertIn("pianoDescription(effectiveProvider, groups)", CARD)
        description = CARD.split("private fun pianoDescription(", 1)[1]
        self.assertIn("provider: ProviderSetting?", description)
        self.assertNotIn("model.providerOverwrite", description)

    def test_settings_and_chat_cards_receive_the_parent_provider(self):
        picker = (AI_UI / "ModelList.kt").read_text()
        self.assertIn(
            "ModelPianoCard(\n        model = model,\n        provider = providerSetting,", picker
        )
        wrapper = (SETTING / "SettingProviderModelCard.kt").read_text()
        self.assertIn("provider: ProviderSetting,", wrapper)
        self.assertIn("ModelPianoCard(\n        model = model,\n        provider = provider,", wrapper)
        settings = (SETTING / "SettingProviderModels.kt").read_text()
        call = settings.split("ModelCard(", 1)[1].split("onDelete =", 1)[0]
        self.assertIn("provider = providerSetting,", call)

    def test_remote_model_cards_receive_the_parent_provider(self):
        source = (SETTING / "SettingProviderModels.kt").read_text()
        call = source.split("ModelPicker(", 1)[1].split("onModelSelected =", 1)[0]
        self.assertIn("provider = providerSetting,", call)
        picker = source.split("private fun ModelPicker(", 1)[1]
        self.assertIn("provider: ProviderSetting,", picker.split(") {", 1)[0])
        card = picker.split("ModelPianoCard(", 1)[1].split("FilledTonalIconToggleButton(", 1)[0]
        self.assertIn("provider = provider,", card)

    def test_behavioral_tests_cover_changes_not_just_initial_colors(self):
        tests = (
            ROOT / "app/src/test/java/me/rerere/rikkahub/ui/components/ai/ModelPianoTest.kt"
        ).read_text()
        for case in (
            "inheritedProviderColorsDistinguishProtocols",
            "inheritedProtocolChangesUpdateAnUnchangedModel",
            "modelOverrideWinsOverParentProvider",
            "accountProvidersDoNotInventAnApiProtocol",
            "everyModalityHasAnInputAndOutputKey",
            "modalityOrderAndColorsIgnoreDuplicates",
            "removingAModalityRemovesOnlyItsOwnKeys",
            "changingModelTypeAndAbilitiesUpdatesKeys",
        ):
            self.assertIn("fun " + case + "()", tests)


if __name__ == "__main__":
    unittest.main()
