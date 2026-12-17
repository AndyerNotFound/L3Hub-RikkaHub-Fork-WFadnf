"""Non-compiling guards for the title chat top bar.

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
        call = page.split("TopBar(", 1)[1].split("bottomBar = {", 1)[0]
        self.assertNotIn("chatModel =", call)
        self.assertNotIn("onShowModelPicker =", call)

    def test_title_owns_toolbar_and_keeps_conversation_actions(self):
        bar = (CHAT / 'ChatTopBar.kt').read_text().split('internal fun TopBar(', 1)[1]
        self.assertNotIn('navigationIcon =', bar)
        self.assertNotIn('TopBarConnectedIconButton(', bar)
        self.assertNotIn('topBarButtonDecoration(', bar)
        self.assertIn('Modifier.fillMaxWidth()', bar)
        for action in ('onRename', 'onShowFolderPicker', 'onDoubleClick = openMenu', 'onDelete'):
            self.assertIn(action, bar)

    def test_wheel_actions_have_labels_icons_and_handlers(self):
        features = (UI / 'components/ai/MoreFeatures.kt').read_text()
        page = (CHAT / 'ChatPage.kt').read_text()
        for action in ('READING', 'EXPORT', 'TASK_TREE', 'MAP', 'NOTICES'):
            key = 'FloatingBarItem.' + action + ' ->'
            self.assertIn(key + ' HugeIcons.', features)
            self.assertIn(key + ' R.string.', features)
            self.assertIn(key, page)
        self.assertIn('LocalNoticeCount provides notices.size', page)

    def test_capsule_border_override_preserves_default_shape_and_border(self):
        capsule = (UI / "components/ai/ChatCapsule.kt").read_text(encoding="utf-8")
        parameters = capsule.split("internal fun ChatCapsule(", 1)[1].split(
            "content: @Composable", 1
        )[0]
        self.assertRegex(
            parameters,
            r"border: BorderStroke\? = if \(\s*"
            r"displaySetting\.effectiveBackgroundEffect == BackgroundEffectType\.BLUR\s*"
            r"\) \{\s*BorderStroke\(1\.dp, "
            r"MaterialTheme\.colorScheme\.outlineVariant\.copy\(alpha = 0\.5f\)\)\s*"
            r"\} else \{\s*null\s*\}",
        )
        modifier = capsule.split("modifier = modifier", 1)[1].split("verticalAlignment =", 1)[0]
        self.assertRegex(
            modifier,
            r"if \(border != null\) \{\s*Modifier\.border\(border, shape\)",
        )
        self.assertLess(modifier.index(".chatInputHaze("), modifier.index("Modifier.border("))
        self.assertNotRegex(modifier, r"\.(?:padding|size|height|width)\(")
        self.assertIn("RoundedCornerShape(0.dp)", capsule)
        self.assertIn("RoundedCornerShape(50)", capsule)

    def test_composer_replaces_floating_bar_in_both_layouts(self):
        ai = UI / "components/ai"
        source = (ai / "ChatInput.kt").read_text()
        self.assertNotIn("ChatFloatingBar(", source)
        self.assertNotIn("floatingBarFullHeight", source)
        self.assertEqual(source.count("AttachmentButton(onMoreClick, floatingBarItems,"), 1)
        self.assertIn("if (settings.displaySetting.enableFloatingBar) fixedAttachmentActions else null", source)
        more = (ai / "MoreFeatures.kt").read_text()
        self.assertIn("if (fixedActions == null) openAttachments else ({ expanded = true })", more)
        self.assertIn("val hold = openAttachments.takeIf { fixedActions != null }", more)
        self.assertIn("click = onClick, hold = hold", more)
        self.assertIn("onClick = onClick, onLongClick = hold", more)
        quick = (ai / "ChatInputFields.kt").read_text()
        for source in (more, quick):
            self.assertIn("ComposerMenu(", source)
        for action in ("state.appendText(message.content)", "state.setMessageText(message.content)", "onAddGuidance(message)"):
            self.assertIn(action, quick)

    def test_fixed_attachment_actions_have_a_short_press_fallback(self):
        ai = UI / "components/ai"
        menu = (ai / "ComposerMenu.kt").read_text()
        self.assertLess(menu.index(".verticalScroll("), menu.index("content(afterClose)"))
        more = (ai / "MoreFeatures.kt").read_text()
        self.assertLess(more.index("fixedActions?.invoke(afterClose)"), more.index("items.forEachIndexed"))
        files = (ai / "FilesPicker.kt").read_text()
        self.assertRegex(files, r"if \(!settings.displaySetting.enableFloatingBar\) \{\s*AttachmentActionList")
        self.assertNotIn("AttachmentGrid(", files)
        self.assertIn("onClick = actions.onSketch", files)
        row = (ai / "AttachmentActionList.kt").read_text()
        self.assertEqual(
            ["Search", "TakePicture", "PickAlbum", "PickFile", "PickAudio"],
            [line.split(")", 1)[0] for line in row.split("launch(actions.on")[1:]],
        )
        self.assertIn("model?.inputModalities?.contains(Modality.AUDIO)", row)
        self.assertNotRegex(row, r"\bRow\(")
        self.assertIn("Column(verticalArrangement", row)
        self.assertEqual(row.count("ActionMenuItem("), 5)

    def test_album_handles_both_media_types_and_keeps_single_image_crop(self):
        picker = (UI / "components/ai/ChatAttachmentPicker.kt").read_text()
        self.assertIn("PickMultipleVisualMedia()", picker)
        self.assertIn("PickVisualMedia.ImageAndVideo", picker)
        self.assertIn("isOrderedSelection = true", picker)
        self.assertIn("ImageUtils.isAnimatedImage", picker)
        self.assertIn("filesManager.importChatUpload(it)", picker)
        upload = (UI.parent / "data/files/ChatUpload.kt").read_text()
        self.assertIn("UIMessagePart.Video(", upload)
        self.assertIn("UIMessagePart.Image(", upload)
        self.assertIn("else -> UIMessagePart.Document(", upload)
        self.assertNotIn("onPickVideo", picker)
        self.assertNotIn("onPickImage", picker)

    def test_folder_actions_are_hosted_in_the_tabbed_sheet(self):
        page = (CHAT / "ChatPage.kt").read_text(encoding="utf-8")
        call = page.split("TopBar(", 1)[1].split("bottomBar = {", 1)[0]
        self.assertIn("conversationTitle = conversationTitle,", call)
        self.assertRegex(call, r"\bstatus = \S+")
        bar = (CHAT / "ChatTopBar.kt").read_text(encoding="utf-8")
        self.assertIn("onDelete = onDelete.takeUnless { status == ChatStatus.Archived }", bar)
        self.assertRegex(call, r"onRename = \{[^}]*renameTitle = state.conversationState.value.title")
        self.assertIn("RenameConversationForm(", page)
        self.assertIn("onSave = { title -> if (renameTitle != null) state.vm.updateTitle(title) }", page)
        self.assertRegex(call, r"onShowFolderPicker = \{[^}]*folderPicker\.open\(\)")
        picker = page.split("ChatFolderPickerSheet(", 1)[1].split(")", 1)[0]
        for argument in (
            "state = folderPicker,",
            "assistants = state.setting.assistants,",
            "currentAssistantId = conversationAssistantId,",
            "currentFolderId = state.folderId,",
            "foldersOfAssistant = state.vm::foldersOfAssistant,",
            "onSelectFolder = state.vm::updateFolder,",
            "onCreateFolder = state.vm::createFolder,",
        ):
            self.assertIn(argument, picker)
        sheet = (CHAT / "ChatFolderPickerSheet.kt").read_text(encoding="utf-8")
        self.assertIn("SaltModalSheet(", sheet)
        self.assertIn("TopTabRow(", sheet)
        self.assertIn("CreateChatFolderDialog(", sheet)

    def test_input_keeps_model_selection_in_both_layouts(self):
        source = (UI / "components/ai/ChatInput.kt").read_text(encoding="utf-8")
        self.assertIn("ChatInputModelPill(chatModel,", source)
        self.assertIn("if (reasoningSupported) showReasoningPicker = true else onOpenModelList()", source)
        self.assertIn("holdModel = onOpenModelList,", source)
        self.assertEqual(source.count("onOpenModelList = onOpenModelList,"), 1)
        single = (UI / "components/ai/ChatInputSingleLine.kt").read_text(encoding="utf-8")
        self.assertIn("ChatInputModelIcon(model)", single)
        self.assertNotIn("ModelListSheet(", source)

    def test_single_line_model_hold_bypasses_reasoning(self):
        source = (UI / "components/ai/ChatInput.kt").read_text(encoding="utf-8")
        actions = (UI / "components/ai/ComposerActions.kt").read_text(encoding="utf-8")
        self.assertIn("holdModel = onOpenModelList,", source)
        self.assertIn("click = tapModel, hold = holdModel,", actions)
        self.assertIn("onLongClick = hold, onClick = click", actions)

    def test_reasoning_picker_opens_chat_model_picker_without_nested_pages(self):
        picker = (UI / "components/ai/ReasoningPicker.kt").read_text(encoding="utf-8")
        self.assertIn("PickerValueHeader(", picker)
        self.assertRegex(picker, r"onDismissRequest\(\)\s+onOpenModelList\(\)")
        self.assertNotIn("SheetSlidePages", picker)
        page = (CHAT / "ChatPage.kt").read_text(encoding="utf-8")
        self.assertIn("onOpenModelList = { openPane(ChatSidePane.ModelPicker) }", page)
        self.assertIn("ChatSidePane.ModelPicker -> chatModelListState.open()", page)
        self.assertNotIn("ReasoningRow(", page)

    def test_model_pill_reserves_icons_and_truncates_expanded_name(self):
        source = (UI / "components/ai/ChatInputSingleLine.kt").read_text(encoding="utf-8")
        pill = source.split("fun ChatInputModelPill(", 1)[1].split("\n}", 1)[0]
        icons, name = pill.split("targetState = name.takeIf { expanded }", 1)
        self.assertIn("ChatInputModelIcon(model)", icons)
        self.assertIn("Modifier.fillMaxWidth().padding(8.dp)", icons)
        self.assertIn("if (reasoning != null)", icons)
        self.assertIn("modifier = Modifier.width(24.dp)", icons)
        self.assertIn("modifier = Modifier.weight(1f)", name)
        self.assertIn("internal fun ChatInputModelIcon(model: Model?)", source)
        self.assertIn("Modifier.size(32.dp)", source)
        self.assertIn("maxLines = 1", name)
        self.assertIn("overflow = TextOverflow.Ellipsis", name)

    def test_landscape_side_pane_keeps_model_selection(self):
        source = (CHAT / "ChatPaneHost.kt").read_text(encoding="utf-8")
        self.assertRegex(
            source,
            r"ChatSidePane.ModelPicker -> ModelListContent\(\s*"
            r"state = chatModelListState,\s*onSelect =",
        )
        self.assertRegex(
            source,
            r"(?s)ChatSidePane.ModelPicker -> ModelListContent\(.*?"
            r"onSelect = \{ model -> vm.setChatModel\(model\) \},",
        )


if __name__ == "__main__":
    unittest.main()
