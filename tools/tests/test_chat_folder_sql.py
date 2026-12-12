"""Exercise the folder picker's production Room update against SQLite."""
from pathlib import Path
import re
import sqlite3
import unittest


ROOT = Path(__file__).resolve().parents[2]
DAO = ROOT / "app/src/main/java/me/rerere/rikkahub/data/db/dao/ConversationDAO.kt"


class ChatFolderSqlTest(unittest.TestCase):
    def test_only_the_target_conversation_changes_location(self):
        query = re.search(
            r'@Query\("([^"\n]+)"\)\s+suspend fun updateAssistantAndFolder\(',
            DAO.read_text(encoding="utf-8"),
        )
        self.assertIsNotNone(query)
        db = sqlite3.connect(":memory:")
        self.addCleanup(db.close)
        db.execute(
            "CREATE TABLE conversationentity (id TEXT PRIMARY KEY, assistant_id TEXT NOT NULL, "
            "folder_id TEXT NOT NULL, nodes TEXT NOT NULL, is_pinned INTEGER NOT NULL)"
        )
        db.execute("INSERT INTO conversationentity VALUES ('chat', 'A', 'old', 'history', 1)")
        db.execute("INSERT INTO conversationentity VALUES ('other', 'A', 'old', 'untouched', 0)")
        for assistant, folder in (("A", "new"), ("B", "work"), ("C", "")):
            with self.subTest(assistant=assistant, folder=folder):
                cursor = db.execute(
                    query.group(1), {"id": "chat", "assistantId": assistant, "folderId": folder}
                )
                self.assertEqual(1, cursor.rowcount)
                self.assertEqual(
                    [
                        ("chat", assistant, folder, "history", 1),
                        ("other", "A", "old", "untouched", 0),
                    ],
                    db.execute("SELECT * FROM conversationentity ORDER BY id").fetchall(),
                )
