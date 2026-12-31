package me.rerere.rikkahub.ui.pages.chat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.moriafly.salt.ui.sheet.SheetDetent
import com.moriafly.salt.ui.sheet.SheetDisplayMode
import me.rerere.ai.provider.Model
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ComputerTerminal01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.getSelectedASRProvider
import me.rerere.rikkahub.data.db.entity.WorkspaceEntity
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.ui.components.ai.ChatAttachmentPickerActions
import me.rerere.rikkahub.ui.components.ai.FilesPicker
import me.rerere.rikkahub.ui.components.ai.SearchMode
import me.rerere.rikkahub.ui.components.ai.SearchPickerPage
import me.rerere.rikkahub.ui.components.ai.SearchProviderPicker
import me.rerere.rikkahub.ui.components.ui.SheetSlideStackPages
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupIcon
import me.rerere.rikkahub.ui.hooks.ChatInputState
import me.rerere.ui.components.SaltModalSheet

@Composable
internal fun ChatFilesPickerSheet(
    visible: Boolean,
    inputState: ChatInputState,
    setting: Settings,
    conversationState: State<Conversation>,
    folderWorkspaceName: String?,
    assistant: Assistant,
    chatModel: Model?,
    vm: ChatVM,
    attachmentPickerActions: ChatAttachmentPickerActions,
    onStartVoiceMode: () -> Unit,
    onDismiss: () -> Unit,
) {
    SaltModalSheet(
        visible = visible,
        onDismissRequest = onDismiss,
        title = stringResource(R.string.files_picker_title),
    ) {
        ChatFilesPickerContent(
            inputState = inputState,
            setting = setting,
            conversationState = conversationState,
            folderWorkspaceName = folderWorkspaceName,
            assistant = assistant,
            chatModel = chatModel,
            vm = vm,
            attachmentPickerActions = attachmentPickerActions,
            onStartVoiceMode = onStartVoiceMode,
            onDismiss = onDismiss,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** 附件、工作区、扩展这些入口的本体：不含外层弹层，横屏时整块放进右侧栏 */
@Composable
internal fun ChatFilesPickerContent(
    inputState: ChatInputState,
    setting: Settings,
    conversationState: State<Conversation>,
    folderWorkspaceName: String?,
    assistant: Assistant,
    chatModel: Model?,
    vm: ChatVM,
    attachmentPickerActions: ChatAttachmentPickerActions,
    onStartVoiceMode: () -> Unit,
    onDismiss: () -> Unit,
    // 弹层里保持 wrap：sheet 的高度跟着内容走，别被撑成整屏；侧栏里传 fillMaxSize
    modifier: Modifier = Modifier,
) {
    val conversation = conversationState.value
    val voiceState by vm.voiceSession.state.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    var showCompressDialog by remember { mutableStateOf(false) }

    fun dismissAll() {
        showCompressDialog = false
        onDismiss()
    }

    Box(modifier = modifier) {
        FilesPicker(
            conversation = conversation,
            folderWorkspaceName = folderWorkspaceName,
            state = inputState,
            assistant = assistant,
            chatModel = chatModel,
            mcpManager = vm.mcpManager,
            onCompressContext = vm::handleCompressContext,
            onUpdateAssistant = vm::updateAssistant,
            onUpdateWorkspaceFolders = vm::updateWorkspaceFolders,
            showCompressDialog = showCompressDialog,
            onShowCompressDialogChange = { showCompressDialog = it },
            onDismiss = { dismissAll() },
            actions = attachmentPickerActions,
            onStartVoiceMode = if (
                setting.getSelectedASRProvider()?.supportsServerVadVoiceMode == true &&
                voiceState.phase == VoicePhase.Off
            ) {
                {
                    dismissAll()
                    focusManager.clearFocus(force = true)
                    keyboardController?.hide()
                    onStartVoiceMode()
                }
            } else null,
        )
    }
}

@Composable
internal fun ChatSearchPickerSheet(
    visible: Boolean,
    assistant: Assistant,
    model: Model?,
    settings: Settings,
    vm: ChatVM,
    onDismiss: () -> Unit,
) {
    SaltModalSheet(visible = visible, onDismissRequest = onDismiss, closeButton = false) {
        var providers by remember { mutableStateOf(false) }
        BackHandler(enabled = providers) { providers = false }
        SheetSlideStackPages(page = providers, depthOf = { if (it) 1 else 0 }) { selecting ->
            if (selecting) {
                SearchProviderPicker(
                    settings = settings,
                    onToggleSearchService = { id ->
                        vm.updateSettings { latest ->
                            val defaultId = latest.searchServices
                                .getOrNull(latest.searchServiceSelected)
                                ?.id
                                ?.toString()
                            val current = latest.enabledSearchServiceIds.ifEmpty {
                                if (defaultId != null) setOf(defaultId) else emptySet()
                            }
                            val next = when {
                                id !in current -> current + id
                                current.size > 1 -> current - id
                                else -> current
                            }
                            latest.copy(enabledSearchServiceIds = next)
                        }
                    },
                    onBack = { providers = false },
                )
            } else {
                SearchPickerPage(
                    enableSearch = assistant.enableWebSearch,
                    settings = settings,
                    model = model,
                    onUpdateSearchMode = { mode ->
                        vm.updateSearch(
                            enableWebSearch = mode == SearchMode.LOCAL,
                            builtInSearch = mode == SearchMode.BUILT_IN,
                        )
                    },
                    onSelectProvider = { providers = true },
                    onBack = onDismiss,
                    onDismissAll = onDismiss,
                )
            }
        }
    }
}

/** 更多功能的工作区选择和终端共用一张底板，选择后不再跳转到独立页面。 */
@Composable
internal fun ChatTerminalSheet(
    visible: Boolean,
    workspaces: List<WorkspaceEntity>,
    onDismiss: () -> Unit,
) {
    LaunchedEffect(visible, workspaces.isEmpty()) {
        if (visible && workspaces.isEmpty()) onDismiss()
    }
    // Medium 会在键盘弹出后把剩余高度再次减半。以窗口为准，安全区和键盘上限交给 Salt。
    val halfHeight = LocalWindowInfo.current.containerDpSize.height / 2
    SaltModalSheet(
        visible = visible,
        onDismissRequest = onDismiss,
        title = stringResource(R.string.floating_bar_item_terminal),
        displayMode = SheetDisplayMode.Bottom,
        detents = listOf(SheetDetent.Height(halfHeight.coerceAtLeast(1.dp))),
    ) {
        // 选择跟随弹层内容的生命周期，退场时保留终端，下一次打开再重新选择。
        var selectedId by remember { mutableStateOf<String?>(null) }
        val workspace = workspaces.firstOrNull { it.id == selectedId } ?: workspaces.singleOrNull()
        if (workspace != null) {
            WorkspaceTerminalPane(
                workspaceIds = listOf(workspace.id),
                workspaces = workspaces,
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
            ) {
                CardGroup {
                    workspaces.forEach { candidate ->
                        item(
                            onClick = { selectedId = candidate.id },
                            leadingContent = { CardGroupIcon(HugeIcons.ComputerTerminal01) },
                            headlineContent = { Text(candidate.name) },
                            supportingContent = { Text(candidate.displayWorkspaceDir()) },
                        )
                    }
                }
            }
        }
    }
}
