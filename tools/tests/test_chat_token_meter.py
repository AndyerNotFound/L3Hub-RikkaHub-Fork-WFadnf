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
        cls.ring = cls.source.split("\nfun ContextUsageRing(", 1)[1].split(
            "\n@Composable", 1
        )[0]
        cls.switcher = cls.source.split("\nfun ContextMeterSwitcher(", 1)[1]

    def test_bar_stacks_two_rows_with_separate_counts_and_limits(self):
        column = self.bar.split("        Column(", 1)[1].split("if (limitReached)", 1)[0]
        self.assertEqual(2, column.count("ContextMeterRow("))
        self.assertIn("R.string.chat_page_context_meter_input", column)
        self.assertIn("used = (usage?.promptTokens ?: 0).coerceAtLeast(0),", column)
        self.assertIn("limit = maxTokens,", column)
        self.assertIn("R.string.chat_page_context_meter_output", column)
        self.assertIn("used = (usage?.completionTokens ?: 0).coerceAtLeast(0),", column)
        self.assertIn("limit = maxOutputTokens,", column)
        self.assertEqual(1, self.bar.count("speedIndicator?.invoke()"))

    def test_ring_places_input_and_output_in_the_same_row_not_stacked(self):
        row = self.ring.split("        Row(", 1)[1].split("if (limitReached)", 1)[0]
        self.assertEqual(2, row.count("TokenUsageRingStat("))
        self.assertEqual(2, row.count("modifier = Modifier.weight(1f),"))
        self.assertNotIn("Column(", row)
        self.assertIn("R.string.chat_page_context_meter_input", row)
        self.assertIn("used = (usage?.promptTokens ?: 0).coerceAtLeast(0),", row)
        self.assertIn("limit = maxTokens,", row)
        self.assertIn("R.string.chat_page_context_meter_output", row)
        self.assertIn("used = (usage?.completionTokens ?: 0).coerceAtLeast(0),", row)
        self.assertIn("limit = maxOutputTokens,", row)
        self.assertEqual(1, self.ring.count("speedIndicator?.invoke()"))

    def test_ring_keeps_animated_independent_progress_and_accessible_full_values(self):
        stat = self.source.split("\nprivate fun TokenUsageRingStat(", 1)[1].split(
            "/** 左右滑动", 1
        )[0]
        self.assertIn("val mainFraction = contextUsageFraction(used, limit)", stat)
        self.assertIn("val animatedMain by animateFloatAsState(", stat)
        self.assertIn("text = contextPercent(used, limit),", stat)
        self.assertIn("text = contextMeterText(used, limit, includePercent = false),", stat)
        self.assertIn("clearAndSetSemantics { contentDescription = description }", stat)
        self.assertIn('val description = "$label, ${contextMeterText(used, limit)}"', stat)

    def test_both_views_use_input_only_warnings_and_one_shared_usage_action(self):
        for section in (self.bar, self.ring):
            self.assertIn("isContextLimitReached(usage?.promptTokens, maxTokens)", section)
            self.assertNotIn("it.promptTokens + it.completionTokens", section)
            self.assertIn("R.string.chat_page_context_limit_reached", section)
            self.assertIn(".combinedClickable(", section)
            self.assertIn("onClick = onShowUsage,", section)
            self.assertIn("onLongClick = onTestModel,", section)
            self.assertNotIn("chat_page_context_meter_max", section)

    def test_switcher_passes_usage_and_output_limit_to_both_views(self):
        self.assertIn("maxTokens?.takeIf { it > 0 } ?: return", self.switcher)
        self.assertIn(
            "maxOutputTokens.takeIf { it > 0 } ?: DEFAULT_MAX_OUTPUT_TOKENS",
            self.switcher,
        )
        self.assertEqual(2, self.switcher.count("usage = usage,"))
        self.assertEqual(2, self.switcher.count("maxOutputTokens = outputLimit,"))
        self.assertIn("orientation = Orientation.Horizontal,", self.switcher)
        self.assertIn("running = running && barOnScreen,", self.switcher)

    def test_chat_input_uses_checkpoint_aware_request_usage_not_accumulated_totals(self):
        page = (APP / "ui/pages/chat/ChatPage.kt").read_text(encoding="utf-8")
        self.assertIn("state.conversationState.value.lastContextUsage()", page)
        self.assertIn("tokenUsage = contextUsage,", page)
        self.assertIn("val contextTokens = contextUsage?.promptTokens", page)
        self.assertNotIn("contextUsage?.let { it.promptTokens + it.completionTokens }", page)
        chat_input = (AI / "ChatInput.kt").read_text(encoding="utf-8")
        self.assertIn("tokenUsage: TokenUsage? = null,", chat_input)
        self.assertIn("usage = tokenUsage,", chat_input)
        self.assertIn("maxTokens = chatModel.maxContextTokens,", chat_input)
        self.assertIn("maxOutputTokens = chatModel.maxOutputTokens,", chat_input)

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

    def test_runtime_tests_cover_side_by_side_rings_and_independent_percentages(self):
        tests = ROOT / "app/src/test/java/me/rerere/rikkahub/ui/components"
        source = (tests / "ai/ContextUsageMeterTest.kt").read_text(encoding="utf-8")
        for case in (
            "bar places input and output on two lines",
            "ring keeps input and output side by side at narrow phone width",
            "custom output limit changes output percentage without changing input",
            "clicking the paired rings opens usage once",
            "missing usage shows two empty rings",
        ):
            self.assertIn(case, source)
        self.assertIn("assertEquals(input.top, output.top)", source)
        self.assertIn("assertTrue(input.right <= output.left)", source)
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
