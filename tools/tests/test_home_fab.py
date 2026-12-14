from pathlib import Path
import unittest


HOME = Path(__file__).resolve().parents[2] / "app/src/main/java/me/rerere/rikkahub/ui/pages/home/HomePage.kt"


class HomeFabTest(unittest.TestCase):
    def test_new_chat_is_independent_of_centered_navigation(self):
        page = HOME.read_text(encoding="utf-8")
        scaffold = page.split("Scaffold(", 1)[1].split(") { innerPadding ->", 1)[0]
        self.assertIn("floatingActionButton = {", scaffold)
        self.assertIn("HugeIcons.MessageAdd01", scaffold)
        self.assertEqual(page.count("FloatingActionButton("), 1)
        self.assertNotIn("floatingActionButton", page.split("private fun HomeToolbar(")[1])
        toolbar = page.split("HomeToolbar(", 1)[1].split("HomeDateDialog(", 1)[0]
        self.assertIn(".align(Alignment.BottomCenter)", toolbar)
        self.assertIn("innerPadding.calculateBottomPadding()", toolbar)
