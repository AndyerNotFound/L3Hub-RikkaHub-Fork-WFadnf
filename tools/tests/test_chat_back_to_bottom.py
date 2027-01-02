"""Source guards for the composer-side back-to-bottom button."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[2]
UI = ROOT / "app/src/main/java/me/rerere/rikkahub/ui"
AI = UI / "components/ai"
CHAT = UI / "pages/chat"


class ChatBackToBottomTest(unittest.TestCase):
    def test_button_sits_above_the_slot_and_uses_the_input_haze_source(self):
        container = (AI / "ChatInputContainer.kt").read_text(encoding="utf-8")
        slot = container.split("Box(Modifier.fillMaxWidth().then(anchor.slot())) {", 1)[1]
        self.assertIn("BackToBottomButton(", slot)
        self.assertIn("visible = backToBottom && fullscreenProgress == 0f", slot)
        self.assertIn("hazeState = haze", slot)
        self.assertIn(".align(Alignment.TopEnd)", slot)
        self.assertIn(".padding(end = ComposerButtonMargin)", slot)
        self.assertIn(".offset(y = -(ComposerButtonSize + BackToBottomGap))", slot)

    def test_button_mirrors_the_send_action_and_flips_its_arrow(self):
        button = (AI / "BackToBottomButton.kt").read_text(encoding="utf-8")
        self.assertIn("val reveal = composerReveal(visible)", button)
        self.assertIn("width = ComposerButtonSize * reveal", button)
        self.assertIn("if (visible || reveal > 0f)", button)
        self.assertIn("enabled = visible", button)
        self.assertIn("primary = true", button)
        self.assertIn("effectHazeState = hazeState", button)
        self.assertIn("HugeIcons.ArrowUp02", button)
        self.assertIn("rotationZ = 180f", button)
        self.assertIn("R.string.chat_page_scroll_to_bottom", button)

    def test_effect_surface_follows_the_global_blur_or_glass_setting(self):
        actions = (AI / "ComposerActions.kt").read_text(encoding="utf-8")
        joined = actions.split("internal fun JoinedAction(", 1)[1].split("\n}\n", 1)[0]
        self.assertIn("effectHazeState: HazeState? = null", joined)
        self.assertIn("displaySetting.effectiveBackgroundEffect == BackgroundEffectType.OFF", joined)
        self.assertIn("Modifier.chatInputHaze(effectHazeState, displaySetting, background, shape)", joined)
        self.assertIn("Modifier.background(background)", joined)

    def test_list_binds_bottom_visibility_and_click_resumes_follow(self):
        listing = (CHAT / "ChatList.kt").read_text(encoding="utf-8")
        normal = listing.split("private fun ChatListNormal(", 1)[1]
        self.assertIn("shouldShowBackToBottom(", normal)
        self.assertIn("canScrollForward = state.canScrollForward", normal)
        self.assertIn("followLocked = follow.locked", normal)
        self.assertIn("followPending = follow.pending", normal)
        self.assertIn("selecting = selectionState.selecting", normal)
        jump = normal.split("val jumpToBottom = remember(", 1)[1].split("\n    }\n", 1)[0]
        self.assertIn("scrollAnchor.pinned = false", jump)
        self.assertIn("val resumeFollow = loading && scrollAnchor.followReply", jump)
        self.assertIn("state.animateScrollToItem(target)", jump)
        self.assertLess(jump.index("state.animateScrollToItem(target)"), jump.index("follow.input(true)"))
        self.assertIn("follow.settle()", jump)
        self.assertIn("backToBottom.bind(backToBottomVisibility, jumpToBottom)", normal)
        self.assertIn("backToBottom.clear()", normal)

    def test_page_wires_one_state_to_list_and_composer(self):
        page = (CHAT / "ChatPage.kt").read_text(encoding="utf-8")
        self.assertIn("remember(state.conversationId) { ChatBackToBottomState() }", page)
        chat_input = page.split("ChatInputContent(", 1)[1]
        self.assertIn("backToBottom = backToBottom.visible", chat_input)
        self.assertIn("onBackToBottom = { backToBottom.jump?.invoke() }", chat_input)
        chat_list = page.split("ChatList(", 1)[1].split("onToolApproval =", 1)[0]
        self.assertIn("backToBottom = backToBottom", chat_list)
        input_source = (AI / "ChatInput.kt").read_text(encoding="utf-8")
        self.assertIn("backToBottom: Boolean = false", input_source)
        self.assertIn("onBackToBottom: () -> Unit = {}", input_source)
        self.assertIn("backToBottom = backToBottom,", input_source)
        self.assertIn("onBackToBottom = onBackToBottom,", input_source)
