"""Input-only threshold contracts; no Android or frontend build is required.

The Node tests execute the production TypeScript helper directly when native
TypeScript stripping is available. Source guards complement the JVM tests;
they are not a replacement for Android compilation, lint, or type checks.
"""
from pathlib import Path
import json
import shutil
import subprocess
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
APP = ROOT / "app/src/main/java/me/rerere/rikkahub"
AI = ROOT / "ai/src/main/java/me/rerere/ai"
WEB = ROOT / "web-ui/app"


class InputTokenThresholdsTest(unittest.TestCase):
    def test_message_and_conversation_threshold_helpers_use_input_only(self):
        message = (AI / "ui/Message.kt").read_text(encoding="utf-8")
        self.assertIn("fun contextTokens(): Int? = lastRequestUsage()?.promptTokens", message)
        conversation = (APP / "data/model/Conversation.kt").read_text(encoding="utf-8")
        self.assertRegex(
            conversation,
            r"fun Conversation\.lastContextTokens\(\): Int\? =\s*lastContextUsage\(\)\?\.promptTokens",
        )
        self.assertIn("measuredUsageIndex()?.let { this[it].contextTokens() }", conversation)

    def test_reply_end_and_mid_turn_compression_share_the_input_helpers(self):
        compressor = (APP / "service/ConversationCompressor.kt").read_text(encoding="utf-8")
        self.assertIn(
            "reachesAutoCompressThreshold(model, assistant, conversation.lastContextTokens())",
            compressor,
        )
        self.assertIn("return inputTokens >= limit", compressor)
        self.assertIn("if (!assistant.autoCompress || inputTokens == null) return false", compressor)
        service = (APP / "service/ChatService.kt").read_text(encoding="utf-8")
        self.assertIn(
            "compressor.reachesAutoCompressThreshold(turn.model, turn.assistant, message.contextTokens())",
            service,
        )

    def test_session_and_sub_agent_send_gates_share_checkpoint_aware_input(self):
        for path in ("service/SessionLimits.kt", "service/SubAgentGateway.kt"):
            with self.subTest(path=path):
                source = (APP / path).read_text(encoding="utf-8")
                self.assertIn(
                    "isContextLimitReached(conversation.lastContextTokens(), model?.maxContextTokens)",
                    source,
                )
                self.assertNotIn("promptTokens +", source)

    def test_existing_MAX_field_and_values_are_kept_for_saved_settings(self):
        model = (AI / "provider/Model.kt").read_text(encoding="utf-8")
        self.assertIn("val maxContextTokens: Int? = null", model)
        preset = (APP / "data/model/ContextThresholdPresets.kt").read_text(encoding="utf-8")
        self.assertIn("if (contextThresholdsAuto && maxContextTokens == null)", preset)
        tests = ROOT / "app/src/test/java/me/rerere/rikkahub/data/model/ContextThresholdPresetsTest.kt"
        self.assertIn(
            "legacy MAX value becomes the input limit without conversion or storage migration",
            tests.read_text(encoding="utf-8"),
        )

    def test_web_meter_uses_input_and_the_same_MAX_in_details(self):
        helper = (WEB / "lib/context-usage.ts").read_text(encoding="utf-8")
        self.assertIn("getLastAssistantUsage(messages)?.usage.promptTokens", helper)
        self.assertNotIn("usage.promptTokens + usage.completionTokens", helper)
        meter = (WEB / "components/chat/context-usage-meter.tsx").read_text(encoding="utf-8")
        self.assertEqual(1, meter.count("getLastAssistantUsage(messages)"))
        self.assertIn("const usedTokens = last.usage.promptTokens;", meter)
        self.assertIn("const maxTokens = model?.maxContextTokens", meter)
        self.assertIn("if (!last ||", meter)
        self.assertIn('<MeterRow label="Input" used={usedTokens} limit={maxTokens} />', meter)
        self.assertIn("<UsageDetails usage={last.usage} limit={maxTokens} />", meter)
        self.assertIn("{formatTokenCount(usage.promptTokens)} / {formatTokenCount(limit)}", meter)
        self.assertEqual(2, meter.count("getContextUsagePercent(used,"))
        self.assertNotIn("contextLength", meter)

    def test_localized_settings_and_warnings_explain_input_semantics(self):
        for locale in ("values", "values-zh", "values-zh-rTW"):
            entries = {
                entry.get("name"): entry.text or ""
                for entry in ET.parse(ROOT / "app/src/main/res" / locale / "strings.xml").getroot()
            }
            for key in (
                "chat_page_context_limit_reached",
                "chat_page_compress_before_send_title",
                "setting_provider_page_context_block",
                "setting_provider_page_context_threshold_hint",
                "assistant_page_memory_auto_compress_desc",
                "assistant_page_memory_auto_compress_ratio_desc",
            ):
                with self.subTest(locale=locale, key=key):
                    self.assertIn("Input", entries[key])
            self.assertIn("Output", entries["setting_provider_page_context_threshold_hint"])
            self.assertIn("Output", entries["assistant_page_memory_auto_compress_desc"])
        for locale in ("en-US", "zh-CN"):
            entries = json.loads((WEB / "locales" / locale / "page.json").read_text(encoding="utf-8"))
            self.assertIn("Input", entries["context_meter"]["context_used"])
            self.assertIn("Input", entries["context_meter"]["limit_reached"])

    def test_production_web_helper_behavior_without_compiling(self):
        node = shutil.which("node")
        if node is None:
            self.skipTest("Native TypeScript execution requires Node 22.18+ or 24+")
        feature = subprocess.run(
            [node, "--print", "process.features.typescript || ''"],
            capture_output=True, text=True, check=True, timeout=10,
        ).stdout.strip()
        if feature not in ("strip", "transform"):
            self.skipTest("Node does not have native TypeScript stripping enabled")
        result = subprocess.run(
            [node, "--test", "tools/tests/context_usage_input.test.mjs"],
            cwd=ROOT, capture_output=True, text=True, timeout=30,
        )
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)


if __name__ == "__main__":
    unittest.main()
