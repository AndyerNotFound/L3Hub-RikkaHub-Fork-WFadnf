"""Run the production archive and list queries in SQLite, without an Android build."""
from pathlib import Path
import re
import sqlite3
import unittest


ROOT = Path(__file__).resolve().parents[2] / "app/src/main/java/me/rerere/rikkahub"
DAO = (ROOT / "data/db/dao/ConversationDAO.kt").read_text(encoding="utf-8")
CHAT = ROOT / "ui/pages/chat"


def query(method: str) -> str:
    declaration = re.search(rf"\bfun {method}\(", DAO)
    if not declaration:
        raise AssertionError(f"Missing DAO method: {method}")
    annotation = DAO[:declaration.start()].rsplit("@Query(", 1)[-1]
    if '"""' in annotation:
        return annotation.split('"""')[1]
    return "".join(re.findall(r'"([^"\n]*)"', annotation))


class ChatArchiveTest(unittest.TestCase):
    def setUp(self) -> None:
        self.db = sqlite3.connect(":memory:")
        self.addCleanup(self.db.close)
        self.db.row_factory = sqlite3.Row
        self.db.executescript("""
            CREATE TABLE conversation_folder (id TEXT PRIMARY KEY, name TEXT);
            INSERT INTO conversation_folder VALUES ('work', 'Alpha'), ('home', 'Beta');
            CREATE TABLE conversationentity (
                id TEXT PRIMARY KEY, assistant_id TEXT, folder_id TEXT,
                is_pinned INTEGER, create_at INTEGER, update_at INTEGER,
                title TEXT DEFAULT 'title', nodes TEXT DEFAULT 'history',
                preview TEXT DEFAULT 'summary', todos TEXT DEFAULT '[]',
                parent_conversation_id TEXT NOT NULL DEFAULT '',
                is_archived INTEGER NOT NULL DEFAULT 0
            );
            INSERT INTO conversationentity
                (id, assistant_id, folder_id, is_pinned, create_at, update_at)
            VALUES ('target', 'A', 'work', 1, 1, 9), ('active', 'A', 'work', 0, 2, 6),
                   ('unfiled', 'A', '', 0, 3, 7), ('other', 'B', 'home', 0, 4, 8);
        """)

    def timeline(self, assistant=None, folder=None, unread=None, created=False,
                 start=0, end=100, ascending=False, by_folder=False, show_sub_agents=False):
        assistant_ids = [assistant] if assistant is not None else ["A", "B"]
        assistant_params = {f"assistant{i}": value for i, value in enumerate(assistant_ids)}
        unread_params = {f"unread{i}": value for i, value in enumerate(unread or [])}
        sql = query("getAllPaging")
        sql = sql.replace(":assistantIds", ",".join(":" + key for key in assistant_params) or "NULL")
        sql = sql.replace(":unreadIds", ",".join(":" + key for key in unread_params))
        params = dict(assistant_params, **unread_params)
        params.update(folderId=folder, ascending=ascending, byFolder=by_folder, start=start,
                      endExclusive=end, unreadOnly=unread is not None, sortByCreateTime=created,
                      showSubAgents=show_sub_agents)
        return self.db.execute(sql, params).fetchall()

    def test_timeline_bounds_and_history(self):
        self.assertEqual([r["id"] for r in self.timeline(start=7, end=9)], ["other", "unfiled"])
        self.assertEqual([r["id"] for r in self.timeline(start=2, end=3, created=True)], ["active"])
        for start, expected in [(6, 0), (7, 1)]:
            sql = query("hasOlderChats").replace(":assistantIds", ":assistant0, :assistant1")
            exists = self.db.execute(
                sql,
                dict(start=start, created=False, assistant0="A", assistant1="B", showSubAgents=False),
            ).fetchone()[0]
            self.assertEqual(exists, expected)

    def test_sub_agent_visibility_is_applied_before_paging_and_does_not_filter_search(self):
        self.db.execute("UPDATE conversationentity SET parent_conversation_id = 'other' WHERE id = 'target'")
        self.db.execute("UPDATE conversationentity SET parent_conversation_id = 'target' WHERE id = 'active'")
        self.assertEqual([r["id"] for r in self.timeline()], ["other", "unfiled"])
        self.assertEqual(self.timeline(assistant="A", folder="work"), [])
        self.assertEqual(self.timeline(unread=["target", "active"]), [])
        matching = self.timeline(assistant="A", folder="work", unread=["active"], show_sub_agents=True)
        self.assertEqual([(r["id"], r["parentConversationId"]) for r in matching], [("active", "target")])
        self.assertEqual(self.timeline(show_sub_agents=True)[0]["parentConversationId"], "other")
        search = self.db.execute(query("searchConversationsPaging"), {"searchText": "title"}).fetchall()
        self.assertEqual(len(search), 4)
        self.assertEqual(search[0]["parentConversationId"], "other")

    def test_sub_agent_visibility_also_applies_to_older_chats_latest_assistant_and_statuses(self):
        self.db.execute("UPDATE conversationentity SET parent_conversation_id = 'other' WHERE id IN ('active','target')")
        for show in (False, True):
            params = dict(start=7, created=False, assistantIds="A", showSubAgents=show, ids="target")
            self.assertEqual(bool(self.db.execute(query("hasOlderChats"), params).fetchone()[0]), show)
            latest = self.db.execute(query("getLatestConversationAssistantId"), params).fetchone()[0]
            self.assertEqual(latest, "A" if show else "B")
            owners = self.db.execute(query("observeUnarchivedOwners"), params).fetchall()
            self.assertEqual(len(owners), int(show))

    def test_timeline_sort_keeps_pins_and_groups(self):
        def ids(**kwargs):
            return [r["id"] for r in self.timeline(**kwargs)]

        self.assertEqual(ids(ascending=True), ["target", "active", "unfiled", "other"])
        self.assertEqual(ids(by_folder=True), ["target", "other", "active", "unfiled"])
        self.assertEqual(ids(by_folder=True, ascending=True), ["target", "unfiled", "active", "other"])
        self.assertEqual(ids(by_folder=True, start=7, unread=["active", "other"]), ["other"])

    def test_home_filter_intersections(self):
        def ids(*args, **kwargs):
            return [row["id"] for row in self.timeline(*args, **kwargs)]

        self.assertEqual(ids("A"), ["target", "unfiled", "active"])
        self.assertEqual(ids("A", ""), ["unfiled"])
        self.assertEqual(ids("A", "work", ["active", "active", "other"]), ["active"])
        self.assertEqual(ids(unread=[]), [])
        self.assertEqual(ids(unread=["other", "active"]), ["other", "active"])
        self.assertEqual(ids(created=True), ["target", "other", "unfiled", "active"])

    def test_roundtrip_changes_only_archive_flag_and_preserves_timeline(self) -> None:
        def snapshot() -> list[dict]:
            return [dict(row) for row in self.db.execute("SELECT * FROM conversationentity ORDER BY id")]

        original = snapshot()
        for archived in (True, False):
            with self.subTest(archived=archived):
                result = self.db.execute(query("updateArchiveStatus"), {"id": "target", "archived": archived})
                self.assertEqual(result.rowcount, 1)
                self.assertEqual(snapshot(), [
                    {**row, "is_archived": int(archived)} if row["id"] == "target" else row
                    for row in original
                ])
                params = {"sortByCreateTime": False, "assistantId": "A"}
                timeline = self.timeline()
                self.assertEqual([row["id"] for row in timeline], ["target", "other", "unfiled", "active"])
                self.assertEqual(timeline[0]["isArchived"], archived)
                drawer = self.db.execute(query("getLightConversationsOfAssistant"), params).fetchall()
                self.assertEqual([row["id"] for row in drawer], ["target", "unfiled", "active"])
                self.assertEqual(drawer[0]["isArchived"], archived)
                latest = self.db.execute(query("getFolderLatestActivity"), params).fetchone()
                self.assertEqual(latest["latestAt"], 6 if archived else 9)

    def test_direct_updates_cannot_change_an_archived_chat(self) -> None:
        self.db.execute(query("updateArchiveStatus"), {"id": "unfiled", "archived": True})
        for method, params in (("updateFolderId", {"folderId": "work"}), ("updateTodos", {"todos": "changed"})):
            with self.subTest(method=method):
                self.assertEqual(self.db.execute(query(method), dict(id="unfiled", **params)).rowcount, 0)
                self.assertEqual(self.db.execute(query(method), dict(id="active", **params)).rowcount, 1)

    def test_read_only_chat_retains_read_actions(self) -> None:
        page = (CHAT / "ChatPage.kt").read_text(encoding="utf-8")
        bottom_bar = page.split("bottomBar = {", 1)[1].split("\n            },", 1)[0]
        self.assertIn("val hasComposerBar = !reading && messagesVisible && canWrite && showChrome", page)
        self.assertIn("if (hasComposerBar) {", bottom_bar)
        self.assertIn("state.vm.conversationReady && !archived", page)
        self.assertIn("if (showChrome) ApprovalOverlay(", page)
        self.assertLess(page.index("ChatList("), page.index("if (!canWrite) return@Surface"))
        self.assertLess(page.index("if (!canWrite) return@Surface"), page.index("ChatFolderPickerSheet("))
        messages = (CHAT / "ChatList.kt").read_text(encoding="utf-8")
        self.assertIn("if (showTree && !archived)", messages)
        self.assertIn("archived && currentView == ChatPageView.TaskTree", page)
        for action in ("onEdit", "onDelete", "onTranslate", "onToolApproval", "onToolAnswer",
                       "onOpenAskUserSheet", "onToggleFavorite"):
            self.assertIn(f"{action} = {action}.takeUnless {{ archived }}", messages)
        injection = page.split("ChatInjectionMessages(", 1)[1].split("ChatMessageLayer(", 1)[0]
        self.assertIn("editable = canWrite && !generating", injection)
        self.assertIn("onClearOverride = { state.vm.updateConversationSystemPrompt(null) }", injection)
        self.assertNotIn("ConversationSystemPromptButton(", messages)
        self.assertIn("allowRegenerate = !conversation.isArchived", messages)
        self.assertIn("archivePreview.value.selectBranch", messages)
        self.assertIn("onShare = {", messages)
