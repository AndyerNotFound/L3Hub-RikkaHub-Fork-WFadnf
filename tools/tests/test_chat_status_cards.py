"""Source guards for composer cards and the independent notification layer."""
from pathlib import Path
import unittest

UI = Path(__file__).resolve().parents[2] / 'app/src/main/java/me/rerere/rikkahub/ui'
AI = UI / 'components/ai'
CHAT = UI / 'pages/chat'


class ChatStatusCardsTest(unittest.TestCase):
    def test_card_uses_composer_width_and_effects(self):
        composer = (AI / 'ChatInput.kt').read_text()
        card = composer.split('ConversationTodoCard(', 1)[1].split('MessageQueuePanel(', 1)[0]
        self.assertIn('hazeState = hazeState', card)
        self.assertNotIn('adaptiveHorizontalPadding', card)
        source = (UI / 'components/message/ConversationTodoCard.kt').read_text()
        self.assertIn('border = BorderStroke(1.dp', source)
        self.assertIn('.effectSurface(shape, baseColor, hazeState, displaySetting = LocalSettings.current.displaySetting)', source)
        self.assertIn('if (effects) Color.Transparent else baseColor', source)
        self.assertIn('onClick = onToggleMode', source)
        self.assertIn('onLongClick = onEdit', source)

    def test_guidance_moves_to_draft_in_both_layouts(self):
        for name in ('ChatPage',):
            self.assertIn('vm::editGuidance', (CHAT / f'{name}.kt').read_text())
        vm = (CHAT / 'ChatVM.kt').read_text().split('fun editGuidance(', 1)[1].split('\n    }', 1)[0]
        self.assertIn('inputState.isEditing()', vm)
        self.assertIn('messageQueue.value.guidances.none', vm)
        self.assertLess(vm.index('setMessageText(draft + separator + guidance.content)'),
                        vm.index('removeGuidance(guidance)'))
        self.assertNotIn('clearInput', vm)
        self.assertIn('requestGuidanceFocus = true', vm)

    def test_notices_do_not_measure_in_composer_or_list(self):
        page = (CHAT / 'ChatPage.kt').read_text()
        # The overlay stays outside the scrollable list. Only its measured height pads the header.
        overlay = page.split('if (showChrome && messagesVisible && (hasDashboard || showNotices))', 1)[1]
        self.assertIn('Modifier.align(Alignment.TopCenter).padding(innerPadding).clipToBounds()', overlay)
        self.assertIn('.readingBar(fraction, top = true)', overlay)
        self.assertIn('quotaModal || dashboard.currentState == ChatQuotaView.Expanded', page)
        self.assertIn('.onSizeChanged { if (!showingDashboard) overlayHeight = it.height }', overlay)
        self.assertIn('if (showChrome) overlayHeight.toDp() else 0.dp', page)
        self.assertNotIn('QueuedNoticeOverlay(', (CHAT / 'ChatList.kt').read_text())
        self.assertLess(overlay.index('ChatQuotaStrip('), overlay.index('QueuedNoticeOverlay('))
        self.assertIn('messageQueue.notices', page)
        self.assertIn('paused = messageQueue.paused && messageQueue.messages.isEmpty()', overlay)
        queue, notices = (AI / 'MessageQueuePanel.kt').read_text().split('fun QueuedNoticeOverlay(')
        self.assertIn('if (state.messages.isNotEmpty()) shownState = state', queue)
        self.assertIn('val messages = shownState.messages', queue)
        self.assertIn('if (state.messages.isEmpty()) hideThen(null)', queue)
        before_sheet = queue.split('ModalBottomSheet(', 1)[0]
        self.assertIn('ModalBottomSheet(', queue)
        self.assertRegex(before_sheet, r'if \(messages.isEmpty\(\)\) \{\s*'
                         r'LaunchedEffect\(Unit\) \{ onDismiss\(\) \}\s*return\s*\}')
        self.assertNotIn('item.notice.title', queue)
        self.assertIn('onRemove(item.id)', notices)
        self.assertIn('onClick = onResume', notices)
        self.assertIn('heightIn(max =', notices)
