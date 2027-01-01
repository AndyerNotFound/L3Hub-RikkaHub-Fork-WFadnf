"""Non-compiling guards for FAB input water level and history totals.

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

    def test_dashboard_lives_in_the_top_overlay_and_the_bottom_is_clear(self):
        page = (APP / 'ui/pages/chat/ChatPage.kt').read_text()
        container = (AI / 'ChatInputContainer.kt').read_text()
        self.assertNotIn('ContextUsageMeter(', container)
        self.assertNotIn('ChatUsageOverlay(', page)
        self.assertIn('ChatUsageButton(', page)
        # 看板在顶栏按钮之后、审批浮层之前，仍然浮在聊天区上方。
        self.assertGreater(page.index('ChatQuotaStrip('), page.index('usageAction = {'))
        self.assertLess(page.index('ChatQuotaStrip('), page.index('if (showChrome) ApprovalOverlay('))
        self.assertNotIn('UsageFadeEnd', container)

    def test_transparent_dock_meter_keeps_current_readings_and_request_tracks(self):
        page = (APP / 'ui/pages/chat/ChatPage.kt').read_text()
        self.assertNotIn('.background(', self.source)
        self.assertNotIn('LocalUiSlots', self.source)
        self.assertIn('cachedInput = contextUsage?.cachedTokens ?: 0', page)
        self.assertIn('CacheWaveProgressBar(', self.source)
        self.assertIn('WaveProgressBar(fraction, running,', self.source)
        self.assertIn('data.running && LocalAnimationsEnabled.current', self.source)
        # 输入、输出两条读数各自取同一次请求的水位，不再混入会话累计。
        self.assertIn('if (data.input != null && data.fraction != null)', self.source)
        self.assertIn('if (data.output != null && data.outputFraction != null)', self.source)
        for reading in ('input', 'output'):
            self.assertIn('chat_message_usage_' + reading, self.source)
        self.assertIn('contextUsagePercent(data.input, data.limit)', self.source)
        self.assertIn('contextUsagePercent(data.output, data.outputLimit)', self.source)

    def test_meter_pages_share_current_readings_speed_and_history(self):
        switcher = (AI / 'ContextMeterSwitcher.kt').read_text()
        token_speed = (AI / 'TokenSpeed.kt').read_text()
        page = (APP / 'ui/pages/chat/ChatPage.kt').read_text()
        self.assertIn('style = display.contextMeterStyle', self.source)
        self.assertIn('current.copy(contextMeterStyle = style)', page)
        self.assertIn('detectHorizontalDragGestures(', switcher)
        self.assertIn('onDragCancel = { settleTo(last, commit = false) }', switcher)
        # 点击切换条形/环形，滑动也能切；两条通路都写同一个设置。
        self.assertIn('role = Role.Button', self.source)
        self.assertIn('onClick = { onStyleChange(next) }', self.source)
        self.assertIn('val readings = listOfNotNull(input, output)', self.source)
        self.assertIn('readings.forEach { ContextMeterRow(', self.source)
        self.assertIn('ContextUsageRings(readings, full)', self.source)
        self.assertIn('reading.cachedFraction', self.source)
        self.assertIn('isContextLimitReached(data.input, data.limit)', self.source)
        self.assertIn('running && visible', self.source)
        # 实时速度表只由看板消费：表针读滑窗采样，文字读同一份数据。
        self.assertEqual(0, self.source.count('TokenSpeedGauge('))
        self.assertIn('fun GenerationSpeedRow(', token_speed)
        self.assertIn('TokenSpeedGauge(speed, running, average)', token_speed)
        for locale in ('values', 'values-zh', 'values-zh-rTW'):
            resources = ET.parse(RES / locale / 'chat_usage_placement.xml')
            for label in ('usage_show_bars', 'usage_show_rings', 'usage_conversation'):
                self.assertTrue(resources.findtext(f"string[@name='{label}']"))

    def test_request_water_is_independent_of_history(self):
        page = (APP / 'ui/pages/chat/ChatPage.kt').read_text()
        self.assertIn('lastContextUsage()', page)
        # 页面不再累计会话统计；累计口径归 ChatMessageNerdLine 和统计页。
        self.assertNotIn('historyStats', page)
        self.assertNotIn('conversationNerdStats', page)
        self.assertIn('output = contextUsage?.completionTokens?.takeIf { tokenStatsDisplay != TokenStatsDisplay.OFF }', page)
        self.assertIn('outputLimit = state.currentChatModel?.maxOutputTokens ?: 0', page)
        self.assertIn('contextUsageFraction(it, outputLimit)', self.source)
        water = (AI / 'FabWater.kt').read_text()
        self.assertIn('info.running && LocalAnimationsEnabled.current', water)
        self.assertNotIn('completionTokens', water)

    def test_compact_chat_hint_and_horizontal_background_levels(self):
        chat = (AI / 'ChatInput.kt').read_text()
        self.assertIn('if (expanded) expandedPlaceholder else stringResource(R.string.floating_bar_item_chat)', chat)
        self.assertEqual('聊天', ET.parse(RES / 'values-zh/strings.xml').findtext("string[@name='floating_bar_item_chat']"))
        container = (AI / 'ChatInputContainer.kt').read_text()
        self.assertIn('Modifier.fabWater(usage, expansion = t, expanded = expanded)', container)
        water = (AI / 'FabWater.kt').read_text()
        self.assertIn('val rows = composerExpansionProgress(expanded)', water)
        self.assertIn('val split = size.height * 0.5f * rows.value', water)
        self.assertIn('Size(size.width * output.value, split)', water)
        self.assertIn('topLeft = Offset(0f, split)', water)
        self.assertIn('Size(size.width * level.value, size.height - split)', water)
        self.assertNotIn('stats.total', water)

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
            'stats.tps',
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

    def test_views_do_not_recompute_speed_from_unpaired_history_totals(self):
        metrics = (APP / 'ui/components/message/ChatMessageNerdLine.kt').read_text()
        token_speed = (AI / 'TokenSpeed.kt').read_text()
        for view in (self.source, metrics.split('internal data class NerdStats', 1)[0]):
            self.assertNotRegex(view, r'stats\.tps\s*\\?:')
            self.assertNotRegex(view, r'stats\.total\.completionTokens(?:\.toFloat\(\))?\s*[*/]')
        self.assertIn('stats.tps', metrics)
        # 实时表盘只读滑窗采样，不从历史总量倒推速度。
        self.assertNotIn('completionTokens', token_speed)
        self.assertIn('value.live', token_speed)

    def test_detailed_mode_attaches_metrics_under_each_assistant_message(self):
        message = (APP / 'ui/components/message/ChatMessage.kt').read_text()
        self.assertIn('effectiveTokenStatsDisplay == TokenStatsDisplay.DETAILED', message)
        self.assertIn('ChatMessageNerdLine(', message)
        # 用户消息不挂指标行；行本身跟着操作行走，不另开布局层级。
        self.assertIn('message.role != MessageRole.USER', message)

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
            ("chat_message_usage_input", "Input"),
            ("chat_message_usage_output", "Output"),
        ):
            with self.subTest(label=expected):
                self.assertEqual(expected, values[key].text)
        for locale in ("values", "values-zh", "values-zh-rTW"):
            with self.subTest(locale=locale):
                entries = {
                    entry.get("name"): entry.text
                    for entry in ET.parse(RES / locale / "strings.xml").getroot()
                }
                self.assertIn("Output", entries["setting_provider_page_output_max"])
                self.assertIn("65536", entries["setting_provider_page_output_max_hint"])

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
