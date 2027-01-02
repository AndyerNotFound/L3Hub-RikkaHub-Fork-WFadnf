"""Non-compiling guards for message bubble borders, effects and selection.

These source checks complement, but do not replace, Kotlin compilation and
Compose rendering tests in the approved toolchain.
"""
from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[2]
UI = ROOT / "app/src/main/java/me/rerere/rikkahub/ui"
MESSAGE = UI / "components/message"


def call_arguments(source: str, name: str) -> list[str]:
    """Read balanced call arguments, including nested Modifier expressions."""
    calls = []
    for match in re.finditer(rf"\b{re.escape(name)}\(", source):
        start = match.end()
        depth = 1
        end = start
        while depth and end < len(source):
            if source[end] == "(":
                depth += 1
            elif source[end] == ")":
                depth -= 1
            end += 1
        if depth:
            raise AssertionError(f"Unbalanced {name} call")
        calls.append(source[start:end - 1])
    return calls


class ChatMessageBubbleTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.bubble = (MESSAGE / "ChatMessageBubble.kt").read_text(encoding="utf-8")
        cls.message = (MESSAGE / "ChatMessage.kt").read_text(encoding="utf-8")
        cls.chat_list = (UI / "pages/chat/ChatList.kt").read_text(encoding="utf-8")

    def test_earlier_steps_toggle_shares_avatar_row_not_the_sticky_header(self):
        avatar = (MESSAGE / "ChatMessageAvatar.kt").read_text().split("fun ChatMessageAssistantAvatar(", 1)[1]
        self.assertIn("afterIcon = toggle,", self.message)
        self.assertLess(avatar.index("UIAvatar("), avatar.index("afterIcon?.invoke()"))
        self.assertLess(avatar.index("AutoAIIcon("), avatar.index("afterIcon?.invoke()"))
        self.assertLess(avatar.index("afterIcon?.invoke()"), avatar.index("if (display.showModelName"))
        self.assertIn("toggle?.invoke()", self.message)
        self.assertNotIn("EarlierStepsToggle(", self.message.split("private fun MessagePartsBlock(", 1)[1])
        self.assertIn("blocks.pending || expansion?.value == true", self.message)

    def test_only_chain_controls_follow_the_dashboard_without_a_preview_window(self):
        page = (UI / "pages/chat/ChatPage.kt").read_text()
        chain = (UI / "components/ui/ChainOfThought.kt").read_text()
        self.assertNotIn("ScrollFadeWindow", self.message + chain)
        self.assertNotIn("windowWhileLoading", self.message + chain)
        self.assertIn("loading && settings.displaySetting.showThinkingContent", self.message)
        self.assertIn("collapseWhenLoadingEnds = settings.displaySetting.autoCloseThinking", self.message)
        self.assertEqual(2, chain.count("StickyChainLayout("))
        sticky = page.split(".chainStickyTop {", 1)[1].split(".onChatBlankTap", 1)[0]
        self.assertIn("stickyOverlayHeight.intValue.toFloat()", sticky)
        self.assertIn("innerPadding.calculateTopPadding().toPx() + overlay", sticky)
        self.assertNotIn("24.dp", sticky)
        self.assertIn("stickyOverlayHeight.intValue = it.height", page)
        layout = (UI / "components/ui/StickyChainLayout.kt").read_text()
        for added in ("drawBehind", "drawRect", "background", "surfaceContainerHigh", "pinned"):
            self.assertNotIn(added, layout)
        self.assertIn("clipPath(obscuredPath, ClipOp.Difference)", layout)
        self.assertIn("obscuredStart.intValue", layout)
        self.assertIn("obscuredEnd.intValue", layout)
        self.assertIn("stickyObscuredRange(shift, control.height, body.height)", layout)

    def test_one_dp_border_is_unconditional_and_uses_the_same_shape(self):
        modifier = self.bubble.split("modifier = modifier", 1)[1].split(
            "CompositionLocalProvider(", 1
        )[0]
        self.assertRegex(
            modifier,
            r"\.border\(\s*width = 1\.dp,\s*color = borderColor\.copy\(alpha = 0\.64f\),\s*shape = shape,\s*\)",
        )
        self.assertNotIn("Modifier.border(", modifier)
        self.assertNotIn("effect == BackgroundEffectType.BLUR", modifier)
        self.assertLess(modifier.index(".then(hazeModifier)"), modifier.index(".border("))
        self.assertLess(modifier.index(".border("), modifier.index(".combinedClickable("))
        self.assertIn(".padding(horizontal = 10.dp, vertical = 10.dp)", modifier)
        self.assertIn("if (fullWidth) Modifier.fillMaxWidth() else Modifier", modifier)
        self.assertIn(".clipDrawing(shape)", modifier)
        self.assertIn(".motionStretchHeight()", modifier)
        self.assertIn("popup?.invoke()", self.bubble)

    def test_border_color_is_resolved_from_current_role_selection_and_theme(self):
        self.assertRegex(
            self.bubble,
            r"val borderColor = chatMessageBubbleBorderColor\(\s*role = role,\s*"
            r"selected = selected,\s*colorScheme = MaterialTheme.colorScheme,\s*\)",
        )
        self.assertNotRegex(self.bubble, r"remember[^\n]*chatMessageBubbleBorderColor")
        style = (MESSAGE / "ChatMessageBubbleStyle.kt").read_text(encoding="utf-8")
        border = style.split("fun chatMessageBubbleBorderColor(", 1)[1].split(
            "\n}\n", 1
        )[0]
        self.assertIn("selected -> colorScheme.tertiary", border)
        self.assertIn("role == MessageRole.USER -> colorScheme.primary", border)
        self.assertIn("else -> colorScheme.outlineVariant", border)
        self.assertLess(border.index("selected ->"), border.index("role == MessageRole.USER ->"))

    def test_selection_is_gated_by_multi_select_not_retained_export_ids(self):
        calls = call_arguments(self.chat_list, "ChatMessage")
        self.assertEqual(1, len(calls))
        self.assertIn("selected = selectionState.selecting && node.id in selectedItems,", calls[0])
        selection = (UI / "pages/chat/ChatSelection.kt").read_text(encoding="utf-8")
        confirm = selection.split("fun confirm()", 1)[1].split("\n    }", 1)[0]
        self.assertIn("selecting = false", confirm)
        self.assertNotIn("selectedItems.clear()", confirm)

    def test_selected_state_reaches_every_bubble_including_attachments_and_paragraphs(self):
        user = self.message.split("fun UserMessageContent(", 1)[1].split("\n}", 1)[0]
        self.assertLess(user.index("ChatMessageBubble("), user.index("InlineUserAttachments("))
        for name, count in (("MessagePartsBlock", 2), ("UserMessageContent", 2), ("ChatMessageBubble", 4)):
            calls = call_arguments(self.message, name)
            self.assertEqual(count, len(calls), name)
            for call in calls:
                if "selected: Boolean = false," in call:
                    continue
                self.assertIn("selected = selected,", call, name)
        parameters = self.bubble.split("internal fun ChatMessageBubble(", 1)[1].split(
            "content: @Composable", 1
        )[0]
        self.assertIn("selected: Boolean = false,", parameters)
        parameters = self.message.split("fun ChatMessage(", 1)[1].split(") {", 1)[0]
        self.assertIn("selected: Boolean = false,", parameters)
        self.assertIn("val bubble = settings.displaySetting.showAssistantBubble", self.message)
        self.assertIn("val split = bubble && settings.displaySetting.splitAssistantBubbleByParagraph", self.message)
        self.assertIn("if (bubble)", self.message)

    def test_inline_attachments_share_style_and_never_limit_count(self):
        inline = (UI / "components/ai/InlineAttachments.kt").read_text()
        self.assertIn("parts.forEachIndexed", inline)
        self.assertNotIn(".take(3)", inline)
        self.assertIn("val style = attachmentTextStyle()", inline)
        self.assertIn("TextLinkStyles(style = attachmentTextStyle())", inline)
        composer = (UI / "components/ai/ChatInput.kt").read_text()
        self.assertNotIn("MediaFileInputRow(", composer)
        self.assertIn("inputModalities?.contains(Modality.AUDIO)", composer)
        self.assertIn("if (audioInput) toggleRecording", composer)
        field = (UI / "components/ai/ChatInputFields.kt").read_text()
        self.assertIn("outputTransformation = attachmentTransformation(state)", field)

    def test_global_effect_stays_active_while_streaming(self):
        setup = self.bubble.split("val effect =", 1)[1].split("val contentColor", 1)[0]
        self.assertIn("displaySetting.effectiveBackgroundEffect", setup)
        self.assertIn("haze != null && effect != BackgroundEffectType.OFF", setup)
        self.assertNotIn("streaming", self.bubble)
        chain = self.message.split("val chainHasEffect =", 1)[1].split("ChainOfThought(", 1)[0]
        self.assertIn("chainEffect != BackgroundEffectType.OFF", chain)
        self.assertIn("hazeState != null", chain)
        self.assertNotIn("loading", chain)
        self.assertRegex(setup, r"val hazeModifier = if \(useEffect\)")
        haze = call_arguments(setup, "chatInputHaze")[0]
        for argument in (
            "hazeState = haze,", "displaySetting = displaySetting,",
            "containerColor = color,", "shape = shape,", "blurRadius = ComponentEffectBlurRadius,",
        ):
            self.assertIn(argument, haze)
        self.assertIn("val fallbackColor = chatMessageBubbleTint(color, displaySetting)", setup)
        self.assertIn("if (useEffect) Modifier else Modifier.background(fallbackColor)", self.bubble)
        self.assertNotIn("hazeSource(", self.bubble)
        style = (MESSAGE / "ChatMessageBubbleStyle.kt").read_text(encoding="utf-8")
        self.assertIn("color.alpha * displaySetting.effectSurfaceAlpha", style)


if __name__ == "__main__":
    unittest.main()
