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
        self.assertIn('if (maxTokens <= 0 || usage == null) return', self.bar)
        self.assertIn('maxOutputTokens.takeIf { it > 0 } ?: DEFAULT_MAX_OUTPUT_TOKENS', self.bar)
        self.assertIn('isContextLimitReached(usage?.promptTokens, maxTokens)', self.bar)
        self.assertIn('cachedTokens = (usage?.cachedTokens ?: 0).coerceAtLeast(0)', self.bar)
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
        self.assertIn('val tokenStatsDisplay = display.effectiveTokenStatsDisplay', page)
        self.assertIn('tokenStatsDisplay != TokenStatsDisplay.OFF', page)
        self.assertIn('detailed = tokenStatsDisplay == TokenStatsDisplay.DETAILED', page)
        self.assertIn('state.conversationState.value.lastContextUsage()', page)
        self.assertIn('usage = contextUsage,', page)
        self.assertIn('val contextTokens = contextUsage?.promptTokens', page)
        self.assertIn('maxOutputTokens = state.currentChatModel?.maxOutputTokens', page)
        self.assertIn('maxTokens = meterLimit,', page)
        self.assertNotIn('ContextMeterSwitcher', (AI / 'ChatInput.kt').read_text())

    def test_placement_uses_generation_region_and_editor_bounds(self):
        listing = (APP / 'ui/pages/chat/ChatList.kt').read_text()
        self.assertIn('val lastAssistantIndex = conversation.messageNodes.indexOfLast', listing)
        self.assertIn('if (index == lastAssistantIndex && usageMeter != null) {', listing)
        self.assertNotIn('if (index == lastAssistantIndex) {', listing)
        self.assertIn('meterPlacement.SlotPlaceholder()', listing)
        self.assertIn('usageMeter(latestMessage, statsMessages)', listing)
        self.assertNotIn('ChatMessageNerdLine', (APP / 'ui/components/message/ChatMessage.kt').read_text())
        container = (AI / 'ChatInputContainer.kt').read_text()
        self.assertNotIn('DockSlot', container)
        chat_input = (AI / 'ChatInput.kt').read_text()
        self.assertNotIn('DockSlot', chat_input)
        page = (APP / 'ui/pages/chat/ChatPage.kt').read_text()
        self.assertNotIn('UsageAnchors', page)
        self.assertIn('val usageMeter: (@Composable (UIMessage, List<UIMessage>) -> Unit)?', page)
        placement = (APP / 'ui/pages/chat/UsageMeterPlacement.kt').read_text()
        self.assertIn('class UsageMeterPlacement', placement)
        self.assertIn('fun offset(dockInsetPx: Int, anchorVisible: Boolean, anchorBelow: Boolean): IntOffset', placement)
        self.assertIn('slotTop >= dockTop -> dockTop', placement)
        self.assertIn('if (!anchorVisible) {', placement)
        self.assertIn('meterPlacement.offset(', listing)
        self.assertIn('anchorVisible = visible,', listing)
        self.assertIn('anchorBelow = !visible && lastAssistantIndex > lastVisible,', listing)
        self.assertNotIn('meterPlacement.width > 0', listing)

    def test_meter_handoff_keeps_one_interactive_surface(self):
        page = (APP / 'ui/pages/chat/ChatPage.kt').read_text()
        self.assertNotIn('pinnedAt', page)
        self.assertNotIn('sharedInteraction', self.source)
        self.assertIn('if (detailed && latestMessage != null)', self.bar)
        self.assertIn('statsMessages = messages,', page)
        self.assertNotIn('usageAnchors.Overlay', page)

    def test_usage_board_uses_two_columns_with_performance_stats(self):
        metrics = (APP / 'ui/components/message/ChatMessageNerdLine.kt').read_text()
        board = metrics.split('fun ConversationUsageDetails(', 1)[1].split(
            '/** 最近一次请求的输出速度', 1
        )[0]
        self.assertIn('ConversationStatsSection(', board)
        self.assertIn('horizontalArrangement = Arrangement.spacedBy(16.dp),', board)
        self.assertIn('modifier = Modifier.weight(1f),', board)
        self.assertIn('chat_message_usage_stats', board)
        stats_section = metrics.split('private fun ConversationStatsSection(', 1)[1]
        for key in (
            'stats.avgTtftMillis',
            'fallbackTps',
            'stats.avgLatencyMillis',
            'stats.interTokenMillis',
        ):
            self.assertIn(key, stats_section)
        for locale in ('values', 'values-zh', 'values-zh-rTW'):
            entries = {
                entry.get('name'): entry.text
                for entry in ET.parse(RES / locale / 'chat_usage_placement.xml').getroot()
            }
            for key in (
                'chat_message_usage_stats',
                'chat_message_usage_ttft_label',
                'chat_message_usage_tps_label',
                'chat_message_usage_latency_label',
                'chat_message_usage_tpot_label',
            ):
                self.assertIn(key, entries)

    def test_input_bar_segments_cached_tokens_from_misses(self):
        bar_source = (APP / 'ui/components/ui/WaveProgressBar.kt').read_text()
        self.assertIn('fun CacheWaveProgressBar(', bar_source)
        self.assertIn('clipRect(right = size.width * cached)', bar_source)
        self.assertIn('trackColor = Color.Transparent', bar_source)
        self.assertIn('val warnColor = colors.tertiary', self.source)
        self.assertIn('cacheColor = color,', self.source)
        self.assertIn('missColor = warnColor,', self.source)
        self.assertIn('contextUsageFraction(it.coerceIn(0, used), limit)', self.source)

    def test_detailed_metrics_and_three_state_setting(self):
        metrics = (APP / 'ui/components/message/ChatMessageNerdLine.kt').read_text()
        for key in (
            'chat_message_usage_ttft', 'chat_message_usage_tps',
            'chat_message_usage_latency', 'chat_message_usage_intertoken',
        ):
            self.assertIn(key, metrics)
        self.assertNotIn('chat_message_usage_context_short', metrics)
        page = (APP / 'ui/pages/setting/SettingPreferencesUIPage.kt').read_text()
        self.assertIn('options = TokenStatsDisplay.entries,', page)
        self.assertNotIn('showTokenUsage', page)
        self.assertNotIn('contextMeterStyle', page)
        self.assertNotIn('UsagePlacement', page)
        for locale in ('values', 'values-zh', 'values-zh-rTW'):
            entries = {
                entry.get('name'): entry.text
                for entry in ET.parse(RES / locale / 'chat_usage_placement.xml').getroot()
            }
            for key in ('usage_display_off', 'usage_display_brief', 'usage_display_detailed'):
                self.assertIn(key, entries)
            self.assertNotIn('usage_placement', entries)
            self.assertNotIn('usage_follow', entries)

    def test_ai_records_first_token_latency_per_step(self):
        message = (ROOT / 'ai/src/main/java/me/rerere/ai/ui/Message.kt').read_text()
        self.assertIn('val firstTokenTimeMs: Long? = null,', message)
        self.assertIn('val firstTokenSteps: Int? = null,', message)
        self.assertIn('val stepTpsSum: Double? = null,', message)
        self.assertIn('val stepTpotSum: Double? = null,', message)
        self.assertIn('val stepRateCount: Int? = null,', message)
        loop = (ROOT / 'ai/src/main/java/me/rerere/ai/agent/AgentLoop.kt').read_text()
        self.assertIn('firstTokenTimeMs = null', loop)
        self.assertIn('firstTokenTime = requestMark.elapsedNow()', loop)
        self.assertIn('firstTokenTimeMs = firstTokenTime?.let', loop)
        self.assertIn('firstTokenTime = firstTokenTime,', loop)
        self.assertIn('stepTpsSum = if (stepTps != null)', loop)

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
            "missing usage hides the meter",
            "brief mode shows the tracks without detailed metrics",
            "detailed mode keeps metrics inside the same clickable surface",
            "docked detailed metrics stay left of the FAB",
        ):
            self.assertIn(case, source)
        self.assertIn("assertTrue(output.top > input.top)", source)
        self.assertIn("assertTrue(input.right <= 240.dp && output.right <= 240.dp)", source)
        entrypoint = (tests / "message/ChatMessageNerdLineTest.kt").read_text(encoding="utf-8")
        self.assertIn("firstTokenTimeMs = 840,", entrypoint)
        self.assertIn("TTFT 420ms", entrypoint)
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
