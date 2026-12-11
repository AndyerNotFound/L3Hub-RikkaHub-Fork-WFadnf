"""Run the production todo-ID migration SQL without compiling Kotlin or Room.

Only the DAO's conditional write is exercised here; Kotlin migration, tool and
model regression tests remain separate and require the approved CI toolchain.
"""
from pathlib import Path
import re
import sqlite3
import unittest


ROOT = Path(__file__).resolve().parents[2]
DAO = ROOT / "app/src/main/java/me/rerere/rikkahub/data/db/dao/ConversationDAO.kt"


def conditional_todo_sql():
    match = re.search(
        r'@Query\("([^"\n]+)"\)\s+suspend fun updateTodosIfCurrent\(',
        DAO.read_text(encoding="utf-8"),
    )
    if match is None:
        raise AssertionError("Cannot find the production todo-ID migration SQL")
    return match.group(1)


class TodoIdentitySqlTest(unittest.TestCase):
    def setUp(self):
        self.db = sqlite3.connect(":memory:")
        self.addCleanup(self.db.close)
        self.db.execute(
            "CREATE TABLE conversationentity "
            "(id TEXT PRIMARY KEY, todos TEXT NOT NULL, title TEXT NOT NULL)"
        )
        self.db.execute("INSERT INTO conversationentity VALUES ('chat', '[]', 'keep')")
        self.db.execute("INSERT INTO conversationentity VALUES ('other', '[]', 'other')")
        self.sql = conditional_todo_sql()

    def replace(self, raw):
        self.db.execute("UPDATE conversationentity SET todos = ? WHERE id = 'chat'", (raw,))

    def current(self):
        row = self.db.execute("SELECT todos FROM conversationentity WHERE id = 'chat'").fetchone()
        return row[0] if row else None

    def compare_and_set(self, expected, updated):
        return self.db.execute(
            self.sql, {"id": "chat", "expectedTodos": expected, "todos": updated}
        ).rowcount

    def test_both_formats_update_only_the_selected_todo_column(self):
        for old, updated in (
            ('[{"content":"old"}]', '[{"content":"old","id":"stable"}]'),
            (
                '{"owner":"source","items":[{"content":"old"}]}',
                '{"owner":"source","items":[{"content":"old","id":"stable"}]}',
            ),
        ):
            with self.subTest(old=old):
                self.replace(old)
                self.assertEqual(1, self.compare_and_set(old, updated))
                self.assertEqual(updated, self.current())
                self.assertEqual(
                    [("chat", "keep"), ("other", "other")],
                    self.db.execute("SELECT id, title FROM conversationentity ORDER BY id").fetchall(),
                )
                self.assertEqual(
                    "[]", self.db.execute("SELECT todos FROM conversationentity WHERE id = 'other'").fetchone()[0]
                )

    def test_stale_migration_cannot_restore_a_removed_task(self):
        old = '[{"content":"A"},{"content":"B"}]'
        after_removal = '[{"content":"B","id":"b"}]'
        self.replace(old)
        self.replace(after_removal)
        self.assertEqual(0, self.compare_and_set(old, '[{"content":"A","id":"a"},{"content":"B","id":"b"}]'))
        self.assertEqual(after_removal, self.current())

    def test_stale_migration_cannot_restore_a_cleared_list(self):
        old = '[{"content":"last"}]'
        self.replace(old)
        self.replace("[]")
        self.assertEqual(0, self.compare_and_set(old, '[{"content":"last","id":"stable"}]'))
        self.assertEqual("[]", self.current())

    def test_a_second_loader_cannot_replace_the_first_loaders_ids(self):
        old = '[{"content":"old"}]'
        first = '[{"content":"old","id":"winner"}]'
        self.replace(old)
        self.assertEqual(1, self.compare_and_set(old, first))
        self.assertEqual(0, self.compare_and_set(old, '[{"content":"old","id":"loser"}]'))
        self.assertEqual(first, self.current())

    def test_migration_never_recreates_a_deleted_conversation(self):
        self.db.execute("DELETE FROM conversationentity WHERE id = 'chat'")
        self.assertEqual(0, self.compare_and_set("[]", '[{"content":"old","id":"stable"}]'))
        self.assertIsNone(self.current())


if __name__ == "__main__":
    unittest.main()
