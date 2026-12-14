"""Non-building layout contract checks; gestures still need device verification."""
from pathlib import Path
import unittest

CHAT = Path(__file__).resolve().parents[2] / "app/src/main/java/me/rerere/rikkahub/ui/pages/chat"
PAGE = (CHAT / "ChatPage.kt").read_text(encoding="utf-8")
LIST = (CHAT / "ChatList.kt").read_text(encoding="utf-8")
TREE = (CHAT / "SubAgentTaskTree.kt").read_text(encoding="utf-8")


class ChatPagesTest(unittest.TestCase):
    def test_composer_tracks_messages_not_the_scaffold(self):
        self.assertNotIn("treeProgress", PAGE)
        bottom = PAGE.split("bottomBar = {", 1)[1].split("containerColor = Color.Transparent", 1)[0]
        self.assertIn(".messagePageMotion(previewProgress,", bottom)
        self.assertIn("previewProgress = previewProgress,", PAGE)
        self.assertEqual(1, LIST.count(".messagePageMotion(previewProgress,"))
        self.assertIn(".messagePageMotion(previewProgress,", LIST.split("ChatListNormal(", 1)[0])

    def test_both_browsing_pages_ignore_composer_height(self):
        self.assertIn("bottom = safeArea.calculateBottomPadding()", PAGE)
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
        self.assertIn(".animateItem(", TREE)
