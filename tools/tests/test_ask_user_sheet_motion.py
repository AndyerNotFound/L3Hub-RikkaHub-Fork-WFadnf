"""Non-compiling guards for the ask_user sheet's in-view shared-X transition.

Source checks complement the Compose/Robolectric frame and answer tests. They do
not claim to replace Kotlin type checking, Android lint, or running those tests.
"""
from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[2]
UI = ROOT / "app/src/main/java/me/rerere/rikkahub/ui"
TEST_UI = ROOT / "app/src/test/java/me/rerere/rikkahub/ui"


def source(relative):
    return (UI / relative).read_text(encoding="utf-8")


class AskUserSheetMotionTest(unittest.TestCase):
    def test_navigation_uses_one_bounded_path_in_the_sheet_window(self):
        sheet = source("components/message/AskUserSheet.kt")
        window = sheet.split("val current = questions.getOrNull(currentIndex)", 1)[1]
        navigate = window.split("fun showQuestion(index: Int)", 1)[1].split("fun skipCurrent()", 1)[0]
        self.assertIn("val focusManager = LocalFocusManager.current", window)
        self.assertIn("index !in questions.indices || index == currentIndex", navigate)
        self.assertLess(navigate.index("clearFocus(force = true)"), navigate.index("currentIndex = index"))
        self.assertEqual(2, sheet.count("showQuestion(currentIndex + 1)"))
        self.assertEqual(1, sheet.count("showQuestion(currentIndex - 1)"))
        self.assertNotRegex(sheet, r"currentIndex(?:\+\+|--)")

    def test_only_the_question_page_is_inside_the_transition(self):
        sheet = source("components/message/AskUserSheet.kt")
        transition = sheet.split("SheetSharedAxisX(", 1)[1].split("// 底部固定：", 1)[0]
        self.assertIn("key(tool?.toolCallId)", sheet)
        self.assertIn("page = currentIndex", transition)
        self.assertIn("questions.getOrNull(pageIndex)", transition)
        self.assertIn("AskUserQuestionPage(", transition)
        self.assertIn("Modifier.weight(1f).fillMaxWidth()", transition)
        self.assertNotIn("TextButton(", transition)
        self.assertNotIn("SaltModalSheet(", transition)
        self.assertNotIn("rememberScrollState", sheet)
        self.assertIn(".fillMaxHeight(0.85f)", sheet)
        self.assertEqual(1, sheet.count("SaltModalSheet("))

    def test_outgoing_callbacks_cannot_change_either_questions_answer(self):
        sheet = source("components/message/AskUserSheet.kt")
        transition = sheet.split("SheetSharedAxisX(", 1)[1].split("// 底部固定：", 1)[0]
        for value in ("selected", "custom", "skipped"):
            self.assertIn(f"{value}[question.id]", transition)
            self.assertNotIn(f"{value}[current.id]", transition)
        self.assertIn("active = pageIndex == currentIndex", transition)
        self.assertEqual(2, transition.count("if (pageIndex == currentIndex)"))
        page = source("components/message/AskUserQuestionPage.kt")
        self.assertIn("Modifier.clearAndSetSemantics {}", page)
        self.assertIn("verticalScroll(rememberScrollState(), enabled = active)", page)
        self.assertIn("enabled = active", page)
        self.assertIn("enabled = enabled", page)

    def test_custom_input_and_question_header_move_together_but_do_not_scroll(self):
        page = source("components/message/AskUserQuestionPage.kt")
        scroll = page.split("// 滚动状态", 1)[1].split("// 自由输入", 1)[0]
        self.assertIn("verticalScroll(", scroll)
        self.assertIn("text = question.question", scroll)
        self.assertIn("question.options.forEach", scroll)
        self.assertNotIn("OutlinedTextField(", scroll)
        self.assertNotIn("question.header", scroll)
        self.assertIn(".fillMaxSize()", page)
        self.assertIn("OutlinedTextField(", page)
        self.assertIn("question.header?.let", page)

    def test_transition_uses_material_short_distance_and_sequential_fades_not_full_width(self):
        motion = source("components/ui/SheetSharedAxisX.kt")
        self.assertIn("SharedAxisDistance = 30.dp", motion)
        self.assertIn("SharedAxisDistance.roundToPx()", motion)
        self.assertIn("MotionUtils.resolveThemeInterpolator(", motion)
        self.assertIn("MaterialR.attr.motionEasingEmphasizedInterpolator", motion)
        self.assertIn("MaterialR.style.Theme_Material3_DayNight_NoActionBar", motion)
        self.assertNotIn("MaterialR.dimen.", motion)
        self.assertNotIn("MaterialR.interpolator.", motion)
        self.assertIn("FadeThroughThreshold = 0.35f", motion)
        self.assertIn("easing.transform(fraction) - FadeThroughThreshold", motion)
        self.assertIn("easing.transform(fraction) / FadeThroughThreshold", motion)
        self.assertEqual(2, motion.count(".coerceIn(0f, 1f)"))
        self.assertIn("slideInHorizontally(slideSpec) { offset }", motion)
        self.assertIn("slideOutHorizontally(slideSpec) { -offset }", motion)
        self.assertIn("LayoutDirection.Rtl", motion)
        self.assertIn("distancePx * direction * layoutDirection", motion)
        self.assertIn("modifier.clipToBounds()", motion)
        self.assertIn(".using(null)", motion)
        self.assertNotRegex(motion, r"slide(?:In|Out)Horizontally[^\n]*\{\s*-?it\b")
        self.assertNotRegex(motion, r"\b(?:scaleIn|scaleOut|slideInVertically|slideOutVertically|tween|spring)\(")
        self.assertEqual(3, motion.count("= rememberSlideSpec<"))

    def test_skip_and_submission_contract_remains_unchanged(self):
        sheet = source("components/message/AskUserSheet.kt")
        skip = sheet.split("fun skipCurrent()", 1)[1].split("Column(", 1)[0]
        self.assertLess(skip.index("selected.remove(q.id)"), skip.index("showQuestion(currentIndex + 1)"))
        self.assertLess(skip.index("custom.remove(q.id)"), skip.index("showQuestion(currentIndex + 1)"))
        self.assertIn('put("id", q.id)', sheet)
        self.assertIn('"selected",', sheet)
        self.assertIn('put("custom", JsonPrimitive(it))', sheet)
        self.assertIn("tool != null && questions.isNotEmpty()", sheet)

    def test_runtime_tests_cover_frames_reversal_rtl_reduced_motion_and_answers(self):
        motion = (TEST_UI / "components/ui/SheetSharedAxisXTest.kt").read_text(encoding="utf-8")
        for required in (
            "advanceTimeByFrame()", "autoAdvance = false", "LayoutDirection.Rtl",
            "LocalAnimationsEnabled provides animations.value", "AnimationSpeed.FAST",
            "AnimationSpeed.GENTLE", "sharedAxisXEnterEasing", "sharedAxisXExitEasing",
            "moveTo(2)", 'bounds("viewport")', 'bounds("navigation")',
        ):
            self.assertIn(required, motion)
        sheet = (TEST_UI / "components/message/AskUserSheetTest.kt").read_text(encoding="utf-8")
        for required in (
            "performTextInput", "performScrollTo", "assertIsFocused", "isNotFocusable",
            "assertIsNotEnabled", "hasAnyAncestor(outgoingEditor)", "assertCountEquals(0)",
            "ask_user_question_skip", "ask_user_question_unskip", "ask_user_question_submit",
            '"new-call"', "closeSheet()",
        ):
            self.assertIn(required, sheet)

    def test_manual_animation_frames_flush_android_layout_without_auto_advancing(self):
        for relative in (
            "components/ui/SheetSharedAxisXTest.kt",
            "components/message/AskUserSheetTest.kt",
        ):
            with self.subTest(path=relative):
                text = (TEST_UI / relative).read_text(encoding="utf-8")
                helper = text.split("private fun advanceFrames(count: Int)", 1)[1]
                helper = helper.split("\n    private fun ", 1)[0]
                self.assertIn("repeat(count)", helper)
                self.assertLess(helper.index("advanceTimeByFrame()"), helper.index("waitForIdle()"))
                self.assertNotIn("autoAdvance = true", helper)
                self.assertNotIn("advanceTimeBy(", text)
        motion = (TEST_UI / "components/ui/SheetSharedAxisXTest.kt").read_text(encoding="utf-8")
        self.assertEqual(2, motion.count("advanceFrames(15)"))
        self.assertIn("private fun settle() = advanceFrames(63)", motion)
        move = motion.split("private fun moveTo(index: Int)", 1)[1].split("\n    private fun ", 1)[0]
        self.assertIn("advanceFrames(6)", move)

    def test_focus_regression_requires_initial_focus_and_no_focused_outgoing_descendants(self):
        sheet = (TEST_UI / "components/message/AskUserSheetTest.kt").read_text(encoding="utf-8")
        test = sheet.split("fun `outgoing editor loses focus", 1)[1].split("\n    @Test", 1)[0]
        self.assertLess(test.index("assertIsFocused()"), test.index("autoAdvance = false"))
        self.assertIn(".assert(isNotFocusable())", test)
        self.assertIn("(outgoingEditor or hasAnyAncestor(outgoingEditor)) and isFocused()", test)
        self.assertIn(".assertCountEquals(0)", test)

    def test_changed_kotlin_has_no_duplicate_imports_or_trailing_whitespace(self):
        paths = [
            UI / "components/message/AskUserSheet.kt",
            UI / "components/message/AskUserQuestionPage.kt",
            UI / "components/ui/SheetSharedAxisX.kt",
            TEST_UI / "components/message/AskUserSheetTest.kt",
            TEST_UI / "components/ui/SheetSharedAxisXTest.kt",
        ]
        for path in paths:
            text = path.read_text(encoding="utf-8")
            with self.subTest(path=path.name):
                imports = re.findall(r"^import .+$", text, flags=re.MULTILINE)
                self.assertEqual(len(imports), len(set(imports)))
                self.assertTrue(text.endswith("\n"))
                self.assertFalse(any(line.rstrip() != line for line in text.splitlines()))


if __name__ == "__main__":
    unittest.main()
