package me.rerere.rikkahub.ui.pages.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import kotlin.uuid.Uuid
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.ui.components.ui.SheetSharedAxisX
import me.rerere.rikkahub.ui.pages.chat.ConversationSelection

internal fun homeAssistantTransitionIndex(assistantId: Uuid, assistants: List<Assistant>): Int =
    assistants.indexOfFirst { it.id == assistantId }.coerceAtLeast(0)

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
            selectedStatus = statuses[selectedAssistantId],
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
            val stateHolder = rememberSaveableStateHolder()
            SheetSharedAxisX(
                page = selectedAssistantId,
                indexOf = { id -> homeAssistantTransitionIndex(id, assistants) },
                modifier = Modifier.weight(1f).fillMaxHeight(),
            ) { assistantId ->
                stateHolder.SaveableStateProvider(assistantId.toString()) {
                    val listState = rememberLazyListState()
                    // Filter changes start at the top; switching only the assistant restores that assistant's position.
                    LaunchedEffect(filter.copy(assistantId = null)) {
                        listState.requestScrollToItem(0)
                    }
                    val pagingFlow = remember(vm, assistantId) { vm.conversationsForAssistant(assistantId) }
                    ConversationsTab(
                        conversations = pagingFlow.collectAsLazyPagingItems(),
                        filtered = filter.filtered,
                        onLoadMore = if (filter.recentOnly && hasOlder) {
                            { onFilterChange(filter.copy(history = true)) }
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
}
