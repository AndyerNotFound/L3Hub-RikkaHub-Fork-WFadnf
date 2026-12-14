package me.rerere.rikkahub.ui.pages.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.ExpandedFullScreenSearchBar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SearchBar
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.SearchBarValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSearchBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlin.uuid.Uuid
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowLeft01
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.Search01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.ui.components.ui.ExitRequest
import me.rerere.rikkahub.ui.components.ui.UIAvatar
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.pages.search.MessageSearchActions
import me.rerere.rikkahub.ui.pages.search.MessageSearchResults
import me.rerere.rikkahub.ui.pages.search.SearchVM
import me.rerere.rikkahub.utils.navigateToChatPage
import org.koin.androidx.compose.koinViewModel

@Composable
internal fun HomeSearchBar(
    settings: Settings,
    onProfile: () -> Unit,
    vm: SearchVM = koinViewModel(),
) {
    val navController = LocalNavController.current
    val state = rememberSearchBarState()
    val query = rememberTextFieldState(vm.searchQuery)
    val scope = rememberCoroutineScope()
    val request = remember(scope) { ExitRequest(scope) }
    fun collapse(then: () -> Unit = {}) {
        request.submit(exit = {
            state.animateToCollapsed()
            !state.isAnimating && state.progress == 0f && state.targetValue == SearchBarValue.Collapsed
        }, action = then)
    }
    LaunchedEffect(query, vm) {
        snapshotFlow { query.text.toString() }.collect { text ->
            if (text != vm.searchQuery) vm.onQueryChange(text)
        }
    }

    // 仅在端点移除不可见的点击目标；中间帧只更新图层，不改变输入框宽度。
    val showCollapsed by remember(state) { derivedStateOf { state.progress < 1f } }
    val showExpanded by remember(state) { derivedStateOf { state.progress > 0f } }
    val inputField = @Composable {
        val keyboard = LocalSoftwareKeyboardController.current
        SearchBarDefaults.InputField(
            textFieldState = query,
            searchBarState = state,
            onSearch = { text ->
                if (text != vm.searchQuery) vm.onQueryChange(text)
                vm.search()
                keyboard?.hide()
            },
            placeholder = { Text(stringResource(R.string.chat_page_search_chats), maxLines = 1) },
            leadingIcon = {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    Icon(
                        HugeIcons.Search01,
                        contentDescription = null,
                        modifier = Modifier.graphicsLayer { alpha = 1f - state.progress },
                    )
                    if (showExpanded) {
                        IconButton(
                            onClick = { collapse() },
                            modifier = Modifier.graphicsLayer { alpha = state.progress },
                        ) {
                            Icon(HugeIcons.ArrowLeft01, stringResource(R.string.back))
                        }
                    }
                }
            },
            trailingIcon = {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    if (showCollapsed) {
                        UIAvatar(
                            name = settings.displaySetting.userNickname.ifBlank { stringResource(R.string.user_default_name) },
                            value = settings.displaySetting.userAvatar,
                            onClick = if (showExpanded) null else onProfile,
                            modifier = Modifier.size(36.dp).graphicsLayer { alpha = 1f - state.progress },
                        )
                    }
                    if (showExpanded && query.text.isNotEmpty()) {
                        IconButton(
                            onClick = { query.clearText() },
                            modifier = Modifier.graphicsLayer { alpha = state.progress },
                        ) {
                            Icon(HugeIcons.Cancel01, stringResource(R.string.clear))
                        }
                    }
                }
            },
        )
    }
    SearchBar(
        state = state,
        inputField = inputField,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    )
    ExpandedFullScreenSearchBar(state = state, inputField = inputField) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.End) {
            MessageSearchActions(vm)
        }
        MessageSearchResults(vm) { result ->
            collapse {
                navigateToChatPage(
                    navController,
                    chatId = Uuid.parse(result.conversationId),
                    nodeId = Uuid.parse(result.nodeId),
                )
            }
        }
    }
}
