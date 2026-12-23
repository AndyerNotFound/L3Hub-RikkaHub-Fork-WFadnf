package me.rerere.rikkahub.ui.pages.home

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TabRowDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlin.uuid.Uuid
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.ui.components.ui.AvatarContent
import me.rerere.rikkahub.ui.pages.chat.ChatStatus
import me.rerere.rikkahub.ui.pages.chat.ChatStatusIndicator
import me.rerere.rikkahub.ui.theme.rememberEffectsSpec
import me.rerere.rikkahub.ui.theme.rememberSlideSpec

private val AvatarSize = 46.dp
private val TabHeight = 64.dp

@Composable
internal fun HomeAssistantRail(
    assistants: List<Assistant>,
    selectedAssistantId: Uuid?,
    onClick: (Assistant) -> Unit,
    onLongClick: (Assistant) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    selectedStatus: ChatStatus? = null,
) {
    val index = assistants.indexOfFirst { it.id == selectedAssistantId }
    val state = rememberLazyListState(initialFirstVisibleItemIndex = index.coerceAtLeast(0))
    LaunchedEffect(index, selectedAssistantId) {
        if (index >= 0 && state.layoutInfo.visibleItemsInfo.none { it.index == index }) {
            state.scrollToItem(index)
        }
    }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerLow).clipToBounds()) {
        LazyColumn(
            state = state,
            modifier = Modifier.fillMaxSize().selectableGroup(),
            contentPadding = PaddingValues(
                top = contentPadding.calculateTopPadding() + 8.dp,
                bottom = contentPadding.calculateBottomPadding() + 8.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(assistants, key = { it.id }) { assistant ->
                val name = assistant.name.ifBlank { stringResource(R.string.assistant_page_default_assistant) }
                val isSelected = assistant.id == selectedAssistantId
                Box(
                    modifier = Modifier.fillMaxWidth().height(TabHeight)
                        .combinedClickable(
                            role = Role.Tab,
                            onClick = { onClick(assistant) },
                            onLongClick = { onLongClick(assistant) },
                        )
                        .semantics {
                            contentDescription = name
                            selected = isSelected
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(AvatarSize).testTag("homeAssistantAvatar")) {
                        Surface(
                            modifier = Modifier.fillMaxSize(),
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) { AvatarContent(name, assistant.avatar) }
                        AssistantBadge(
                            status = if (isSelected) selectedStatus else null,
                            modifier = Modifier.align(AbsoluteAlignment.BottomRight).absoluteOffset(4.dp, 4.dp),
                        )
                    }
                }
            }
        }
        if (index >= 0) {
            val position by animateFloatAsState(index.toFloat(), rememberSlideSpec(), label = "assistantTab")
            // Animate only a selection change. Scrolling moves the indicator with the list, without lag.
            TabRowDefaults.PrimaryIndicator(
                width = 3.dp,
                height = AvatarSize,
                modifier = Modifier.align(AbsoluteAlignment.TopLeft).absoluteOffset {
                    val info = state.layoutInfo
                    val anchor = info.visibleItemsInfo.firstOrNull() ?: return@absoluteOffset IntOffset.Zero
                    val stride = anchor.size + info.mainAxisItemSpacing
                    // LazyList item offsets are relative to the content area; the viewport starts
                    // before the content padding, so add that padding back explicitly.
                    val top = anchor.offset - info.viewportStartOffset +
                        (anchor.size - AvatarSize.roundToPx()) / 2
                    IntOffset(4.dp.roundToPx(), top + ((position - anchor.index) * stride).roundToInt())
                }.testTag("homeAssistantIndicator"),
            )
        }
    }
}

@Composable
private fun AssistantBadge(status: ChatStatus?, modifier: Modifier) {
    Crossfade(
        targetState = status?.takeUnless { it == ChatStatus.Done || it == ChatStatus.Archived },
        modifier = modifier.size(20.dp),
        animationSpec = rememberEffectsSpec(),
        label = "assistantBadge",
    ) { badge ->
        if (badge != null) {
            Box(
                modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLow, CircleShape),
                contentAlignment = Alignment.Center,
            ) { ChatStatusIndicator(badge) }
        }
    }
}
