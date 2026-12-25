package me.rerere.rikkahub.ui.pages.home

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import kotlin.uuid.Uuid
import kotlinx.coroutines.flow.collect
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.ui.pages.chat.ConversationSelection
import me.rerere.rikkahub.ui.theme.rememberEffectsSpec

internal data class HomeConversationPage(
    val assistantId: Uuid,
    val filter: HomeFilter,
)

@Composable
internal fun HomeConversationPageTransition(
    page: HomeConversationPage,
    modifier: Modifier = Modifier,
    content: @Composable (HomeConversationPage) -> Unit,
) {
    Crossfade(
        targetState = page,
        modifier = modifier,
        animationSpec = rememberEffectsSpec(),
        label = "homeConversationPage",
        content = content,
    )
}

@Composable
internal fun HomeConversationColumn(
    vm: HomeVM,
    settings: Settings,
    assistants: List<Assistant>,
    selectedAssistantId: Uuid?,
    filter: HomeFilter,
    generatingIds: Set<Uuid>,
    hasOlder: Boolean,
    selectedConversationId: String?,
    selection: ConversationSelection,
    contentPadding: PaddingValues,
    onFilterChange: (HomeFilter) -> Unit,
    onOpenConversation: (Conversation) -> Unit,
    onOpenAssistantSettings: (Assistant) -> Unit,
    onOpenAssistantManagement: () -> Unit,
    onTogglePinned: (Conversation) -> Unit,
    onToggleArchive: (Conversation) -> Unit,
    onRegenerateTitle: (Conversation) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier.fillMaxSize()) {
        val statuses by vm.assistantStatuses.collectAsStateWithLifecycle()
        HomeAssistantRail(
            assistants = assistants,
            selectedAssistantId = selectedAssistantId,
            statuses = statuses,
            onClick = { assistant ->
                if (assistant.id == selectedAssistantId) onOpenAssistantSettings(assistant)
                else onFilterChange(filter.copy(assistantId = assistant.id, folderId = null, unfiledOnly = false))
            },
            onLongClick = { onOpenAssistantManagement() },
            modifier = Modifier.width(72.dp).fillMaxHeight(),
            contentPadding = contentPadding,
        )
        VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        if (selectedAssistantId == null) {
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                Text(
                    text = stringResource(R.string.chat_page_details_no_assistant),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            val page = HomeConversationPage(
                assistantId = selectedAssistantId,
                filter = filter.copy(assistantId = selectedAssistantId),
            )
            val activePage by rememberUpdatedState(page)
            // Each transition branch owns a separate LazyListState so overlapping lists never scroll together.
            val savedPositions = remember { mutableMapOf<HomeConversationPage, Pair<Int, Int>>() }

            HomeConversationPageTransition(
                page = page,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            ) { targetPage ->
                val initialPosition = savedPositions[targetPage]
                val listState = remember(targetPage) {
                    LazyListState(
                        initialFirstVisibleItemIndex = initialPosition?.first ?: 0,
                        initialFirstVisibleItemScrollOffset = initialPosition?.second ?: 0,
                    )
                }
                LaunchedEffect(listState, targetPage) {
                    snapshotFlow {
                        listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
                    }.collect { position ->
                        // Outgoing pages must not overwrite the incoming page's restored position.
                        if (targetPage == activePage) savedPositions[targetPage] = position
                    }
                }

                val pagingFlow = remember(vm, targetPage.filter) {
                    vm.conversationsForFilter(targetPage.filter)
                }
                val conversations = pagingFlow.collectAsLazyPagingItems()
                ConversationsTab(
                    conversations = conversations,
                    filtered = targetPage.filter.filtered,
                    onLoadMore = if (targetPage == page && targetPage.filter.recentOnly && hasOlder) {
                        { onFilterChange(targetPage.filter.copy(history = true)) }
                    } else null,
                    generatingIds = generatingIds,
                    selectedId = selectedConversationId,
                    settings = settings,
                    listState = listState,
                    contentPadding = contentPadding,
                    onClick = onOpenConversation,
                    onTogglePinned = onTogglePinned,
                    onToggleArchive = onToggleArchive,
                    onRegenerateTitle = onRegenerateTitle,
                    selection = selection,
                )
            }
        }
    }
}
