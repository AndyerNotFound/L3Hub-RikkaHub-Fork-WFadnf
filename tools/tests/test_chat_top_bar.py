"""Non-compiling guards for the folder-only chat top bar.

These source checks complement, but do not replace, Compose UI tests and Kotlin
compilation in the approved toolchain.
"""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[2]
UI = ROOT / "app/src/main/java/me/rerere/rikkahub/ui"
CHAT = UI / "pages/chat"


class ChatTopBarTest(unittest.TestCase):
    def test_top_bar_has_no_model_selection_ui_or_callback(self):
        source = (CHAT / "ChatTopBar.kt").read_text(encoding="utf-8")
        self.assertNotRegex(
            source,
            r"\b(?:Model|chatModel|onShowModelPicker|AutoAIIcon|"
            r"ModelSelectorButton|ChatInputModelPill|ModelListContent)\b",
        )
        page = (CHAT / "ChatPage.kt").read_text(encoding="utf-8")
        call = page.split("TopBar(", 1)[1].split("if (quotaProvider", 1)[0]
        self.assertNotIn("chatModel =", call)
        self.assertNotIn("onShowModelPicker =", call)

    def test_folder_pill_does_not_depend_on_a_selected_model(self):
        source = (CHAT / "ChatTopBar.kt").read_text(encoding="utf-8")
        title = source.split("title = {", 1)[1].split("navigationIcon =", 1)[0]
        self.assertRegex(title, r"if \(!threePane\)\s*\{\s*ChatFolderPill\(")
        for argument in (
            "folderId = folderId,",
            "folders = folders,",
            "onSelectFolder = onSelectFolder,",
            "onCreateFolder = onCreateFolder,",
        ):
            self.assertIn(argument, title)

    def test_folder_only_capsule_has_no_leftover_separator(self):
        source = (CHAT / "ChatTopBar.kt").read_text(encoding="utf-8")
        pill = source.split("private fun ChatFolderPill(", 1)[1].split(
            "private fun ChatFolderMenu(", 1
        )[0]
        self.assertIn("ChatCapsule(", pill)
        self.assertIn("modifier = modifier.height(TopBarButtonSize),", pill)
        self.assertNotIn("ChatCapsuleDivider()", pill)
        self.assertIn(".padding(horizontal = 8.dp)", pill)
        self.assertIn(".clickable { menuExpanded = true }", pill)
        self.assertIn("folder?.name ?: stringResource(R.string.chat_page_folder_unfiled)", pill)
        self.assertIn("maxLines = 1,", pill)
        self.assertIn("overflow = TextOverflow.Ellipsis,", pill)
        self.assertRegex(
            pill,
            r"onSelect = \{ selected ->\s*menuExpanded = false\s*onSelectFolder\(selected\)",
        )
        self.assertRegex(
            pill,
            r"onCreateFolder = \{\s*menuExpanded = false\s*onCreateFolder\(\)",
        )

    def test_page_keeps_folder_actions_wired(self):
        page = (CHAT / "ChatPage.kt").read_text(encoding="utf-8")
        call = page.split("TopBar(", 1)[1].split("if (quotaProvider", 1)[0]
        for argument in (
            "folderId = state.folderId,",
            "folders = conversationFolders,",
            "onSelectFolder = state.vm::updateFolder,",
            "onCreateFolder = { showCreateFolderDialog = true },",
        ):
            self.assertIn(argument, call)

    def test_input_keeps_model_selection_in_both_layouts(self):
        source = (UI / "components/ai/ChatInput.kt").read_text(encoding="utf-8")
        self.assertIn("ChatInputModelPill(", source)
        self.assertIn("showReasoningPicker = true", source)
        self.assertIn("modelListState.open()", source)
        self.assertIn("ModelSelectorButton(", source)
        self.assertRegex(
            source,
            r"ModelSelectorButton\(\s*state = modelListState,",
        )
        self.assertRegex(
            source,
            r"ModelListSheet\(\s*state = modelListState,\s*onSelect = onUpdateChatModel,",
        )

    def test_landscape_side_pane_keeps_model_selection(self):
        source = (CHAT / "ChatPaneHost.kt").read_text(encoding="utf-8")
        self.assertRegex(
            source,
            r"ChatSidePane.ModelPicker -> ModelListContent\(\s*"
            r"state = chatModelListState,\s*onSelect = \{ model -> vm.setChatModel\(model\) \},",
        )


if __name__ == "__main__":
    unittest.main()
