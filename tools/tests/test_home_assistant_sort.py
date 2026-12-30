"""Verify the home assistant rail follows the current conversation sort comparator."""
from pathlib import Path
import re
import sqlite3
import unittest


ROOT = Path(__file__).resolve().parents[2]
DAO = ROOT / "app/src/main/java/me/rerere/rikkahub/data/db/dao/ConversationDAO.kt"


class HomeAssistantSortTest(unittest.TestCase):
    def test_assistant_order_uses_sort_field_direction_and_pinned_priority(self):
        source = DAO.read_text(encoding="utf-8")
        method_start = source.index("fun getAssistantIdsByConversationOrder(")
        annotation_start = source.rfind("@Query(", 0, method_start)
        query = re.search(
            r'@Query\(\s*"""(.*?)"""',
            source[annotation_start:method_start],
            re.DOTALL,
        )
        self.assertIsNotNone(query)
        db = sqlite3.connect(":memory:")
        self.addCleanup(db.close)
        db.execute(
            "CREATE TABLE conversationentity (assistant_id TEXT, create_at INTEGER, "
            "update_at INTEGER, is_pinned INTEGER, parent_conversation_id TEXT DEFAULT '')"
        )
        db.executemany(
            "INSERT INTO conversationentity (assistant_id, create_at, update_at, is_pinned) VALUES (?, ?, ?, ?)",
            [
                ("A", 100, 1000, 1),
                ("A", 900, 1100, 0),
                ("B", 500, 700, 0),
                ("C", 300, 500, 1),
                ("D", 800, 2000, 0),
            ],
        )

        db.execute("INSERT INTO conversationentity VALUES ('sub', 9999, 9999, 1, 'parent')")
        expected = {
            (True, True): ["A", "C", "B", "D"],
            (True, False): ["C", "A", "D", "B"],
            (False, True): ["C", "A", "B", "D"],
            (False, False): ["A", "C", "D", "B"],
        }
        for (created, ascending), assistants in expected.items():
            with self.subTest(created=created, ascending=ascending):
                actual = db.execute(
                    query.group(1),
                    {"sortByCreateTime": created, "ascending": ascending, "showSubAgents": False},
                ).fetchall()
                self.assertEqual(assistants, [row[0] for row in actual])
        visible = db.execute(query.group(1), {"sortByCreateTime": False, "ascending": False, "showSubAgents": True})
        self.assertEqual(visible.fetchone()[0], "sub")
