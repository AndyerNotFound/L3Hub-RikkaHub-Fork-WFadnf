"""Non-compiling checks for removal of the obsolete file-line budget gate."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[2]
RETIRED_FILES = ("tools/check-file-budget.sh", "tools/file-budget.txt")


class FileBudgetRemovalTest(unittest.TestCase):
    def test_obsolete_budget_script_and_definition_are_removed(self):
        for name in RETIRED_FILES:
            with self.subTest(path=name):
                self.assertFalse((ROOT / name).exists())

    def test_workflows_do_not_call_the_removed_gate(self):
        for path in (ROOT / ".github/workflows").iterdir():
            if path.suffix not in (".yml", ".yaml"):
                continue
            source = path.read_text()
            for name in RETIRED_FILES:
                with self.subTest(workflow=path.name, reference=name):
                    self.assertNotIn(name, source)

    def test_current_feature_docs_no_longer_require_a_file_budget(self):
        for name in ("docs/fork-features.md", "docs/fork-features.txt"):
            source = (ROOT / name).read_text()
            for retired in (*RETIRED_FILES, "文件预算"):
                with self.subTest(document=name, reference=retired):
                    self.assertNotIn(retired, source)


if __name__ == "__main__":
    unittest.main()
