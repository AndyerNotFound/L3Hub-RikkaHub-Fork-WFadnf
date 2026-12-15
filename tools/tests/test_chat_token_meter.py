"""Non-compiling guards for separate input/output token meters.

These source checks complement Kotlin data tests; they do not replace Android
compilation, lint, or on-device layout verification in an approved toolchain.
"""
from pathlib import Path
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
APP = ROOT / "app/src/main/java/me/rerere/rikkahub"
AI = APP / "ui/components/ai"
RES = ROOT / "app/src/main/res"


class ChatTokenMeterTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.source = (AI / "ContextUsageMeter.kt").read_text(encoding="utf-8")
        cls.bar = cls.source.split("\nfun ContextUsageMeter(", 1)[1].split(
            "\n@Composable", 1
        )[0]

    def test_tracks_keep_independent_checkpoint_aware_limits(self):
        self.assertEqual(self.bar.count('ContextMeterRow('), 2)
        self.assertIn('usage?.promptTokens ?: 0', self.bar)
        self.assertIn('usage?.completionTokens ?: 0', self.bar)
        self.assertIn('maxOutputTokens.takeIf { it > 0 } ?: DEFAULT_MAX_OUTPUT_TOKENS', self.bar)
        self.assertIn('isContextLimitReached(usage?.promptTokens, maxTokens)', self.bar)
        self.assertIn('R.string.chat_page_context_limit_reached', self.bar)
        self.assertIn('contextUsageFraction(used, limit)', self.source)
        self.assertIn('contentDescription = description', self.source)
        self.assertIn('$label, $used / $limit · $percent', self.source)

    def test_single_linear_meter_replaces_swipe_and_legacy_ring(self):
        self.assertNotIn('ContextUsageRing', self.source)
        self.assertNotIn('draggable(', self.source)
        self.assertIn('WaveProgressBar(', self.source)
        self.assertIn('80.dp * overlap', self.source)
        self.assertEqual(self.bar.count('speedIndicator()'), 1)
        page = (APP / 'ui/pages/chat/ChatPage.kt').read_text()
        self.assertEqual(page.count('ContextUsageMeter('), 1)
        self.assertIn('display.contextMeterStyle != ContextMeterStyle.OFF', page)
        self.assertIn('state.conversationState.value.lastContextUsage()', page)
        self.assertIn('usage = contextUsage,', page)
        self.assertIn('val contextTokens = contextUsage?.promptTokens', page)
        self.assertIn('maxOutputTokens = state.currentChatModel?.maxOutputTokens', page)
        self.assertIn('maxTokens = meterLimit,', page)
        self.assertNotIn('ContextMeterSwitcher', (AI / 'ChatInput.kt').read_text())

    def test_placement_uses_last_message_and_editor_bounds(self):
        listing = (APP / 'ui/pages/chat/ChatList.kt').read_text()
        self.assertRegex(listing, r'if \(index == lastMessageIndex\) \{\s*usageAnchors\?\.MessageSlot\(node.currentMessage, onShowConversationUsage\)')
        self.assertIn('usageAnchors?.DockSlot(t)', (AI / 'ChatInputContainer.kt').read_text())
        anchor = (APP / 'ui/pages/chat/UsageAnchors.kt').read_text()
        self.assertIn('message?.owner === owner', anchor)
        self.assertIn('messageY >= dockY', anchor)
        self.assertNotIn('animateFloatAsState', anchor)

    def test_meter_handoff_keeps_one_interactive_surface(self):
        anchor = (APP / 'ui/pages/chat/UsageAnchors.kt').read_text()
        self.assertIn('if (pinned) meter.value(1f - progress, null)', anchor)
        self.assertRegex(anchor, r'if \(pinned\) \{[^}]*Spacer\(Modifier.height\(MeterHeight\)\)\s*\} else \{\s*meter.value\(0f, latest\)')
        self.assertIn('sharedInteraction = true', self.bar)
        self.assertNotIn('usageAnchors.Overlay', (APP / 'ui/pages/chat/ChatPage.kt').read_text())

    def test_output_default_and_model_setting_preserve_input_settings(self):
        model = (ROOT / "ai/src/main/java/me/rerere/ai/provider/Model.kt").read_text(
            encoding="utf-8"
        )
        self.assertIn("const val DEFAULT_MAX_OUTPUT_TOKENS = 65_536", model)
        self.assertIn("val maxOutputTokens: Int = DEFAULT_MAX_OUTPUT_TOKENS,", model)
        editor = (APP / "ui/pages/setting/SettingModelEditorPage.kt").read_text(
            encoding="utf-8"
        )
        settings = editor.split("\nprivate fun ModelContextMaxSettings(", 1)[1].split(
            "\n@Composable", 1
        )[0]
        self.assertIn("val outputDraft = rememberNumberDraft(outputMax)", settings)
        output_field = settings.split("draft = outputDraft,", 1)[1].split(
            "resetOnFocusLost = true,", 1
        )[0]
        self.assertIn("model.copy(maxOutputTokens = value ?: DEFAULT_MAX_OUTPUT_TOKENS)", output_field)
        self.assertIn("accepts = { it > 0 },", output_field)
        self.assertIn("commitEmpty = true,", output_field)
        self.assertNotIn("maxContextTokens =", output_field)
        self.assertNotIn("contextThresholdsAuto =", output_field)

    def test_input_output_labels_are_exact_and_output_help_is_localized(self):
        default = ET.parse(RES / "values/strings.xml").getroot()
        values = {entry.get("name"): entry for entry in default}
        for key, expected in (
            ("chat_page_context_meter_input", "Input"),
            ("chat_page_context_meter_output", "Output"),
        ):
            with self.subTest(label=expected):
                self.assertEqual(expected, values[key].text)
                self.assertEqual("false", values[key].get("translatable"))
        for locale in ("values", "values-zh", "values-zh-rTW"):
            with self.subTest(locale=locale):
                entries = {
                    entry.get("name"): entry.text
                    for entry in ET.parse(RES / locale / "strings.xml").getroot()
                }
                self.assertIn("Output", entries["setting_provider_page_output_max"])
                self.assertIn("65536", entries["setting_provider_page_output_max_hint"])

    def test_runtime_tests_cover_fab_clearance_and_independent_percentages(self):
        tests = ROOT / "app/src/test/java/me/rerere/rikkahub/ui/components"
        source = (tests / "ai/ContextUsageMeterTest.kt").read_text(encoding="utf-8")
        for case in (
            "bar places input and output on two lines",
            "docked bars leave both numbers outside the FAB at narrow phone width",
            "custom output limit changes output percentage without changing input",
            "clicking the meter opens usage once",
            "missing usage shows two empty bars",
        ):
            self.assertIn(case, source)
        self.assertIn("assertTrue(output.top > input.top)", source)
        self.assertIn("assertTrue(input.right <= 240.dp && output.right <= 240.dp)", source)
        entrypoint = (tests / "message/ChatMessageNerdLineTest.kt").read_text(encoding="utf-8")
        self.assertIn("usage = message.usage,", entrypoint)
        self.assertNotIn("tokens = 120,", entrypoint)

    def test_output_reference_does_not_become_a_generation_or_compression_limit(self):
        for relative in (
            "data/ai/ChatRequestFactory.kt",
            "service/SessionLimits.kt",
            "service/ConversationCompressor.kt",
        ):
            with self.subTest(path=relative):
                self.assertNotIn("maxOutputTokens", (APP / relative).read_text(encoding="utf-8"))


if __name__ == "__main__":
    unittest.main()
