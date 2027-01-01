"""Guards for the local receipt path. No Android build or model required."""
from pathlib import Path
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
MAIN = ROOT / "app/src/main"
APP = MAIN / "java/me/rerere/rikkahub"
AI = ROOT / "ai/src/main/java/me/rerere/ai"


class ContextInjectionReceiptTest(unittest.TestCase):
    def test_real_step_only_before_provider(self):
        factory = (APP / "data/ai/ChatRequestFactory.kt").read_text()
        step = factory.split("override suspend fun prepareStep", 1)[1].split(
            "override suspend fun previewStep", 1)[0]
        self.assertEqual(1, factory.count("onContextPrepared("))
        self.assertLess(step.index("val step = buildStep("), step.index("onContextPrepared("))
        self.assertLess(step.index("onContextPrepared("), step.index("return prepared"))
        loop = (AI / "agent/AgentLoop.kt").read_text().split("suspend fun generateStep()", 1)[1]
        self.assertLess(loop.index("hooks.prepareStep("), loop.index("stream(modelMessages"))
        self.assertLess(loop.index("hooks.prepareStep("), loop.index("generate(modelMessages"))
        service = (APP / "service/ChatService.kt").read_text()
        callback = service.split("onContextPrepared = { sources ->", 1)[1].split("pauseAfterTools =", 1)[0]
        self.assertLess(callback.index("receipt.prepared("), callback.index("saveTurnCheckpoint(session)"))
        self.assertIn("receipt.upsertReply(", service)
        self.assertIn("receipt?.upsertReply(", (APP / "service/ToolResultRecovery.kt").read_text())

    def test_only_source_metadata_and_never_a_model_tool(self):
        schema = (AI / "ui/ContextInjection.kt").read_text()
        self.assertIn("@Serializable", schema)
        self.assertEqual(["kind", "name", "path"], [line.strip().split()[1].rstrip(":")
                         for line in schema.splitlines() if line.strip().startswith("val ")])
        self.assertIn("val contextInjections: List<ContextInjection> = emptyList()",
                      (AI / "ui/Message.kt").read_text())
        factory = (APP / "data/ai/ChatRequestFactory.kt").read_text()
        self.assertIn("add(it.withoutContextInjections())", factory)
        self.assertNotIn('"context_injection"', factory)
        workspace = (APP / "data/ai/transformers/WorkspaceReminderTransformer.kt").read_text()
        self.assertIn("if (instructions.isNotEmpty()) record(", workspace)
        self.assertIn("WorkspacePathMask.ROOT + relative", workspace)
        self.assertIn("WorkspacePaths.relativeTo(workspaceDir(), it)", workspace)

    def test_existing_card_and_hint_are_shared_without_loading_gate(self):
        ui = (APP / "ui/components/message/ChatMessageTools.kt").read_text()
        receipt = ui.split("fun ContextInjectionReceipt(", 1)[1].split("fun ChainOfThoughtScope.InjectionToolStep", 1)[0]
        self.assertEqual(1, receipt.count("UIMessagePart.Tool("))
        self.assertIn("ChainOfThought(", receipt)
        self.assertIn("ChatMessageToolStep(tool = tool, receiptLabel = title)", receipt)
        dispatch = ui.split("fun ChainOfThoughtScope.ChatMessageToolStep(", 1)[1]
        self.assertLess(dispatch.index("receiptLabel != null && tool.toolName == CONTEXT_RECEIPT_TOOL"),
                        dispatch.index("ToolUIRegistry.resolve"))
        self.assertIn("InjectionHintText(text)", ui)
        self.assertIn("InjectionHintText(", (APP / "ui/components/ai/ChatInput.kt").read_text())
        chat = (APP / "ui/pages/chat/ChatList.kt").read_text()
        self.assertIn("message.role != MessageRole.ASSISTANT && message.contextInjections.isNotEmpty()", chat)
        self.assertIn("message.role == MessageRole.ASSISTANT && message.contextInjections.isNotEmpty()", chat)

    def test_localized_receipt_labels(self):
        for locale in ("values", "values-zh", "values-zh-rTW"):
            strings = ET.parse(MAIN / "res" / locale / "strings.xml").getroot()
            for key in ("chat_context_injected", "chat_context_workspace", "workspace_agent_md_global",
                        "assistant_page_memory", "assistant_page_time_reminder", "guidance_tool_label",
                        "todo_reminder_tool_label", "prompt_page_mode_injection_tab", "prompt_page_lorebook_tab"):
                matches = strings.findall(f"string[@name='{key}']")
                self.assertEqual(1, len(matches), (locale, key))
                self.assertTrue(matches[0].text, (locale, key))
                if key == "chat_context_injected":
                    self.assertEqual(1, matches[0].text.count("%1$s"))
