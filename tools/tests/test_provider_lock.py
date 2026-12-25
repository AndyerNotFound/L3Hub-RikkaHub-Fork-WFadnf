"""Non-compiling guards for provider scheduled lock UI, draft state, and gate coverage."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[2]
MAIN = ROOT / "app/src/main/java/me/rerere/rikkahub"
SETTING = MAIN / "ui/pages/setting"
GUARD_SETTINGS = SETTING / "components/ProviderGuardSettings.kt"
LOCK_DRAFT = SETTING / "components/LockScheduleDraft.kt"
IMG_GEN_VM = MAIN / "ui/pages/imggen/ImgGenVM.kt"
PROVIDER_GATE = MAIN / "data/ai/ProviderGate.kt"
PROVIDER_GUARD = ROOT / "ai/src/main/java/me/rerere/ai/provider/ProviderGuard.kt"


class ProviderLockTest(unittest.TestCase):
    def test_add_lock_row_invokes_callback(self):
        source = GUARD_SETTINGS.read_text(encoding="utf-8")
        card = source.split("private fun ProviderLockCard(", 1)[1].split(
            "@Composable\nprivate fun lockSummary(", 1
        )[0]
        self.assertIn("onClick = onAddLock,", card)
        self.assertNotIn("onClick = { onAddLock }", card)

    def test_lock_sheet_resets_from_initial_per_open_session(self):
        source = GUARD_SETTINGS.read_text(encoding="utf-8")
        top = source.split("fun ProviderGuardSettings(", 1)[1].split(
            "@Composable\nprivate fun ProviderGateStatusCard(", 1
        )[0]
        sheet = source.split("private fun LockScheduleSheet(", 1)[1].split(
            "@Composable\nprivate fun PickerRow(", 1
        )[0]

        self.assertIn("var lockSheetSession by remember", top)
        self.assertEqual(2, top.count("lockSheetSession += 1"))
        add_block = top.split("onAddLock = {", 1)[1].split("},", 1)[0]
        edit_block = top.split("onEditLock = {", 1)[1].split("},", 1)[0]
        for block in (add_block, edit_block):
            self.assertIn("lockSheetSession += 1", block)
            self.assertLess(block.index("lockSheetSession += 1"), block.index("showLockSheet = true"))
        self.assertIn("key(lockSheetSession) {\n        LockScheduleSheet(", top)

        self.assertIn(
            "var draft by remember { mutableStateOf(LockScheduleDraft.from(initial)) }",
            sheet,
        )
        self.assertNotIn("var startDate by remember", sheet)
        self.assertNotIn("var enabled by remember", sheet)
        self.assertIn("onConfirm(draft.toSchedule(initial))", sheet)
        # QuotaWindowSheet 不在本次范围内，确认它的结构未被顺手改动
        self.assertIn("var amountText by remember", source)

    def test_repeat_until_never_silently_becomes_forever(self):
        source = GUARD_SETTINGS.read_text(encoding="utf-8")
        draft_source = LOCK_DRAFT.read_text(encoding="utf-8")
        sheet = source.split("private fun LockScheduleSheet(", 1)[1].split(
            "@Composable\nprivate fun PickerRow(", 1
        )[0]

        self.assertIn("minDate = firstStartDate", sheet)
        self.assertNotIn(".takeIf { !it.isBefore(firstStartDate) }", sheet)
        self.assertNotIn(".takeIf { !it.isBefore(firstStartDate) }", draft_source)
        self.assertIn("if (it.isBefore(firstStartDate)) firstStartDate else it", draft_source)
        self.assertIn("if (next == ProviderLockRepeat.ONCE) null else repeatUntil", draft_source)

        # pickDate 保留默认 minDate，原有限额窗口调用不需要改签名
        self.assertIn("minDate: LocalDate? = null,", source)
        self.assertIn("datePicker.minDate =", source)

    def test_weekly_draft_switch_preserves_explicit_weekdays(self):
        draft_source = LOCK_DRAFT.read_text(encoding="utf-8")
        with_repeat = draft_source.split("fun withRepeat(", 1)[1].split("fun withRepeatUntil(", 1)[0]
        self.assertIn("!weekdayPicked", with_repeat)
        self.assertNotIn("base.repeat != ProviderLockRepeat.WEEKLY", with_repeat)
        self.assertNotIn("base.repeat", GUARD_SETTINGS.read_text(encoding="utf-8").split(
            "private fun LockScheduleSheet(", 1
        )[1].split("@Composable\nprivate fun PickerRow(", 1)[0])

    def test_image_generation_and_edit_check_lock_before_request(self):
        source = IMG_GEN_VM.read_text(encoding="utf-8")
        self.assertIn("private val providerGate: ProviderGate,", source)
        self.assertIn("import me.rerere.rikkahub.data.ai.ProviderGate", source)

        generate = source.split("fun generateImage() {", 1)[1].split("fun editImage() {", 1)[0]
        edit = source.split("fun editImage() {", 1)[1].split("fun cancelGeneration() {", 1)[0]
        for body, call in (
            (generate, "providerManager.getProviderByType(provider)"),
            (edit, "providerManager.getProviderByType(provider)"),
        ):
            self.assertIn("providerGate.requireUnlocked(provider)", body)
            self.assertLess(
                body.index("providerGate.requireUnlocked(provider)"),
                body.index(call),
            )
            self.assertIn("providerGate.requireUnlocked(provider)", body.split(call, 1)[0])

        vm_module = (ROOT / "app/src/main/java/me/rerere/rikkahub/di/ViewModelModule.kt").read_text(encoding="utf-8")
        self.assertTrue(
            any("ImgGenVM" in line and "viewModelOf" in line for line in vm_module.splitlines())
        )
        ds_module = (ROOT / "app/src/main/java/me/rerere/rikkahub/di/DataSourceModule.kt").read_text(encoding="utf-8")
        self.assertIn("ProviderGate(", ds_module)

    def test_provider_list_lock_badge_uses_one_shared_ticker(self):
        page = (SETTING / "SettingProviderPage.kt").read_text(encoding="utf-8")
        top, item = page.split("@Composable\nprivate fun ProviderItem(", 1)

        self.assertIn("private const val LOCK_STATUS_REFRESH_MILLIS = 15_000L", page)
        self.assertEqual(1, page.count("delay(LOCK_STATUS_REFRESH_MILLIS)"))
        self.assertIn("lockNowMillis = System.currentTimeMillis()", top)
        self.assertIn("nowMillis = lockNowMillis,", top)
        self.assertIn("remember(provider.guard, nowMillis)", item)
        self.assertNotIn("Clock.System.now()", item)

    def test_active_window_lookup_is_bounded_and_gate_uses_current_zone(self):
        guard = PROVIDER_GUARD.read_text(encoding="utf-8")
        active = guard.split("fun ProviderLockSchedule.activeWindowAt(", 1)[1].split(
            "fun ProviderLockSchedule.nextStartAfter(", 1
        )[0]
        self.assertNotIn("lookbackDays", active)
        self.assertIn("for (offset in 0L..7L)", active)
        self.assertIn("until.isBefore(today)", active)
        self.assertIn("if (nowMillis < startMillis) continue", active)

        gate = PROVIDER_GATE.read_text(encoding="utf-8")
        self.assertNotIn("import kotlin.time.Clock", gate)
        self.assertIn("liveGuard(setting.id) ?: setting.guard", gate)
        self.assertEqual(
            1,
            gate.count("val lock = guard.lockState(Instant.fromEpochMilliseconds(now), currentZone)"),
        )
        self.assertEqual(
            1,
            gate.count("val lock = guard.lockState(Instant.fromEpochMilliseconds(clock()), currentZone)"),
        )
        self.assertEqual(
            1,
            gate.count("currentGuard(setting)\n            .lockState(Instant.fromEpochMilliseconds(clock()), currentZone)"),
        )
        self.assertEqual(1, gate.count("currentGuard(setting).lockState(now, currentZone)"))
        ds_module = (ROOT / "app/src/main/java/me/rerere/rikkahub/di/DataSourceModule.kt").read_text(encoding="utf-8")
        self.assertIn("liveGuard = { providerId ->", ds_module)
        self.assertIn("settingsStore.settingsFlow.value.providers", ds_module)


if __name__ == "__main__":
    unittest.main()
