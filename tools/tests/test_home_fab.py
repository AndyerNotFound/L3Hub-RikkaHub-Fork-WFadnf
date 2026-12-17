from pathlib import Path
import unittest


HOME = Path(__file__).resolve().parents[2] / "app/src/main/java/me/rerere/rikkahub/ui/pages/home/HomePage.kt"


class HomeFabTest(unittest.TestCase):
    def test_new_chat_lives_in_the_global_fab_strip(self):
        page = HOME.read_text(encoding="utf-8")
        scaffold = page.split("Scaffold(", 1)[1].split(") { innerPadding ->", 1)[0]
        self.assertNotIn("floatingActionButton", scaffold)
        self.assertEqual(page.count("ProvideAppFab("), 1)
        fab = page.split("ProvideAppFab(", 1)[1].split("Scaffold(", 1)[0]
        self.assertIn("HugeIcons.MessageAdd01", fab)
        self.assertIn("R.string.history_page_new_conversation", fab)
        self.assertIn("showAssistantPicker = true", fab)
        self.assertIn("navigateToChatPage(navController, assistantId = only.id)", fab)
        self.assertNotIn("floatingActionButton", page.split("private fun HomeToolbar(")[1])
        toolbar = page.split("HomeToolbar(", 1)[1].split("HomeDateDialog(", 1)[0]
        self.assertIn(".align(Alignment.BottomCenter)", toolbar)
        self.assertIn("innerPadding.calculateBottomPadding()", toolbar)
