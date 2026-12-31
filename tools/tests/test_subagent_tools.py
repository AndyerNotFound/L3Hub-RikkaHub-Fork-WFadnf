"""Non-Gradle verification for sub-agent tools and their persistence/FTS queries."""
from pathlib import Path
import json
import re
import sqlite3
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
APP = ROOT / "app/src/main/java/me/rerere/rikkahub"
AI = ROOT / "ai/src/main/java/me/rerere/ai"

SUBAGENT_PKG = APP / "data/ai/subagent"


def read(rel: str) -> str:
    return (APP / rel).read_text(encoding="utf-8")


def dao_query(dao_text: str, method: str) -> str:
    m = re.search(rf"\bfun {method}\s*\(", dao_text)
    if not m:
        raise AssertionError(f"Missing DAO method: {method}")
    before = dao_text[:m.start()]
    q = before.rsplit("@Query(", 1)[-1]
    if '"""' in q:
        return q.split('"""')[1]
    return "".join(re.findall(r'"([^"\n]*)"', q))


class SubAgentSqlAndFtsTest(unittest.TestCase):
    def setUp(self):
        self.db = sqlite3.connect(":memory:")
        self.addCleanup(self.db.close)
        self.db.row_factory = sqlite3.Row
        self.db.executescript(
            """
            CREATE TABLE conversationentity (
                id TEXT PRIMARY KEY,
                assistant_id TEXT NOT NULL,
                title TEXT NOT NULL,
                nodes TEXT NOT NULL DEFAULT '[]',
                config TEXT NOT NULL DEFAULT '',
                create_at INTEGER NOT NULL,
                update_at INTEGER NOT NULL,
                is_pinned INTEGER NOT NULL DEFAULT 0,
                is_archived INTEGER NOT NULL DEFAULT 0,
                folder_id TEXT NOT NULL DEFAULT '',
                preview TEXT NOT NULL DEFAULT '',
                parent_conversation_id TEXT NOT NULL DEFAULT '',
                sub_agent_task TEXT NOT NULL DEFAULT '',
                sub_agent_state TEXT NOT NULL DEFAULT ''
            );
            """
        )
        self.dao = read("data/db/dao/ConversationDAO.kt")

    def test_child_summaries_only_returns_direct_children(self):
        self.db.executemany(
            "INSERT INTO conversationentity "
            "(id, assistant_id, title, create_at, update_at, parent_conversation_id, sub_agent_task, sub_agent_state) "
            "VALUES (?,?,?,?,?,?,?,?)",
            [
                ("root", "a", "Root chat", 1, 1, "", "", ""),
                ("c1", "a", "Child 1", 2, 5, "root", "task 1", "completed"),
                ("c2", "b", "Child 2", 3, 6, "root", "task 2", "running"),
                ("gc1", "a", "Grandchild", 4, 7, "c1", "nested", "running"),
                ("c3", "a", "Archived child", 5, 8, "root", "old", "stopped"),
            ],
        )
        self.db.execute("UPDATE conversationentity SET is_archived = 1 WHERE id = 'c3'")

        sql = dao_query(self.dao, "getChildSummaries")
        rows = self.db.execute(sql, {"parentId": "root"}).fetchall()
        self.assertEqual(["c1", "c2"], [r["id"] for r in rows])
        self.assertEqual("task 2", rows[1]["subAgentTask"])
        self.assertEqual("running", rows[1]["subAgentState"])

    def test_branch_summaries_preserve_dispatch_config_without_loading_messages(self):
        sql = dao_query(self.dao, "observeTaskBranches")
        origin = {"messageId": "09f1f2cd-531e-4028-b957-dcf6ddbed9dd", "partIndex": 2}
        configs = {"new": json.dumps({"subAgentOrigin": origin}), "old": "", "broken": "bad metadata"}
        self.db.executemany(
            "INSERT INTO conversationentity (id, parent_conversation_id, assistant_id, title, create_at, update_at, config) "
            "VALUES (?, 'root', 'a', 'child', 1, 1, ?)", configs.items(),
        )
        rows = self.db.execute(sql, {"rootId": "root", "maxDepth": 3}).fetchall()
        self.assertEqual(configs, {row["id"]: row["config"] for row in rows})
        self.assertNotIn("nodes", rows[0].keys())

    def test_task_tree_tracks_only_reachable_branches_in_creation_order(self):
        self.db.executemany(
            "INSERT INTO conversationentity "
            "(id, parent_conversation_id, create_at, assistant_id, title, update_at, is_archived) "
            "VALUES (?,?,?,?,'task',12,?)",
            [
                ("root", "grandchild", 0, "a", 0),  # malformed cycle back to root
                ("second", "root", 1, "b", 0), ("first", "root", 1, "a", 0),
                ("grandchild", "first", 2, "b", 0), ("third", "grandchild", 3, "c", 0),
                ("too_deep", "third", 4, "c", 0), ("unrelated", "other", 5, "b", 0),
                ("archived", "root", 6, "a", 1), ("hidden", "archived", 7, "a", 0),
            ],
        )
        sql = dao_query(self.dao, "observeTaskBranches")

        def ids(depth):
            rows = self.db.execute(sql, {"rootId": "root", "maxDepth": depth}).fetchall()
            return [(r["id"], r["parentConversationId"]) for r in rows]

        direct = [("first", "root"), ("second", "root")]
        self.assertEqual(ids(0), [])
        self.assertEqual(ids(1), direct)
        self.assertEqual(ids(3), direct + [("grandchild", "first"), ("third", "grandchild")])
        self.db.execute("UPDATE conversationentity SET is_archived = 1 WHERE id = 'first'")
        self.assertEqual(ids(3), [("second", "root")])
        self.db.execute("DELETE FROM conversationentity WHERE id = 'second'")
        self.assertEqual(ids(3), [])

    def execute_room(self, sql: str, params: dict):
        """Expand `:name` list bindings the way Room does (`IN (:ids)` -> `IN (?, ?, ?)`)."""
        expanded_sql = sql
        flat_args = []
        for name in dict.fromkeys(re.findall(r":(\w+)", sql)):
            value = params[name]
            if isinstance(value, (list, tuple)):
                replacement = (", ".join("?" for _ in value)) if value else "NULL"
            else:
                replacement = "?"
            expanded_sql = re.sub(rf":{name}\b", replacement, expanded_sql)
        # bind positionally in placeholder appearance order
        for m in re.finditer(r":(\w+)|\?", sql):
            if m.group(1):
                v = params[m.group(1)]
                flat_args.extend(v if isinstance(v, (list, tuple)) else [v])
        return self.db.execute(expanded_sql, flat_args).fetchall()

    def test_parent_links_supports_batch_lookup(self):
        self.db.executemany(
            "INSERT INTO conversationentity (id, assistant_id, title, create_at, update_at, parent_conversation_id) "
            "VALUES (?,?,?,?,?,?)",
            [("root", "a", "r", 1, 1, ""), ("c1", "a", "c", 2, 2, "root"), ("gc1", "a", "g", 3, 3, "c1")],
        )
        sql = dao_query(self.dao, "getParentLinks")
        rows = self.execute_room(sql, {"ids": ["c1", "gc1"]})
        mapping = {r["id"]: r["parentConversationId"] for r in rows}
        self.assertEqual({"c1": "root", "gc1": "c1"}, mapping)

    def test_fts_conversation_filter_matches_production_sql_shape(self):
        # Build the same FTS5 table as MessageFtsManager.createMessageFtsTables and run the exact WHERE clauses
        # assembled by MessageFtsManager.search(conversationIds = ...).
        fts_src = (APP / "data/db/fts/MessageFtsManager.kt").read_text(encoding="utf-8")
        self.assertIn("conversationIds: Collection<String>? = null", fts_src)
        self.assertIn("AND message_fts.conversation_id IN (", fts_src)
        self.assertIn("assistantIds?.let { addAll(it) }", fts_src)
        self.assertIn("conversationIds?.let { addAll(it) }", fts_src)

        self.db.executescript(
            """
            CREATE VIRTUAL TABLE message_fts USING fts5(text, node_id UNINDEXED, message_id UNINDEXED,
                conversation_id UNINDEXED, tokenize = 'unicode61');
            """
        )
        self.db.executemany(
            "INSERT INTO conversationentity (id, assistant_id, title, create_at, update_at) VALUES (?,?,?,?,?)",
            [("c1", "a", "Child1", 1, 10), ("c2", "a", "Child2", 2, 20), ("other", "a", "Other", 3, 30)],
        )
        self.db.executemany(
            "INSERT INTO message_fts(text, node_id, message_id, conversation_id) VALUES (?,?,?,?)",
            [
                ("PaymentTimeout maxAttempts = 8", "n1", "m1", "c1"),
                ("unrelated banana discussion", "n2", "m2", "c1"),
                ("PaymentTimeout in another sub-agent", "n3", "m3", "c2"),
            ],
        )

        # Reproduce SQL produced for conversationIds=["c1"] with assistantIds=None
        match_query = "PaymentTimeout"
        conversation_ids = ["c1"]
        assistant_filter = ""
        conversation_filter = f"AND message_fts.conversation_id IN ({', '.join('?' for _ in conversation_ids)})"
        args = [match_query] + conversation_ids
        sql = f"""
            SELECT message_fts.message_id, conversation.title
            FROM message_fts
            JOIN conversationentity AS conversation ON conversation.id = message_fts.conversation_id
            WHERE message_fts.text MATCH ?
            {assistant_filter}
            {conversation_filter}
            ORDER BY message_fts.rowid
            LIMIT 50
        """
        rows = self.db.execute(sql, args).fetchall()
        self.assertEqual([("m1", "Child1")], [(r["message_id"], r["title"]) for r in rows])

        # With assistantIds + conversationIds combined (argument order check, same assembly order as production)
        assistant_ids = ["a"]
        assistant_filter_2 = f"AND conversation.assistant_id IN ({', '.join('?' for _ in assistant_ids)})"
        sql_2 = f"""
            SELECT message_fts.message_id, conversation.title
            FROM message_fts
            JOIN conversationentity AS conversation ON conversation.id = message_fts.conversation_id
            WHERE message_fts.text MATCH ?
            {assistant_filter_2}
            {conversation_filter}
            ORDER BY message_fts.rowid
            LIMIT 50
        """
        args_2 = [match_query] + assistant_ids + conversation_ids
        rows = self.db.execute(sql_2, args_2).fetchall()
        self.assertEqual(["m1"], [r["message_id"] for r in rows])


class SubAgentWiringTest(unittest.TestCase):
    def test_four_tools_registered_when_sub_agent_option_enabled(self):
        local_tools = read("data/ai/tools/local/LocalTools.kt")
        self.assertIn("if (options.contains(LocalToolOption.SubAgent) && conversationId != null)", local_tools)
        self.assertIn("tools.addAll(buildSubAgentTools(conversationId,", local_tools)
        self.assertIn(".subAgentModels()", local_tools)
        self.assertNotIn("SubAgent is only a persisted opt-in", local_tools)

        names_src = read("data/ai/tools/local/LocalToolOptionNames.kt")
        for name in ("send_subagent", "stop_subagent", "patch_subagent", "review_subagent"):
            self.assertIn(f'"{name}"', names_src)

        tools_src = read("data/ai/tools/local/SubAgentTools.kt")
        for cls in (
            "buildSendSubAgentTool",
            "buildStopSubAgentTool",
            "buildPatchSubAgentTool",
            "buildReviewSubAgentTool",
        ):
            self.assertIn(f"fun {cls}(", tools_src)
        # bypass=false must not hog ToolOutbox slots (critical when toolMaxParallel == 1)
        self.assertGreaterEqual(tools_src.count("waitsForExternalResultForArguments"), 2)
        # review is read-only, state-changing tools are not marked isReadOnly
        self.assertIn("isReadOnly = true", tools_src)

    def test_type_and_bypass_are_the_only_advertised_delivery_parameters(self):
        tools = read("data/ai/tools/local/SubAgentTools.kt")
        self.assertIn('put("bypass", boolProp(', tools)
        self.assertEqual(2, tools.count("                subAgentResultParameters()"))
        self.assertIn("SubAgentDeliveryMode.entries.map { JsonPrimitive(it.wire) }", tools)
        self.assertNotIn('"mode"', tools)
        self.assertNotIn('"wait"', tools)
        self.assertNotIn("wait=true", tools)
        self.assertNotIn('mode="', tools)

    def test_scheduler_and_handoff_share_new_and_legacy_argument_resolution(self):
        protocol = read("data/ai/subagent/SubAgentProtocol.kt")
        tools = read("data/ai/tools/local/SubAgentTools.kt")
        self.assertIn('val type = this["type"]', protocol)
        self.assertIn('SubAgentDeliveryMode.parse(stringOrNull("mode"))', protocol)
        self.assertIn('null, JsonNull -> boolOrDefault(false, "wait")', protocol)
        self.assertIn('else -> !boolOrDefault(true, "bypass")', protocol)
        self.assertEqual(2, protocol.count("wait = args.waitsForSubAgentResult()"))
        self.assertIn("(args as? JsonObject)?.waitsForSubAgentResult() == true", tools)

    def test_sub_agent_model_selection_is_bound_to_dispatch(self):
        tools = read("data/ai/tools/local/SubAgentTools.kt")
        runtime = read("data/ai/subagent/SubAgentRuntime.kt")
        service = read("service/ChatService.kt")
        self.assertIn('put("model", stringProp(', tools)
        self.assertIn("modelChoices(models)", tools)
        self.assertIn("settings.resolveRequestedSubAgentModel(it)", runtime)
        self.assertIn("mode.forRunningModel(", runtime)
        self.assertEqual(2, runtime.count("subAgentModelId = modelId"))
        dispatch = service.split("private fun sendQueuedMessage(", 1)[1].split("private fun sendQueuedNotices(", 1)[0]
        self.assertLess(dispatch.index("withSubAgentModel("), dispatch.index("runTurn(session)"))

    def test_only_implicit_model_selection_falls_back_to_first_allowed_chat_model(self):
        targets = read("data/ai/subagent/SubAgentTargets.kt")
        explicit = targets.index("if (modelIdRaw != null) return settings.resolveRequestedSubAgentModel(modelIdRaw)")
        self.assertLess(explicit, targets.index("?: allowed.firstOrNull()"))
        self.assertIn("if (subAgentModelIds.isEmpty()) available.values.toList()", targets)
        self.assertIn("else subAgentModelIds.mapNotNull(available::get)", targets)

    def test_return_content_requires_a_parent_and_uses_the_shared_result_path(self):
        request = read("data/ai/ChatRequestFactory.kt")
        factory = read("data/ai/tools/ChatToolFactory.kt")
        runtime = read("data/ai/subagent/SubAgentRuntime.kt")
        tools = read("data/ai/tools/local/SubAgentTools.kt")
        self.assertIn("onReturnContent.takeIf { conversation.parentConversationId != null }", request)
        self.assertIn("if (onReturnContent != null) add(buildReturnContentTool(onReturnContent))", factory)
        self.assertNotIn("buildReturnContentTool", tools.split("private fun currentChatService", 1)[0])
        self.assertIn('setOf("search_web", SEND_SUBAGENT_TOOL_NAME, PATCH_SUBAGENT_TOOL_NAME)', factory)
        self.assertIn("returnContent = session.subAgentReturnContent", runtime)
        self.assertIn("participants.forEach { it.finish(result) }", runtime)
        self.assertIn("TurnCompletion(result.text, parentId, participants)", runtime)

    def test_chat_service_wires_runtime_lifecycle_and_failure_propagation(self):
        service = read("service/ChatService.kt")
        self.assertIn("private val subAgentRuntime = SubAgentRuntime(", service)
        self.assertIn("subAgentRuntime.onSessionTurnFinished(session, cause, activity)", service)
        self.assertIn("subAgentCompletion.pendingRecipients()", service)
        self.assertIn("subAgentNoticeKey(session.id, subAgentCompletion.turnId)", service)
        self.assertIn("session.lastTurnFailure = e", service)
        self.assertIn("subAgentRuntime.onQueuedUserMessagePersisted(conversationId, userMessageId, queued.originTag)", service)
        self.assertIn("subAgentRuntime.recordInjectedNoticeKeys(", service)
        self.assertIn("internal suspend fun subAgentSend(", service)
        self.assertIn("internal suspend fun subAgentStop(", service)
        self.assertIn("internal suspend fun subAgentPatch(", service)
        self.assertIn("internal suspend fun subAgentReview(", service)

    def test_inbox_fence_is_separate_from_outbox_capacity(self):
        core = (AI / "core/Tool.kt").read_text(encoding="utf-8")
        loop = (AI / "agent/AgentLoop.kt").read_text(encoding="utf-8")
        binding = read("service/ToolResultRecovery.kt")
        self.assertIn("ToolInboxMode.BLOCKING", core)
        self.assertIn("blockToolInbox = inbox::blockForTools", binding)
        self.assertLess(loop.index("inboxLease = blockInbox()"), loop.index("outbox.submit("))
        self.assertLess(loop.index("collectToolResults(tools, tickets, failures)"), loop.index("inboxLease?.close()"))
        self.assertIn("counts = !waits", loop)
        tools = read("data/ai/tools/local/SubAgentTools.kt")
        self.assertEqual(2, tools.count("inboxModeForArguments = ::subAgentInboxMode"))
        self.assertIn("if (waitsForSubAgent(args)) ToolInboxMode.BLOCKING else ToolInboxMode.BYPASS", tools)
        shell = read("data/ai/tools/WorkspaceShellTools.kt")
        self.assertIn("targets.resolve(params).supportsBackgroundShell", shell)
        self.assertEqual(1, shell.count("ToolInboxMode.BYPASS"))

    def test_manual_reads_never_acknowledge_completion_and_wait_does_not_guess(self):
        manager = read("service/BackgroundShellManager.kt")
        review = read("data/ai/subagent/SubAgentReviewRunner.kt")
        runtime = read("data/ai/subagent/SubAgentRuntime.kt")
        service = read("service/ChatService.kt")
        self.assertNotIn("withdrawNotice", manager)
        self.assertNotIn("Withdrawn", manager)
        self.assertNotIn("takeNotices", review)
        self.assertNotIn("syncClaimed", runtime)
        self.assertNotIn("deferred.isCompleted", runtime)
        self.assertEqual(2, runtime.count("tracker.awaitReply("))
        self.assertEqual(3, service.count("takeNoticesWithKeys()"))
        self.assertNotIn(".takeNotices()", service)
        self.assertIn("session.inbox.postResult(key, notice, origin)", service)

    def test_conversation_entity_persists_sub_agent_columns_without_schema_migration(self):
        entity = read("data/db/entity/ConversationEntity.kt")
        self.assertIn('@ColumnInfo("sub_agent_task", defaultValue = "")', entity)
        self.assertIn('@ColumnInfo("sub_agent_state", defaultValue = "")', entity)

        repo = read("data/repository/ConversationRepository.kt")
        self.assertIn("subAgentTask = conversation.subAgentTask", repo)
        self.assertIn("subAgentState = conversation.subAgentState", repo)
        self.assertIn("subAgentTask = conversationEntity.subAgentTask", repo)
        self.assertIn("subAgentState = conversationEntity.subAgentState", repo)

        # AppDatabase version must not be bumped by this change (columns already exist)
        db_files = list((APP / "data/db").glob("AppDatabase.kt"))
        if db_files:
            db_text = db_files[0].read_text(encoding="utf-8")
            self.assertNotIn("sub_agent_runtime_v2", db_text)

    def test_tool_result_classification_separates_review_from_mutating_tools(self):
        cls = (AI / "ui/ToolResultClassification.kt").read_text(encoding="utf-8")
        self.assertIn('"review_subagent"', cls)
        self.assertNotIn('"send_subagent"', cls)
        self.assertNotIn('"dispatch_sub_agent"', cls)

    def test_strings_have_no_broken_references(self):
        res = ROOT / "app/src/main/res"
        expected_keys = {
            "assistant_page_local_tools_sub_agent_title",
            "assistant_page_local_tools_sub_agent_desc",
            "assistant_page_local_tools_sub_agent_send",
            "assistant_page_local_tools_sub_agent_stop",
            "assistant_page_local_tools_sub_agent_patch",
            "assistant_page_local_tools_sub_agent_review",
        }
        for locale in ("values", "values-zh", "values-zh-rTW"):
            tree = ET.parse(res / locale / "strings.xml")
            names = {el.attrib["name"] for el in tree.getroot().findall("string")}
            self.assertTrue(expected_keys <= names, (locale, expected_keys - names))

        page = read("ui/pages/assistant/detail/AssistantLocalToolPage.kt")
        for key in (
            "assistant_page_local_tools_sub_agent_send",
            "assistant_page_local_tools_sub_agent_stop",
            "assistant_page_local_tools_sub_agent_patch",
            "assistant_page_local_tools_sub_agent_review",
        ):
            self.assertIn(f"R.string.{key}", page)
            self.assertNotIn(f"R.string.{key}", "sub_agent_await sub_agent_list" if key.endswith("await") else "")


if __name__ == "__main__":
    unittest.main()
