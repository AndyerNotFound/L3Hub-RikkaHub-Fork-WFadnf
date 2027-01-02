"""Source guards for send transitions; Android rendering still needs device checks."""
from pathlib import Path
import unittest

UI = Path(__file__).resolve().parents[2] / 'app/src/main/java/me/rerere/rikkahub/ui'


class ChatSendMotionTest(unittest.TestCase):
    def test_margin_does_not_snap_to_instantaneous_ime_height(self):
        source = (UI / 'components/ai/ChatInput.kt').read_text()
        container = (UI / 'components/ai/ChatInputContainer.kt').read_text()
        self.assertNotIn('imeAnimationTarget', source)
        host = (UI / 'components/dock/DockHost.kt').read_text()
        self.assertIn('PublishFloatingBar(', container)
        self.assertIn('anchor.slot()', container)
        self.assertIn('animateFloatAsState(if (expanded)', host)
        self.assertIn('Constraints(maxWidth = width, maxHeight = height)', host)
        self.assertNotIn('ChatInputFab(', container)

    def test_keyboard_lift_and_padding_switch_together(self):
        page = (UI / 'pages/chat/ChatPage.kt').read_text()
        # 单行输入布局保留后不再切换两套避让：输入区与英雄卡共用同一份动画过的 IME inset
        self.assertIn('val imeInsets = rememberChatImeInsets()', page)
        # 输入区、消息列表底部渐隐和空会话英雄卡共用同一份动画后的 IME inset。
        self.assertEqual(page.count('imeInsets = imeInsets,'), 3)
        self.assertIn('deferImeInset = false', page)
        self.assertIn('deferIme = false', page)
        self.assertNotIn('dynamicInput', page)
        transition = (UI / 'pages/chat/ChatEmptyTransition.kt').read_text()
        self.assertIn('internal fun inputLiftPx(', transition)

    def test_long_drafts_scroll_in_a_bounded_editor(self):
        fields = (UI / 'components/ai/ChatInputFields.kt').read_text()
        editor = fields.split('state = state.textContent,', 1)[1]
        self.assertIn('.editorBounds(editorScroll, fullscreenProgress)', editor)
        self.assertIn('TextFieldLineLimits.MultiLine(maxHeightInLines = 6)', editor)
        self.assertIn('scrollState = editorScroll', editor)
        self.assertNotIn('Dp.Infinity', editor)
        bounds = (UI / 'components/ai/ComposerFullscreen.kt').read_text()
        self.assertIn('internal fun Modifier.editorBounds(', bounds)
        self.assertIn('200.dp.roundToPx()', bounds)

    def test_chat_tap_and_scroll_can_fold_a_focused_draft_without_clearing_it(self):
        page = (UI / 'pages/chat/ChatPage.kt').read_text()
        self.assertIn('.onChatBlankTap(foldRequests)', page)
        self.assertIn('onUserScroll = { foldRequests.tryEmit(Unit) }', page)
        self.assertIn('foldRequests = foldRequests,', page)
        source = (UI / 'components/ai/ChatInput.kt').read_text()
        policy = source.split('val canFold = ', 1)[1].split('fun foldComposer()', 1)[0]
        self.assertNotIn('!fieldFocused', policy)
        self.assertIn('!draft', policy)
        for guard in ('!state.requestGuidanceFocus', '!recording', '!voiceState.isActive',
                      '!fullscreen', '!menuOpen', '!showQueue', '!showReasoningPicker', '!isEditingReasoning'):
            self.assertIn(guard, policy)
        fold = source.split('fun foldComposer()', 1)[1].split('if (showQueue)', 1)[0]
        for action in ('InputIntent.Reading', 'focusManager.clearFocus', 'keyboard?.hide()', 'foldRequests.collect'):
            self.assertIn(action, fold)
        self.assertNotIn('state.clear', fold)
        self.assertNotIn('!fieldFocused', fold)

    def test_composer_fades_in_and_stays_separated_from_send_action(self):
        chat = (UI / 'components/ai/ChatInput.kt').read_text()
        host = (UI / 'components/dock/DockHost.kt').read_text()
        actions = (UI / 'components/ai/ComposerActions.kt').read_text()
        self.assertIn('if (expanded || keyboardVisible) DockDimensions.ExpandedInset else DockDimensions.CompactInset', chat)
        self.assertIn('val editorAlpha by animateFloatAsState(', host)
        self.assertIn('label = "composerFade"', host)
        self.assertIn('val right = composerRightButtonsWidth(unit, extras)', actions)
        self.assertIn('Spacer(Modifier.width(ComposerButtonMargin * sending))', actions)
        self.assertRegex(actions, r'JoinedAction\(\s*unit \* sending, true, true,')
        self.assertIn('ComposerButtonMargin = DockDimensions.Margin', actions)
        self.assertIn('DockDimensions.ButtonRadius', actions)
        self.assertIn('padding(vertical = ComposerButtonMargin)', actions)
        self.assertIn('Box(Modifier.padding(horizontal = ComposerButtonMargin))', chat)
        home_dock = (UI / 'components/dock/HomeDock.kt').read_text()
        fab = (UI / 'components/dock/Dock.kt').read_text()
        self.assertIn('PageDockClearance = DockDimensions.CompactInset + DockDimensions.Height', home_dock)
        self.assertIn('internal val FabStripPadding = 19.dp', fab)

    def test_only_consumed_user_scroll_reaches_composer(self):
        listing = (UI / 'pages/chat/ChatList.kt').read_text()
        post = listing.split('override fun onPostScroll(', 1)[1]
        self.assertLess(post.index('source != NestedScrollSource.UserInput'),
                        post.index('if (consumed.y != 0f) notifyScroll()'))
        actions = (UI / 'components/ai/ComposerActions.kt').read_text()
        self.assertIn('click = if (actions.stop) cancel else send', actions)
        self.assertIn('enabled = actions.send && (!actions.stop || ready)', actions)
        fab = (UI / 'components/dock/DockHost.kt').read_text()
        self.assertNotIn('onCancelClick', fab)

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

    def test_stream_follow_does_not_compete_with_item_placement_or_user_scroll(self):
        listing = (UI / 'pages/chat/ChatList.kt').read_text()
        item = (UI / 'pages/chat/MessageEnterAnimation.kt').read_text()
        follow = (UI / 'pages/chat/ChatFollowLock.kt').read_text()
        self.assertIn('animatePlacement = !follow.locked', listing)
        self.assertRegex(item, r'if \(animatePlacement\) \{\s*Modifier.animateItem\(')
        self.assertNotIn('.scrollBy(', follow)
        self.assertNotIn('.animateScrollToItem(', follow)
        self.assertIn('state.requestScrollToItem(lastIndex, offset)', follow)

    def test_split_and_single_reply_bodies_keep_the_same_spring_after_streaming(self):
        message = (UI / 'components/message/ChatMessage.kt').read_text()
        body = message.split('val split = bubble &&', 1)[1].split('if (bubble)', 1)[0]
        self.assertEqual(2, body.count('modifier = Modifier.replyContentSize()'))
        motion = (UI / 'theme/MotionSpecs.kt').read_text()
        reply = motion.split('fun Modifier.replyContentSize()', 1)[1].split('\n}', 1)[0]
        self.assertIn('if (!LocalAnimationsEnabled.current) return this', reply)
        self.assertIn('AnimationSpeed.SYSTEM -> Spring.StiffnessMediumLow', reply)
        self.assertIn('animationSpec = spring(', reply)

    def test_continue_targets_the_selected_reply_even_with_a_trailing_summary(self):
        listing = (UI / 'pages/chat/ChatList.kt').read_text()
        target = (UI.parent / 'service/ChatReplyTarget.kt').read_text()
        service = (UI.parent / 'service/ChatService.kt').read_text()
        self.assertIn('onContinue != null && !loading && !compressing', listing)
        self.assertIn('conversation.continuationIndex()', listing)
        action = listing.split('onContinue = if (', 1)[1].split('} else null', 1)[0]
        self.assertIn('index == continueIndex', action)
        self.assertIn('shownMessageId == currentMessageId', action)
        self.assertNotIn('lastMessageIndex', action)
        self.assertIn('indexOfLast { !it.currentMessage.isContextCheckpoint }', target)
        self.assertIn('latest.canContinueMessage(continueMessageId)', service)
        self.assertIn('conversation.forContinuation(continueMessageId)', service)
        self.assertIn('replyTargetOf(requestConversation, regenerateNodeId)', service)

    def test_action_gaps_collapse_with_buttons(self):
        source = (UI / 'components/message/ChatMessageActions.kt').read_text()
        slot = source.split('private fun ActionSlot')[1].split('fun ColumnScope.')[0]
        for effect in ('fadeIn(', 'fadeOut(', 'expandHorizontally(', 'shrinkHorizontally('):
            self.assertIn(effect, slot)
        self.assertIn('padding(start = 4.dp)', slot)
        self.assertIn('ActionSlot(onContinue != null)', source)
        row = (UI / 'components/message/ChatMessage.kt').read_text().split('visible = showActionRow')[1]
        self.assertIn('shrinkVertically(', row.split('ChatMessageActionButtons(')[0])
