"""Non-building layout contract checks; gestures still need device verification."""
from pathlib import Path
import re
import unittest

CHAT = Path(__file__).resolve().parents[2] / "app/src/main/java/me/rerere/rikkahub/ui/pages/chat"
PAGE = (CHAT / "ChatPage.kt").read_text(encoding="utf-8")
LIST = (CHAT / "ChatList.kt").read_text(encoding="utf-8")
TREE = (CHAT / "SubAgentTaskTree.kt").read_text(encoding="utf-8")


class ChatPagesTest(unittest.TestCase):
    def test_new_chat_pull_setting_is_a_separate_switch_item(self):
        settings_page = (
            CHAT.parent / "setting/SettingPreferencesGeneralPage.kt"
        ).read_text(encoding="utf-8")
        self.assertNotIn('swipeToConversationMap', settings_page)
        self.assertNotIn('.previewSwipeGesture(', LIST)
        self.assertIn('checked = displaySetting.swipeUpToNewChat', settings_page)

    def test_chat_view_swipe_replaces_map_and_tree_buttons(self):
        page = PAGE
        self.assertIn(".chatViewSwipe(", page)
        self.assertIn("onLeftSwipe = {", page)
        self.assertIn("ChatPageView.TaskTree", page)
        self.assertIn("onRightSwipe = {", page)
        self.assertIn("ChatPageView.Map", page)
        self.assertIn("enabled = hasMessages && view == ChatPageView.Messages && !selectionState.selecting && !archived && !fullscreen", page)
        gesture = page.split("internal fun Modifier.chatViewSwipe(", 1)[1].split("\ninternal fun Modifier.onChatBlankTap", 1)[0]
        self.assertIn("awaitEachGesture", gesture)
        self.assertIn("viewConfiguration.touchSlop", gesture)
        self.assertIn("val swipeThresholdPx = 72.dp.toPx()", gesture)
        self.assertIn("if (totalX < 0f) onLeftSwipe() else onRightSwipe()", gesture)
        top = (CHAT / "ChatTopBar.kt").read_text(encoding="utf-8")
        self.assertNotIn("chat_page_conversation_map", top)
        self.assertNotIn("chat_task_tree_button", top)
        self.assertIn("FloatingBarItem.MAP -> Unit", page)
        self.assertIn("FloatingBarItem.TASK_TREE -> Unit", page)

    def test_more_features_terminal_uses_one_bottom_sheet_in_both_layouts(self):
        route = PAGE.split("FloatingBarItem.TERMINAL ->", 1)[1].split("FloatingBarItem.SEARCH", 1)[0]
        self.assertIn("showTerminalSheet = true", route)
        self.assertIn("Screen.Workspaces", route)
        self.assertNotIn("Screen.WorkspaceTerminal", route)
        self.assertNotIn("threePane", route)
        self.assertIn("visible = showTerminalSheet && canWrite", PAGE)
        sheet = (CHAT / "ChatPickerSheets.kt").read_text().split("fun ChatTerminalSheet(", 1)[1]
        self.assertIn("SheetDisplayMode.Bottom", sheet)
        self.assertIn("containerDpSize.height / 2", sheet)
        self.assertIn("SheetDetent.Height(halfHeight", sheet)
        self.assertIn("workspaces.singleOrNull()", sheet)
        self.assertIn("selectedId = candidate.id", sheet)
        self.assertIn("WorkspaceTerminalPane(", sheet)
        self.assertNotIn("closeTab(", sheet)

    def test_composer_tracks_messages_not_the_scaffold(self):
        self.assertNotIn("treeProgress", PAGE)
        bottom = PAGE.split("bottomBar = {", 1)[1].split("containerColor = Color.Transparent", 1)[0]
        self.assertIn(".messagePageMotion(previewProgress,", bottom)
        self.assertIn("previewProgress = previewProgress,", PAGE)
        self.assertEqual(1, LIST.count(".messagePageMotion(previewProgress,"))
        self.assertIn(".messagePageMotion(previewProgress,", LIST.split("ChatListNormal(", 1)[0])

    def test_both_browsing_pages_ignore_composer_height(self):
        self.assertIn("bottom = maxOf(safeArea.calculateBottomPadding(), innerPadding.calculateBottomPadding())", PAGE)
        for component in ("ChatListPreview", "SubAgentTaskTree"):
            arguments = LIST.split(component + "(", 1)[1].split(")", 1)[0]
            self.assertIn("innerPadding = browsePadding", arguments)
        self.assertNotIn("task_tree_title", TREE)
        self.assertIn(".topFadingEdge(top)", TREE)

    def test_tree_expansion_uses_theme_motion(self):
        for flag in ("expanded", "open"):
            self.assertIn(f"MotionExpandCollapse(visible = {flag})", TREE)
            self.assertIn(f".expansionArrow({flag})", TREE)
        self.assertIn(".motionContentSize()", TREE)
        self.assertIn("rows(collapsed - transitions.keys)", TREE)
        self.assertIn("val motions = row.ancestors.mapNotNull(transitions::get)", TREE)
        self.assertIn("Modifier.taskTreeReveal", TREE)
        self.assertIn("motions.fold(1f)", TREE)
        motion = (CHAT / "TaskTreeMotion.kt").read_text(encoding="utf-8")
        self.assertIn("internal fun Modifier.taskTreeReveal(progress: () -> Float)", motion)
        self.assertIn("child.height * fraction", motion)
        self.assertIn("progress.animateTo(if (closing) 0f else 1f, spec)", TREE)
