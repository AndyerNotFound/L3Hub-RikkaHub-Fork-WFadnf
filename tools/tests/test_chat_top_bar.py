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

    def test_title_pill_does_not_depend_on_a_selected_model(self):
        source = (CHAT / "ChatTopBar.kt").read_text(encoding="utf-8")
        title = source.split("title = {", 1)[1].split("navigationIcon =", 1)[0]
        self.assertRegex(title, r"if \(!threePane\)\s*\{\s*ChatTitlePill\(")
        self.assertIn("conversationTitle = conversationTitle,", title)
        self.assertIn("onClick = onRename,", title)
        self.assertIn("onLongClick = onShowFolderPicker,", title)
        self.assertNotIn("onClick = onShowFolderPicker,", title)

    def test_title_segment_has_no_leftover_separator(self) -> None:
        source = (CHAT / "ChatTopBar.kt").read_text(encoding="utf-8")
        pill = source.split("private fun ChatTitlePill(", 1)[1].split("\n}", 1)[0]
        shape, clickable = pill.split(".combinedClickable(", 1)
        self.assertIn("position = TopBarButtonPosition.Trailing,", shape)
        self.assertRegex(
            shape,
            r"Row\(\s*modifier = modifier\s*\.height\(TopBarButtonSize\)\s*"
            r"\.topBarButtonDecoration\(settings, hazeState, shape, border\)",
        )
        self.assertNotIn("ChatCapsuleDivider()", pill)
        self.assertIn(".padding(horizontal = 12.dp)", pill)
        self.assertLess(
            pill.index(".combinedClickable("),
            pill.index(".padding(horizontal = 12.dp)"),
        )
        self.assertIn("val enabled = status != ChatStatus.Archived", shape)
        for target in (shape, clickable):
            self.assertIn("enabled = enabled,", target)
            self.assertIn("interactionSource = interactionSource,", target)
        self.assertIn("role = Role.Button,", clickable)
        self.assertIn("onClick = onClick,", clickable)
        self.assertIn("onLongClick = onLongClick,", clickable)
        self.assertIn("ChatStatusIndicator(it)", pill)
        self.assertNotIn("HugeIcons.Folder01", pill)
        self.assertIn("conversationTitle.ifBlank { stringResource(R.string.chat_page_new_message) }", pill)
        self.assertIn("maxLines = 1,", pill)
        self.assertIn("overflow = TextOverflow.Ellipsis,", pill)
        self.assertNotIn("DropdownMenu", pill)
        self.assertNotIn("ChatFolderMenu(", source)

    def test_all_top_bar_controls_share_an_always_on_one_dp_border(self) -> None:
        source = (CHAT / "ChatTopBar.kt").read_text(encoding="utf-8")
        setup = source.split("internal fun TopBar(", 1)[1].split("TopAppBar(", 1)[0]
        self.assertRegex(
            setup,
            r"val topBarBorder = BorderStroke\(\s*1\.dp,\s*"
            r"MaterialTheme\.colorScheme\.outlineVariant\.copy\(alpha = 0\.64f\),?\s*\)",
        )
        self.assertNotRegex(setup, r"if \(effect == BackgroundEffectType\.BLUR\)")

        title = source.split("title = {", 1)[1].split("navigationIcon =", 1)[0]
        self.assertIn("border = topBarBorder,", title)
        navigation = source.split("navigationIcon = {", 1)[1].split("actions =", 1)[0]
        self.assertIn("border = topBarBorder,", navigation)
        actions = source.split("actions = {", 1)[1].split("private fun ChatTitlePill(", 1)[0]
        buttons, menu_call = actions.split("ChatPageMenu(", 1)
        calls = buttons.split("TopBarConnectedIconButton(")[1:]
        callbacks = ("onNewChat",)
        self.assertEqual(len(calls), len(callbacks))
        for call, callback in zip(calls, callbacks):
            with self.subTest(callback=callback):
                self.assertIn(f"onClick = {callback},", call)
                self.assertIn("border = topBarBorder,", call)
        self.assertIn("border = topBarBorder,", menu_call)
        self.assertIn("onToggleDetails = onToggleDetails.takeUnless { threePane }", menu_call)
        self.assertIn("onShowOverview = onShowOverview", menu_call)
        menu = source.split("private fun ChatPageMenu(", 1)[1]
        self.assertIn("border = border,", menu.split("TopBarConnectedIconButton(", 1)[1].split(") {", 1)[0])
        for component in ("ChatTitlePill", "TopBarConnectedIconButton"):
            body = source.split(f"private fun {component}(", 1)[1].split("\n}", 1)[0]
            self.assertIn("border: BorderStroke,", body)
            self.assertIn(".topBarButtonDecoration(settings, hazeState, shape, border)", body)
        decoration = source.split("private fun Modifier.topBarButtonDecoration(", 1)[1].split("\n}", 1)[0]
        self.assertIn(".clip(shape)", decoration)
        self.assertLess(decoration.index(".chatInputHaze("), decoration.index(".border(border, shape)"))
        self.assertNotRegex(decoration, r"\.(?:padding|size|height|width)\(|BackgroundEffectType\.BLUR")

    def test_top_bar_borders_follow_connected_button_bounds_and_shapes(self) -> None:
        source = (CHAT / "ChatTopBar.kt").read_text(encoding="utf-8")
        self.assertIn("private val TopBarButtonSize = 45.dp", source)
        self.assertIn("private val TopBarButtonIconSize = 22.5.dp", source)
        self.assertIn("TopBarConnectedButtonSpacing = 2.dp", source)
        self.assertIn("TopBarConnectedButtonInnerCorner = 4.dp", source)
        shape = source.split("internal fun topBarButtonShape(", 1)[1].split("\n}", 1)[0]
        self.assertIn("pressed -> TopBarConnectedButtonInnerCorner", shape)
        self.assertIn("fullWidth -> 0.dp", shape)
        self.assertIn("else -> TopBarButtonSize / 2", shape)
        morph = source.split("private fun rememberTopBarButtonShape(", 1)[1].split("\n}", 1)[0]
        self.assertIn("val fullWidth = LocalFullWidthComponents.current", morph)
        self.assertIn("shape = topBarButtonShape(position, fullWidth, pressed = false)", morph)
        self.assertIn("pressedShape = topBarButtonShape(position, fullWidth, pressed = true)", morph)
        navigation = source.split("navigationIcon = {", 1)[1].split("actions =", 1)[0]
        self.assertIn("position = TopBarButtonPosition.Leading,", navigation)
        self.assertIn("onClick = onOpenSidebar,", navigation)
        self.assertIn("onLongClick = onShowNotices,", navigation)
        self.assertIn("adaptiveHorizontalPaddingValue(12.dp)", navigation)
        actions = source.split("actions = {", 1)[1].split("private fun ChatTitlePill(", 1)[0]
        self.assertIn("Arrangement.spacedBy(TopBarConnectedButtonSpacing)", actions)
        self.assertIn("adaptiveHorizontalPaddingValue(8.dp)", actions)
        button = source.split("private fun TopBarConnectedIconButton(", 1)[1].split("\n}", 1)[0]
        self.assertIn(".size(TopBarButtonSize)", button)
        self.assertIn("rememberTopBarButtonShape(position, interactionSource)", button)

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
