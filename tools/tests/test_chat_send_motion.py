"""Source guards for send transitions; Android rendering still needs device checks."""
from pathlib import Path
import unittest

UI = Path(__file__).resolve().parents[2] / 'app/src/main/java/me/rerere/rikkahub/ui'


class ChatSendMotionTest(unittest.TestCase):
    def test_margin_does_not_snap_to_instantaneous_ime_height(self):
        source = (UI / 'components/ai/ChatInput.kt').read_text()
        self.assertNotIn('minOf(imeProgress, expandProgress.value)', source)
        self.assertIn('val marginProgress by animateFloatAsState(', source)
        self.assertIn('if (compactMargin) 280 else 240, ChatInputExpandEasing', source)

    def test_keyboard_lift_and_padding_switch_together(self):
        page = (UI / 'pages/chat/ChatPage.kt').read_text()
        self.assertIn('deferImeInset = !hasMessages || slidingInput', page)
        self.assertIn('slidingInput ->', page)
        self.assertIn('emptyLift + (keyboardLift - emptyLift) * inputExitProgress.value', page)

    def test_placement_is_independent_of_first_entry(self):
        source = (UI / 'pages/chat/MessageEnterAnimation.kt').read_text()
        item = source.split('fun LazyItemScope.MessageEnterSlide(')[1]
        self.assertLess(item.index('placementSpec = rememberFastOffsetSpec()'),
                        item.index('if (animate)'))
        self.assertIn('fadeInSpec = null', item)
        self.assertIn('translationY = offsetAnim.value', item)
        self.assertIn('durationMillis = 220', item)
        self.assertIn('alpha = alphaAnim.value', item)
        self.assertNotIn('renderEffect', item)

    def test_action_gaps_collapse_with_buttons(self):
        source = (UI / 'components/message/ChatMessageActions.kt').read_text()
        slot = source.split('private fun ActionSlot')[1].split('fun ColumnScope.')[0]
        for effect in ('fadeIn(', 'fadeOut(', 'expandHorizontally(', 'shrinkHorizontally('):
            self.assertIn(effect, slot)
        self.assertIn('padding(start = 4.dp)', slot)
        self.assertIn('ActionSlot(onContinue != null)', source)
        row = (UI / 'components/message/ChatMessage.kt').read_text().split('visible = showActionRow')[1]
        self.assertIn('shrinkVertically(', row.split('ChatMessageActionButtons(')[0])
