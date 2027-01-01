package me.rerere.rikkahub.ui.components.ai

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.content.MediaType
import androidx.compose.foundation.content.ReceiveContentListener
import androidx.compose.foundation.content.consume
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.content.hasMediaType
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Zap
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.files.FilesManager
import me.rerere.rikkahub.data.files.importChatUpload
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.QuickMessage
import me.rerere.rikkahub.ui.components.ai.completion.ChatCompletionContext
import me.rerere.rikkahub.ui.components.ai.completion.ChatCompletionItem
import me.rerere.rikkahub.ui.components.ai.completion.ChatCompletionList
import me.rerere.rikkahub.ui.components.ai.completion.ChatCompletionProvider
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.hooks.ChatInputState
import me.rerere.rikkahub.ui.style.TextButton
import me.rerere.rikkahub.ui.theme.LocalFullWidthComponents
import me.rerere.rikkahub.ui.theme.adaptiveShape
import me.rerere.rikkahub.ui.theme.motionContentSize
import me.rerere.rikkahub.ui.theme.rememberEffectsSpec
import me.rerere.ui.components.AnimatedBasicAlertDialog
import me.rerere.ui.components.rememberDialogDismiss
import org.koin.compose.koinInject

@Composable
internal fun TextInputRow(
    state: ChatInputState,
    assistant: Assistant,
    completionProviders: List<ChatCompletionProvider>,
    onSendMessage: () -> Unit,
    modifier: Modifier = Modifier,
    expansion: SingleLineExpansion,
    editorScroll: ScrollState = rememberScrollState(),
    fullscreen: Boolean,
    fullscreenProgress: Float,
    onFullscreen: (Boolean) -> Unit,
    placeholder: (@Composable () -> Unit)? = null,
    onFocusChange: ((Boolean) -> Unit)? = null,
) {
    val settings = LocalSettings.current
    val fullWidth = LocalFullWidthComponents.current
    val filesManager: FilesManager = koinInject()
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        var isFocused by remember { mutableStateOf(false) }
        var completionList by remember { mutableStateOf<ChatCompletionList?>(null) }
        val receiveContentListener = remember(
            state,
            settings.displaySetting.pasteLongTextAsFile, settings.displaySetting.pasteLongTextThreshold
        ) {
            ReceiveContentListener { transferableContent ->
                when {
                    transferableContent.hasMediaType(MediaType.Image) -> {
                        transferableContent.consume { item ->
                            val uri = item.uri
                            if (uri != null) {
                                val part = filesManager.importChatUpload(uri) ?: return@consume false
                                state.insertAttachments(listOf(part))
                            }
                            uri != null
                        }
                    }

                    settings.displaySetting.pasteLongTextAsFile && transferableContent.hasMediaType(MediaType.Text) -> {
                        transferableContent.consume { item ->
                            val text = item.text?.toString()
                            if (text != null && text.length > settings.displaySetting.pasteLongTextThreshold) {
                                val document = filesManager.createChatTextFile(text)
                                state.addFiles(listOf(document))
                                true
                            } else {
                                false
                            }
                        }
                    }

                    else -> transferableContent
                }
            }
        }

        LaunchedEffect(state, completionProviders, isFocused) {
            if (!isFocused || completionProviders.isEmpty()) {
                completionList = null
                return@LaunchedEffect
            }

            snapshotFlow {
                ChatCompletionContext(
                    text = state.textContent.text.toString(),
                    selection = state.textContent.selection,
                )
            }.collectLatest { context ->
                val lists = completionProviders.mapNotNull { provider ->
                    try {
                        provider.complete(context)
                            ?.takeIf { it.items.isNotEmpty() }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                }
                val primary = lists.firstOrNull()
                completionList = primary?.let { list ->
                    val mergedItems = lists
                        .filter { it.replacementRange == list.replacementRange }
                        .flatMap { it.items }
                        .distinctBy { it.label to it.insertText }
                        .sortedWith(
                            compareByDescending<ChatCompletionItem> { it.sortScore }
                                .thenBy { it.label.length }
                                .thenBy { it.label.lowercase() }
                        )
                        .take(8)
                    list.copy(items = mergedItems)
                }
            }
        }

        val currentCompletion = completionList?.takeIf { it.items.isNotEmpty() }
        var shownCompletion by remember { mutableStateOf<ChatCompletionList?>(null) }
        LaunchedEffect(currentCompletion) {
            if (currentCompletion != null) shownCompletion = currentCompletion
        }
        AnimatedVisibility(
            visible = currentCompletion != null,
            enter = fadeIn(rememberEffectsSpec<Float>()),
            exit = fadeOut(rememberEffectsSpec<Float>()),
        ) {
            (currentCompletion ?: shownCompletion)?.let { list ->
                CompletionPopup(
                    completionList = list,
                    onItemClick = { item ->
                        state.applyCompletion(list.replacementRange, item)
                        completionList = null
                    },
                )
            }
        }

        val defaultPlaceholder: @Composable () -> Unit = {
            Text(
                text = stringResource(R.string.chat_input_placeholder),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        // 按空行测量，避免草稿换行时垂直内边距跟着跳动。
        val style = LocalTextStyle.current
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val lineHeight = remember(measurer, style, density) {
            with(density) { measurer.measure(text = "", style = style).size.height.toDp() }
        }
        val t = expansion.progress
        val editorPadding = PaddingValues(
            horizontal = 6.dp,
            vertical = lerp(((ComposerButtonSize - lineHeight) / 2f).coerceAtLeast(0.dp), 8.dp, t),
        )
        val focusRequester = remember { FocusRequester() }
        val keyboard = LocalSoftwareKeyboardController.current
        LaunchedEffect(state, state.requestGuidanceFocus) {
            if (state.requestGuidanceFocus) {
                focusRequester.requestFocus()
                keyboard?.show()
                state.requestGuidanceFocus = false
            }
        }
        TextField(
            state = state.textContent,
            outputTransformation = attachmentTransformation(state),
            contentPadding = editorPadding,
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = expansion.start * (1f - t),
                    end = expansion.end * (1f - t),
                    bottom = ComposerButtonSize * t,
                )
                // 与 editorBounds 的常规高度上限衔接，长草稿收起时逐帧收窄视口。
                .then(if (t < 1f) Modifier.heightIn(max = lerp(ComposerButtonSize, 200.dp, t)) else Modifier)
                .editorEdgeDrag(editorScroll, fullscreen, onFullscreen)
                .editorBounds(editorScroll, fullscreenProgress)
                .motionContentSize()
                .testTag("chat_input")
                .focusRequester(focusRequester)
                .contentReceiver(receiveContentListener)
                .onFocusChanged {
                    isFocused = it.isFocused
                    onFocusChange?.invoke(it.isFocused)
                },
            shape = if (fullWidth) {
                RoundedCornerShape(0.dp)
            } else {
                MaterialTheme.shapes.largeIncreased
            },
            placeholder = placeholder ?: defaultPlaceholder,
            scrollState = editorScroll,
            lineLimits = if (fullscreenProgress > 0f) TextFieldLineLimits.MultiLine()
                else TextFieldLineLimits.MultiLine(maxHeightInLines = 6),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Sentences,
                imeAction = if (settings.displaySetting.sendOnEnter) ImeAction.Send else ImeAction.Default
            ),
            onKeyboardAction = {
                if (settings.displaySetting.sendOnEnter && !state.isEmpty()) {
                    onSendMessage()
                }
            },
            colors = TextFieldDefaults.colors().copy(
                unfocusedIndicatorColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent,
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
            ),
        )
    }
}

@Composable
private fun CompletionPopup(
    completionList: ChatCompletionList,
    onItemClick: (ChatCompletionItem) -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 280.dp),
        shape = adaptiveShape(18.dp),
        tonalElevation = 2.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
        ) {
            items(
                items = completionList.items,
                key = { item -> "${item.label}:${item.insertText}" },
            ) { item ->
                Surface(
                    onClick = { onItemClick(item) },
                    modifier = Modifier.fillMaxWidth(),
                    color = Color.Transparent,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        item.icon?.let { icon ->
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = item.label,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            item.detail?.let { detail ->
                                Text(
                                    text = detail,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun ChatInputState.applyCompletion(
    replacementRange: TextRange,
    item: ChatCompletionItem,
) {
    val textLength = textContent.text.length
    val start = replacementRange.min.coerceIn(0, textLength)
    val end = replacementRange.max.coerceIn(start, textLength)
    textContent.edit {
        replace(start, end, item.insertText)
        selection = TextRange(start + item.insertText.length)
    }
}

@Composable
internal fun QuickMessageButton(
    quickMessages: List<QuickMessage>,
    guideMessages: List<QuickMessage>,
    state: ChatInputState,
    onAddGuidance: (QuickMessage) -> Unit,
    onSendAsGuidance: () -> Unit,
    joinedWidth: Dp? = null,
    last: Boolean = true,
    menuOpen: MutableState<Boolean> = remember { mutableStateOf(false) },
) {
    var expanded by menuOpen
    val hapticFeedback = LocalHapticFeedback.current
    ComposerMenu(
        expanded = expanded,
        onDismiss = { expanded = false },
        button = {
            val click = { expanded = !expanded }
            val hold = {
                if (state.textContent.text.isBlank()) click() else {
                    expanded = false
                    onSendAsGuidance()
                }
            }
            val tag = Modifier.testTag("chat_quick_message_button")
            if (joinedWidth != null) {
                JoinedAction(joinedWidth, true, last, click, tag, hold) {
                    Icon(HugeIcons.Zap, stringResource(R.string.quick_messages_tab_messages))
                }
            } else {
                Box(
                    tag.size(30.dp).clip(CircleShape).combinedClickable(onClick = click, onLongClick = hold),
                    contentAlignment = Alignment.Center,
                ) { Icon(HugeIcons.Zap, stringResource(R.string.quick_messages_tab_messages), Modifier.size(18.dp)) }
            }
        },
    ) { afterClose ->
        if (quickMessages.isEmpty() && guideMessages.isEmpty()) {
            Text(
                text = stringResource(R.string.quick_messages_page_empty_title),
                modifier = Modifier.padding(16.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (quickMessages.isNotEmpty()) {
            PresetMenuGroup(
                messages = quickMessages,
                onClick = { message -> afterClose { state.appendText(message.content) } },
                onLongClick = { message ->
                    hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                    afterClose { state.setMessageText(message.content) }
                },
            )
        }
        if (guideMessages.isNotEmpty()) {
            Text(
                text = stringResource(R.string.quick_messages_guide_section),
                modifier = Modifier.padding(16.dp),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            PresetMenuGroup(guideMessages, onClick = { message -> afterClose { onAddGuidance(message) } })
        }
    }
}

@Composable
internal fun FullScreenEditor(
    textState: TextFieldState,
    placeholder: String,
    onDone: () -> Unit
) {
    AnimatedBasicAlertDialog(
        onDismissRequest = {
            onDone()
        },
        properties = DialogProperties(
            usePlatformDefaultWidth = false, decorFitsSystemWindows = false
        ),
    ) {
        val dismissThen = rememberDialogDismiss()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .imePadding(),
            verticalArrangement = Arrangement.Bottom
        ) {
            Surface(
                modifier = Modifier
                    .widthIn(max = 800.dp)
                    .fillMaxHeight(0.9f),
                shape = if (LocalFullWidthComponents.current) {
                    RoundedCornerShape(0.dp)
                } else {
                    RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
                }
            ) {
                Column(
                    modifier = Modifier
                        .padding(8.dp)
                        .fillMaxSize(),
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row {
                        TextButton(
                            onClick = {
                                dismissThen { onDone() }
                            }) {
                            Text(stringResource(R.string.chat_page_save))
                        }
                    }
                    TextField(
                        state = textState,
                        modifier = Modifier
                            .padding(bottom = 2.dp)
                            .fillMaxSize(),
                        shape = adaptiveShape(32.dp),
                        placeholder = {
                            Text(placeholder)
                        },
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Sentences,
                        ),
                        colors = TextFieldDefaults.colors().copy(
                            unfocusedIndicatorColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                        ),
                    )
                }
            }
        }
    }
}
