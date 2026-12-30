"""Executable model of the sub-agent runtime invariants (mirrors SubAgentRuntime logic).

Verifies the state machine invariants that are painful to reproduce manually on a phone:
- interrupt cancels active turn, pauses briefly, flushes dangling tool calls, starts new turn first
- interject into running turn injects via Notice without killing running tools, and wait=true resolves
  against the turn that actually consumed that Notice
- interject into idle/approval-blocked sub-agent starts a new turn immediately (no approval deadlock)
- queue appends after current turn and existing queued items, never interrupts
- stop cancels jobs, pauses inbox, kills background tasks, withdraws unconsumed interject notices
- patch resumes stopped/interrupted/crashed/failed/approval-blocked sub-agents without malformed history
- wait=true timeout lets the late result still arrive asynchronously via parent notice
"""
from __future__ import annotations

from collections import deque
from dataclasses import dataclass, field
import unittest


@dataclass
class ToolCall:
    name: str
    executed: bool = False
    pending_approval: bool = False


@dataclass
class Message:
    role: str
    text: str
    tools: list[ToolCall] = field(default_factory=list)
    is_checkpoint: bool = False


@dataclass
class InboxMsg:
    id: int
    text: str
    tag: str | None = None
    model: str | None = None


@dataclass
class Notice:
    key: str
    text: str


class SubAgentModel:
    def __init__(self, cid: str = "child-1"):
        self.cid = cid
        self.model = "default"
        self.return_content: str | None = None
        self.parent_id = "root"
        self.history: list[Message] = []
        self.queue: deque[InboxMsg] = deque()
        self.notices: dict[str, Notice] = {}
        self.inbox_paused = False
        self.job_active = False
        self.approval_pending = False
        self.stored_state = ""
        self.cancelled_turns = 0
        self.bg_tasks_running = 0
        self.generation_step = 0  # tool batches completed in current turn
        self.next_inbox_id = 1
        self.current_turn_tag: str | None = None
        self.consumed_notice_keys: list[str] = []
        self.turn_tags: dict[int, str] = {}  # placeholder index marker -> tag
        self.interject_tags: dict[str, str] = {}
        self.direct_run_tags: dict[str, str] = {}
        self.trackers: dict[str, dict] = {}
        self.parent_notices: list[str] = []
        self.pending_handoffs: list[tuple[list[str], str]] = []

    # ---- helpers ----

    def _settle_tools(self) -> None:
        for m in self.history:
            for t in m.tools:
                if not t.executed:
                    t.executed = True
                    t.pending_approval = False
        self.approval_pending = False

    def _drop_empty_assistant(self) -> None:
        self.history = [m for m in self.history if not (m.role == "assistant" and not m.text and not m.tools)]

    def can_dispatch(self) -> bool:
        return self.job_active is False and not self.approval_pending and not self.inbox_paused

    def dispatch_inbox(self) -> None:
        while self.can_dispatch() and (self.queue or self.notices):
            if self.queue:
                item = self.queue.popleft()
                if item.model is not None:
                    self.model = item.model
                if self.notices:
                    keys = list(self.notices.keys())
                    self.consumed_notice_keys.extend(keys)
                    self.notices.clear()
                self.history.append(Message("user", item.text))
                idx = len(self.history) - 1
                self.turn_tags[idx] = item.tag or ""
                if item.tag:
                    self.current_turn_tag = item.tag
                self.job_active = True
                self.generation_step = 0
                return
            else:
                keys = list(self.notices.keys())
                self.consumed_notice_keys.extend(keys)
                joined = "\n".join(n.text for n in self.notices.values())
                self.notices.clear()
                self.history.append(Message("user", joined))
                self.job_active = True
                self.generation_step = 0
                return

    # ---- execution of a turn ----

    def run_tool_batch(self) -> None:
        """Simulate one agent step: take pending notices before calling the model / executing tools."""
        if not self.job_active:
            return
        if self.notices:
            for key in list(self.notices.keys()):
                self.consumed_notice_keys.append(key)
                self.history.append(Message("user", self.notices[key].text, is_checkpoint=False))
            self.notices.clear()
        # Model emits one tool call
        last_assistant = self.history[-1] if self.history and self.history[-1].role == "assistant" else None
        if last_assistant is None:
            last_assistant = Message("assistant", "")
            self.history.append(last_assistant)
        last_assistant.tools.append(ToolCall("workspace_shell", executed=True))
        self.generation_step += 1

    def finish_turn(self, answer: str = "done", cause: str | None = None, error: str | None = None) -> None:
        if self.job_active and self.history and self.history[-1].role == "assistant":
            self.history[-1].text = answer
        self.job_active = False

        explicitly_stopped = self.stored_state == "stopped"
        if error is not None:
            self.inbox_paused = True
            status = "failed"
        elif cause == "cancelled" and explicitly_stopped:
            status = "stopped"
        elif cause == "cancelled" and self.inbox_paused:
            status = "stopped"
        elif cause == "cancelled":
            status = "interrupted"
        elif self.approval_pending:
            status = "awaiting_approval"
        elif self.queue and not self.inbox_paused:
            status = "queued"
        else:
            status = "completed"
        self.stored_state = status

        # Runtime settlement (mirrors SubAgentRuntime.onSessionTurnFinished)
        interject_tags = []
        for key in self.consumed_notice_keys:
            tag = self.interject_tags.pop(key, None)
            if tag:
                interject_tags.append(tag)
        self.consumed_notice_keys.clear()

        primary_tag = self.current_turn_tag
        self.current_turn_tag = None
        direct_tag = self.direct_run_tags.pop(self.cid, None)

        tags = list(dict.fromkeys(t for t in [primary_tag, direct_tag, *interject_tags] if t))
        if error is not None:
            result = error or "Sub-agent operation failed."
        elif self.approval_pending:
            result = "Sub-agent is waiting for tool approval."
        elif self.return_content is not None:
            result = self.return_content
        else:
            result = answer if answer.strip() else "Sub-agent returned no text."
        self.return_content = None
        for tag in tags:
            self._complete_tracker(tag, None if cause == "cancelled" else result)
        if cause != "cancelled":
            self.pending_handoffs.append((tags, result))
            self._route_completed()
        self.dispatch_inbox()

    def _route_completed(self) -> None:
        pending = []
        for tags, result in self.pending_handoffs:
            decisions = [self.trackers[tag]["accepted"] for tag in tags]
            if True in decisions:
                continue  # A synchronous receipt for this caller already carries the answer.
            if None in decisions:
                pending.append((tags, result))
            else:
                self.parent_notices.append(result)
        self.pending_handoffs = pending

    def _complete_tracker(self, tag: str, value: str | None) -> None:
        tr = self.trackers.get(tag)
        if tr and not tr["completed"]:
            tr["completed"] = True
            tr["value"] = value

    # ---- tool entrypoints (mirror SubAgentRuntime public operations) ----

    def send(self, message: str, mode: str = "interject", wait: bool = False, model: str | None = None) -> str:
        if mode == "interject" and self.job_active and model is not None and model != self.model:
            mode = "queue"
        tag = f"tag-{len(self.trackers) + 1}"
        self.trackers[tag] = {"completed": False, "value": None, "accepted": None if wait else False}

        if mode == "interrupt":
            self.inbox_paused = True
            was_running = self.job_active
            self.job_active = False
            self.queue.clear()
            self.return_content = None
            self._settle_tools()
            self._drop_empty_assistant()
            if was_running:
                self.cancelled_turns += 1
            self.inbox_paused = False
            self.queue.appendleft(InboxMsg(self.next_inbox_id, message, tag, model))
            self.next_inbox_id += 1
            self.stored_state = "queued"
            self.dispatch_inbox()

        elif mode == "interject":
            if self.job_active:
                key = f"sub_agent_interject:{tag}"
                self.interject_tags[key] = tag
                self.notices[key] = Notice(key, message)
            else:
                if self.approval_pending:
                    self._settle_tools()
                self.inbox_paused = False
                self.queue.append(InboxMsg(self.next_inbox_id, message, tag, model))
                self.next_inbox_id += 1
                self.dispatch_inbox()

        elif mode == "queue":
            self.inbox_paused = False
            self.queue.append(InboxMsg(self.next_inbox_id, message, tag, model))
            self.next_inbox_id += 1
            if not self.approval_pending:
                self.dispatch_inbox()
        else:
            raise ValueError(mode)

        if wait:
            return self._wait_tag(tag, timeout=False)
        return self.cid

    def _wait_tag(self, tag: str, timeout: bool) -> str:
        tr = self.trackers[tag]
        # The waiter's actual outcome decides the route, even when completion raced it.
        if timeout:
            tr["accepted"] = False
            self._route_completed()
            return "Timed out waiting for sub-agent after 120s."
        if tr["completed"]:
            tr["accepted"] = True
            self._route_completed()
            return tr["value"] if tr["value"] is not None else "Sub-agent was stopped or interrupted."
        # Simulate pump loop until completion or turn boundary (test calls pump explicitly when not blocking)
        return f"WAITING:state={self.current_status()}"

    def stop(self, kill_background: bool = True, clear_queue: bool = True) -> None:
        self.inbox_paused = True
        was_running = self.job_active
        self.job_active = False
        self._settle_tools()
        if clear_queue:
            self.queue.clear()
        self.stored_state = "stopped"
        # withdraw unconsumed interject notices
        for key in list(self.notices.keys()):
            if key.startswith("sub_agent_interject:"):
                self.notices.pop(key)
                self.interject_tags.pop(key, None)
        if was_running:
            self.finish_turn(answer="", cause="cancelled")
        if kill_background:
            self.bg_tasks_running = 0

    def patch(self, instruction: str | None = None, retry_last: bool = False, approve_pending: bool = False) -> None:
        self.inbox_paused = True
        was_running = self.job_active
        self.job_active = False
        if was_running:
            # cancel running turn without explicit stop flag
            self.stored_state = "interrupted"
            self.finish_turn(answer="", cause="cancelled")

        for key in list(self.notices.keys()):
            if key.startswith("sub_agent_interject:"):
                self.notices.pop(key)
                self.interject_tags.pop(key, None)

        if retry_last:
            last_user_idx = max((i for i, m in enumerate(self.history) if m.role == "user" and not m.is_checkpoint), default=None)
            assert last_user_idx is not None, "no user turn to retry"
            self.history = self.history[: last_user_idx + 1]

        if approve_pending and self.approval_pending:
            # approve all pending -> settle? In production approvalState becomes Approved (not executed yet) and AgentLoop runs them
            self.approval_pending = False
            for m in self.history:
                for t in m.tools:
                    if t.pending_approval:
                        t.pending_approval = False
            direct = True
        else:
            self._settle_tools()
            if instruction:
                self.inbox_paused = False
                self.queue.append(InboxMsg(self.next_inbox_id, instruction, None))
                self.next_inbox_id += 1
                direct = False
            else:
                # bare resume: if last message is user or has resumable tools -> direct; else enqueue continuation
                last = self.history[-1] if self.history else None
                resumable = last is not None and last.role == "assistant" and any(t.pending_approval for t in last.tools)
                if resumable:
                    self.approval_pending = False
                    direct = True
                elif last is not None and last.role == "user":
                    direct = True
                else:
                    self.inbox_paused = False
                    self.queue.append(InboxMsg(self.next_inbox_id, "continue", None))
                    self.next_inbox_id += 1
                    direct = False

        self._drop_empty_assistant()
        self.inbox_paused = False
        self.stored_state = "queued"

        if direct:
            tag = f"direct-{len(self.trackers) + 1}"
            self.trackers[tag] = {"completed": False, "value": None, "accepted": None}
            self.direct_run_tags[self.cid] = tag
            self.current_turn_tag = tag
            self.job_active = True
        else:
            self.dispatch_inbox()

    def current_status(self) -> str:
        if self.job_active:
            return "running"
        if self.approval_pending:
            return "awaiting_approval"
        if self.queue and not self.inbox_paused:
            return "queued"
        if self.stored_state == "stopped" or self.inbox_paused:
            return "stopped"
        if self.stored_state in ("running", "queued", ""):
            return "interrupted" if self.history else "interrupted"
        return self.stored_state


class SubAgentRuntimeModelTest(unittest.TestCase):
    def test_switch_runs_on_the_requested_turn_not_when_enqueued(self):
        m = SubAgentModel()
        m.send("first", model="A")
        m.send("same turn", model="A")
        m.run_tool_batch()
        m.send("second", model="B", wait=True)
        m.send("third", mode="queue", model="C")
        m.send("inherit third", mode="queue")
        self.assertEqual(m.model, "A")
        self.assertEqual(len(m.queue), 3)
        m.finish_turn("A result")
        self.assertFalse(m.trackers["tag-3"]["completed"])
        self.assertEqual(m.model, "B")
        m.finish_turn("B result")
        self.assertEqual(m._wait_tag("tag-3", timeout=False), "B result")
        self.assertEqual(m.model, "C")
        m.finish_turn("C result")
        self.assertEqual(m.model, "C")
        self.assertEqual(m.cancelled_turns, 0)

    def test_return_override_replaces_body_once_for_sync_async_and_timeout(self):
        for route in ("sync", "async", "timeout"):
            for exact in ("  exact\n", "", '{"error":"data"}'):
                with self.subTest(route=route, exact=exact):
                    m = SubAgentModel()
                    m.send("first", wait=route != "async")
                    m.return_content = "obsolete"
                    m.run_tool_batch()
                    m.return_content = exact
                    if route == "timeout":
                        m._wait_tag("tag-1", timeout=True)
                    m.finish_turn("not the result")
                    if route == "sync":
                        self.assertEqual(m._wait_tag("tag-1", timeout=False), exact)
                    self.assertEqual(m.parent_notices, [] if route == "sync" else [exact])
                    m.send("second")
                    m.finish_turn("normal body")
                    self.assertEqual(m.parent_notices[-1], "normal body")

    def test_interrupt_changes_model_and_discards_prior_return_content(self):
        m = SubAgentModel()
        m.send("task", model="A")
        m.return_content = "discard"
        m.send("queued", model="B", mode="queue")
        m.send("replacement", model="C", mode="interrupt")
        self.assertEqual(m.model, "C")
        self.assertFalse(m.queue)
        m.finish_turn("replacement body")
        self.assertEqual(m.parent_notices, ["replacement body"])

    def test_queue_never_interrupts_and_runs_in_fifo_order(self):
        m = SubAgentModel()
        m.send("task A", mode="queue")
        self.assertTrue(m.job_active)
        m.run_tool_batch()
        m.send("task B", mode="queue")
        m.send("task C", mode="queue")
        self.assertTrue(m.job_active)
        self.assertEqual(m.cancelled_turns, 0)
        m.finish_turn("A done")
        self.assertEqual(m.history[-1].text, "task B")
        m.finish_turn("B done")
        self.assertEqual(m.history[-1].text, "task C")
        m.finish_turn("C done")
        self.assertEqual(m.current_status(), "completed")
        texts = [msg.text for msg in m.history if msg.role == "user"]
        self.assertEqual(texts, ["task A", "task B", "task C"])

    def test_interrupt_kills_current_turn_cancels_pending_tools_and_starts_immediately(self):
        m = SubAgentModel()
        m.send("wrong direction task", mode="queue")
        m.run_tool_batch()
        # Add an unexecuted pending tool on the last assistant message to simulate mid-step kill
        m.history[-1].tools.append(ToolCall("write_file", executed=False, pending_approval=True))
        m.approval_pending = False
        m.send("stop that, do THIS instead", mode="interrupt")

        self.assertTrue(m.job_active)
        self.assertEqual(m.cancelled_turns, 1)
        self.assertEqual(m.history[-1].text, "stop that, do THIS instead")
        # No unexecuted tool calls remain anywhere in history
        all_tools = [t for msg in m.history for t in msg.tools]
        self.assertTrue(all(t.executed for t in all_tools))
        self.assertEqual(m.current_status(), "running")

    def test_interject_into_running_turn_preserves_running_job_and_completes_waiter(self):
        m = SubAgentModel()
        m.send("long job", mode="queue")
        m.run_tool_batch()
        out = m.send("also include version number", mode="interject", wait=True)
        # Currently running: returns immediately with state running, Notice queued
        self.assertIn("WAITING", out)
        self.assertTrue(m.job_active, "interject must NOT kill the running turn")
        self.assertEqual(m.cancelled_turns, 0)

        # Next tool boundary consumes Notice and model finishes with combined answer
        m.run_tool_batch()
        m.finish_turn("long job done, version v1.2.3")
        self.assertIn("version v1.2.3", m._wait_tag("tag-2", timeout=False))
        self.assertEqual(m.parent_notices, [])
        # Interject notice was injected into current turn (not a new user msg): check interject_tags cleared
        self.assertEqual(m.interject_tags, {})

    def test_interject_idle_starts_immediately_even_when_blocked_on_approval(self):
        m = SubAgentModel()
        m.history.append(Message("assistant", "", tools=[ToolCall("shell", executed=False, pending_approval=True)]))
        m.approval_pending = True
        m.stored_state = "awaiting_approval"
        self.assertFalse(m.job_active)

        m.send("skip that approval and do this instead", mode="interject")
        self.assertTrue(m.job_active)
        self.assertFalse(m.approval_pending)
        self.assertEqual(m.history[-1].text, "skip that approval and do this instead")

    def test_stop_halts_everything_prevents_resurrection_and_patch_recovers(self):
        m = SubAgentModel()
        m.bg_tasks_running = 2
        m.send("runaway task", mode="queue")
        m.run_tool_batch()
        m.send("queued task 2", mode="queue")

        m.stop()
        self.assertEqual(m.current_status(), "stopped")
        self.assertEqual(m.bg_tasks_running, 0)
        self.assertEqual(len(m.queue), 0)
        # Even if a late background event tries to post a notice, inbox is paused so dispatch won't start
        m.notices["bg"] = Notice("bg", "background finished")
        m.dispatch_inbox()
        self.assertFalse(m.job_active, "stopped sub-agent must NOT resurrect from background notices")

        # Patch back to life with instruction
        m.patch(instruction="resume carefully, skip destructive steps")
        self.assertTrue(m.job_active)
        self.assertEqual(m.history[-1].text, "resume carefully, skip destructive steps")

    def test_patch_retry_last_drops_broken_attempt_and_preserves_user_instruction(self):
        m = SubAgentModel()
        m.send("write the report", mode="queue")
        m.finish_turn("half-baked report that failed")
        m.patch(retry_last=True)
        users = [msg.text for msg in m.history if msg.role == "user"]
        self.assertEqual(users, ["write the report"])
        self.assertTrue(m.job_active, "patch retry_last must immediately resume the last user message")
        m.finish_turn("clean report")
        self.assertEqual(m.current_status(), "completed")

    def test_patch_crash_recovery_clears_dangling_tools_across_history(self):
        m = SubAgentModel()
        # Simulate process killed mid-turn: persisted state is 'running', no job, dangling tool call
        m.history.append(Message("user", "task 1"))
        m.history.append(
            Message("assistant", "", tools=[ToolCall("workspace_shell", executed=False, pending_approval=True)])
        )
        m.history.append(Message("user", "queued before crash"))
        m.history.append(
            Message("assistant", "", tools=[ToolCall("other_tool", executed=False)])
        )
        m.stored_state = "running"
        self.assertEqual(m.current_status(), "interrupted")
        self.assertFalse(m.job_active)

        m.patch(instruction="continue from what survived")
        tools = [t for msg in m.history for t in msg.tools]
        self.assertTrue(all(t.executed for t in tools), "unexecuted tool_use must never be sent to provider")
        self.assertTrue(m.job_active)

    def test_async_result_arrives_via_parent_notice_and_sync_wait_does_not_duplicate(self):
        m = SubAgentModel()
        self.assertEqual(m.send("async task", mode="queue", wait=False), m.cid)
        m.run_tool_batch()
        m.finish_turn("async answer")
        self.assertEqual(m.parent_notices, ["async answer"])

        # Now simulate sync wait completing within timeout
        m2 = SubAgentModel()
        m2.send("sync task", mode="queue", wait=True)
        m2.finish_turn("sync answer")
        self.assertEqual(m2._wait_tag("tag-1", timeout=False), "sync answer")
        self.assertEqual(m2.parent_notices, [])
        self.assertEqual(m2.pending_handoffs, [])

    def test_error_replaces_partial_output_for_both_routes(self):
        for wait in (False, True):
            with self.subTest(wait=wait):
                m = SubAgentModel()
                m.send("task", wait=wait)
                m.run_tool_batch()
                m.return_content = "also do not forward"
                m.finish_turn("do not forward", error="request failed\nHTTP 503")
                if wait:
                    self.assertEqual(m._wait_tag("tag-1", timeout=False), "request failed\nHTTP 503")
                self.assertEqual(m.parent_notices, [] if wait else ["request failed\nHTTP 503"])
                self.assertEqual(m.pending_handoffs, [])

    def test_timeout_on_either_side_of_completion_delivers_once(self):
        for timeout_first in (True, False):
            with self.subTest(timeout_first=timeout_first):
                m = SubAgentModel()
                m.send("task", wait=True)
                if timeout_first:
                    m._wait_tag("tag-1", timeout=True)
                m.finish_turn("late")
                if not timeout_first:
                    self.assertEqual(m.parent_notices, [])
                    m._wait_tag("tag-1", timeout=True)
                m._route_completed()
                self.assertEqual(m.parent_notices, ["late"])
                self.assertEqual(m.pending_handoffs, [])

    def test_late_interjection_does_not_claim_the_previous_round(self):
        m = SubAgentModel()
        m.send("first", mode="queue")
        m.run_tool_batch()
        m.send("next", mode="interject", wait=True)
        m.finish_turn("first result")  # no injection boundary after the interjection
        self.assertEqual(m.parent_notices, ["first result"])
        self.assertFalse(m.trackers["tag-2"]["completed"])
        m.finish_turn("second result")
        self.assertEqual(m._wait_tag("tag-2", timeout=False), "second result")
        self.assertEqual(m.parent_notices, ["first result"])


if __name__ == "__main__":
    unittest.main()
