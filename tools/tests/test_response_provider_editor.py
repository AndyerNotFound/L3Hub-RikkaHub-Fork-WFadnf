"""Non-compiling guards for the Response editor entry and unchanged storage contract."""
from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[2]
APP = ROOT / "app/src/main/java/me/rerere/rikkahub"
COMPONENTS = APP / "ui/pages/setting/components"


class ResponseProviderEditorTest(unittest.TestCase):
    def test_response_is_an_editor_protocol_using_the_existing_openai_setting(self):
        source = (COMPONENTS / "ProviderEditorType.kt").read_text()
        entries = re.findall(r'^\s+\w+\("([^"]+)", ProviderSetting\.(\w+)::class\)', source, re.M)
        self.assertEqual(
            [("OpenAI", "OpenAI"), ("Responses", "OpenAI"), ("Google", "Google"), ("Claude", "Claude")],
            entries,
        )
        self.assertIn("if (useResponseApi) ProviderEditorType.RESPONSE else ProviderEditorType.OPENAI", source)
        self.assertIn("if (editorType == type) return this", source)
        self.assertIn("convertTo(type.providerClass)", source)
        self.assertIn("converted.copy(useResponseApi = type == ProviderEditorType.RESPONSE)", source)

    def test_editor_selects_protocol_instead_of_exposing_the_old_switch(self):
        source = (COMPONENTS / "ProviderConfigure.kt").read_text()
        for wiring in (
            "if (allowTypeSwitch) provider as? ProviderSetting.ApiKey else null",
            "options = ProviderEditorType.entries",
            "selected = typeSwitchable.editorType",
            "typeSwitchable.withEditorType(type)",
            "providerTypeItem(",
        ):
            self.assertIn(wiring, source)
        self.assertNotIn("ConnectedChoiceButtons(", source)
        self.assertNotIn("checked = provider.useResponseApi", source)
        self.assertNotIn("R.string.setting_provider_page_response_api)", source)
        self.assertIn("type == ProviderEditorType.RESPONSE &&", source)
        self.assertIn("converted.baseUrl.toHttpUrlOrNull()?.host != OPENAI_OFFICIAL_HOST", source)
        self.assertIn("toaster.show(message = responseApiWarning, type = ToastType.Warning)", source)

    def test_type_row_and_floating_menu_show_the_same_protocol_icons(self):
        source = (COMPONENTS / "ProviderTypeMenu.kt").read_text()
        row, menu = source.split("private fun ProviderTypeMenu(", 1)
        self.assertIn("onClick = { onExpandedChange(true) }", row)
        self.assertIn("ProviderTypeIcon(selected)", row)
        self.assertIn("Text(selected.displayName)", row)
        self.assertIn("AnchoredActionMenu(", menu)
        self.assertIn("ProviderTypeIcon(type)", menu)
        self.assertIn("Text(type.displayName)", menu)
        self.assertIn("val isSelected = type == selected", menu)
        self.assertIn("HugeIcons.Tick01", menu)
        self.assertIn("runAfterDismiss { if (!isSelected) onSelect(type) }", menu)

    def test_model_override_sheet_hosts_the_menu_above_its_own_form(self):
        source = (COMPONENTS.parent / "SettingModelEditorPage.kt").read_text()
        override = source.split("private fun ProviderOverrideSettings(", 1)[1]
        sheet, host = override.split("private fun ProviderOverrideSheetContent(", 1)
        self.assertLess(sheet.index("SaltModalSheet("), sheet.index("ProviderOverrideSheetContent {"))
        self.assertLess(sheet.index("ProviderOverrideSheetContent {"), sheet.index("ProviderConfigure("))
        self.assertIn("allowTypeSwitch = true", sheet)
        self.assertIn("onEdit = { internalProvider = it }", sheet)
        self.assertIn("onUpdateProviderOverride(internalProvider.copyProvider(", sheet)
        self.assertIn("val host = rememberActionMenuHost()", host)
        self.assertIn("LocalActionMenuHost provides host", host)
        self.assertLess(host.index("actionMenuBackdrop(host)"), host.index("ActionMenuOverlay(host)"))
        self.assertNotIn("verticalScroll(", host)

    def test_model_override_summary_uses_protocol_independently_of_custom_name(self):
        source = (COMPONENTS.parent / "SettingModelEditorPage.kt").read_text()
        summary = source.split("if (providerOverride is ProviderSetting.ApiKey)", 1)[1].split("} else", 1)[0]
        self.assertIn("val type = providerOverride.editorType", summary)
        self.assertIn("ProviderTypeIcon(type, contentDescription = type.displayName)", summary)
        self.assertNotIn("providerOverride.name", summary)
        self.assertIn("${providerOverride.name}", source)

    def test_type_icons_use_bundled_assets_without_a_backplate(self):
        source = (COMPONENTS / "ProviderTypeMenu.kt").read_text()
        icon = source.split("fun ProviderTypeIcon(", 1)[1]
        assets = dict(re.findall(r'ProviderEditorType\.(\w+) -> "([^"]+\.svg)"', icon))
        self.assertEqual({
            "OPENAI": "openai.svg", "RESPONSE": "openai.svg",
            "CLAUDE": "claude-color.svg", "GOOGLE": "google-color.svg",
        }, assets)
        for name in set(assets.values()):
            self.assertTrue((ROOT / "app/src/main/assets/icons" / name).is_file(), name)
        self.assertIn("colors.inverseOnSurface", icon.split("ProviderEditorType.RESPONSE ->", 1)[1])
        self.assertIn("stroke: $ink", icon)
        self.assertNotIn(".background(", icon)
        self.assertNotIn("Surface(", icon)

    def test_protocol_still_selects_and_edits_its_own_path(self):
        source = (COMPONENTS / "ProviderConfigure.kt").read_text()
        self.assertIn("value = if (provider.useResponseApi) provider.responsesPath else provider.chatCompletionsPath", source)
        self.assertRegex(
            source,
            r"if \(provider.useResponseApi\)\s*\{\s*provider.copy\(responsesPath = it.trim\(\)\)"
            r"\s*\} else \{\s*provider.copy\(chatCompletionsPath = it.trim\(\)\)",
        )

    def test_new_provider_list_does_not_gain_response(self):
        source = (APP / "ui/pages/setting/SettingProviderPage.kt").read_text()
        add_button = source.split("private fun AddButton(", 1)[1]
        templates = add_button.split("buildList<ProviderSetting> {", 1)[1].split("}", 1)[0]
        self.assertEqual(
            ["OpenAI", "Google", "Claude", "ChatGPT", "Grok", "DeepSeekAccount"],
            re.findall(r"add\(ProviderSetting\.(\w+)\(\)\)", templates),
        )
        self.assertNotIn("ProviderEditorType", add_button)
        self.assertNotIn("useResponseApi = true", templates)

    def test_storage_and_request_dispatch_keep_the_legacy_flag(self):
        provider_root = ROOT / "ai/src/main/java/me/rerere/ai/provider"
        settings = (provider_root / "ProviderSetting.kt").read_text()
        self.assertRegex(settings, r'@SerialName\("openai"\)\s+data class OpenAI\(')
        self.assertIn("var useResponseApi: Boolean = false", settings)
        self.assertNotIn('@SerialName("response")', settings)
        provider = (provider_root / "providers/openai/OpenAIProvider.kt").read_text()
        self.assertEqual(2, provider.count("else if (providerSetting.useResponseApi)"))


if __name__ == "__main__":
    unittest.main()
