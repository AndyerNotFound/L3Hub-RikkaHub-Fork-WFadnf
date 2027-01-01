"""Source guards for the chat Dock's text-only working-directory entry."""
from pathlib import Path
import unittest

UI = Path(__file__).resolve().parents[2] / 'app/src/main/java/me/rerere/rikkahub/ui'
AI = UI / 'components/ai'
CHAT = UI / 'pages/chat'


class ChatWorkspacePwdTest(unittest.TestCase):
    def test_text_row_is_outside_the_dock_and_collapses_with_the_header(self):
        composer = (AI / 'ChatInput.kt').read_text()
        header = composer.split('Column(Modifier.clipToBounds().layout', 1)[1].split('ChatInputContainer(', 1)[0]
        self.assertIn('1f - fullscreenProgress', header)
        self.assertLess(header.index('EditingBanner('), header.index('workspacePwd()'))
        row = (AI / 'ChatWorkspacePwd.kt').read_text()
        self.assertIn('if (workspaces.isEmpty()) return', row)
        self.assertIn('WorkspaceFolderBinding.displayDefaultPath(', row)
        self.assertIn('horizontalScroll(', row)
        self.assertIn('maxLines = 1', row)
        self.assertIn('TextOverflow.StartEllipsis', row)
        for decoration in ('Icon(', 'Surface(', 'Card(', '.border(', '.background('):
            self.assertNotIn(decoration, row)

    def test_dock_and_attachments_share_the_conversation_picker(self):
        page = (CHAT / 'ChatPage.kt').read_text()
        files = (AI / 'FilesPicker.kt').read_text()
        picker = (AI / 'WorkspaceCwdPicker.kt').read_text()
        for source in (page, files):
            self.assertIn('rememberCwdWorkspaces(', source)
            self.assertIn('WorkspaceCwd.effectiveCwds(', source)
            self.assertIn('ConversationCwdPickerSheet(', source)
        self.assertIn('onUpdateWorkspaceFolders = state.vm::updateWorkspaceFolders', page)
        self.assertIn('folderBindings = workspaceFolderBindings', page)
        self.assertIn('remember(state.conversationId, canWrite)', page)
        self.assertIn('WorkspaceFolderBinding.displayDefaultPath(', files)
        shared = picker.split('fun ConversationCwdPickerSheet(', 1)[1].split('fun WorkspaceCwdPickerSheet(', 1)[0]
        self.assertIn('WorkspaceCwdPickerSheet(', shared)
        self.assertIn('WorkspaceFolderBinding.defaultCwdRelative(', picker)
        self.assertIn('pathMaskEnabled = workspace?.pathMaskEnabled', picker)
        self.assertLess(picker.index('if (!visible) return@LaunchedEffect'), picker.index('workspaceRepository.listFiles('))

    def test_only_the_list_fades_behind_the_measured_path(self):
        page = (CHAT / 'ChatPage.kt').read_text()
        self.assertIn('onSizeChanged { pwdHeightPx = it.height }', page)
        self.assertIn('pwdHeightPx * (1f - editorProgress)', page)
        fade = (CHAT / 'ChatListFadingEdge.kt').read_text().split('fun Modifier.messageFadingEdges(', 1)[1]
        self.assertIn('dockHeight + pwd + fadeHeight', fade)
        self.assertIn('else dockHeight', fade)
        self.assertIn('endY = fadeHeight', fade)
        self.assertIn('BlendMode.DstIn', fade)
