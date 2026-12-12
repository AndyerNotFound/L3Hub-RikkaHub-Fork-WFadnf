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
            [("OpenAI", "OpenAI"), ("Response", "OpenAI"), ("Google", "Google"), ("Claude", "Claude")],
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
            "ConnectedChoiceLabel(text = type.displayName, selected = selected)",
        ):
            self.assertIn(wiring, source)
        self.assertNotIn("checked = provider.useResponseApi", source)
        self.assertNotIn("R.string.setting_provider_page_response_api)", source)
        self.assertIn("type == ProviderEditorType.RESPONSE &&", source)
        self.assertIn("converted.baseUrl.toHttpUrlOrNull()?.host != OPENAI_OFFICIAL_HOST", source)
        self.assertIn("toaster.show(message = responseApiWarning, type = ToastType.Warning)", source)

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
