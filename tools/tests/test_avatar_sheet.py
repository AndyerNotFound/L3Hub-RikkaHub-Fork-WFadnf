"""Source guards for anchored avatar and background menus."""
from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[2]
UI = ROOT / 'app/src/main/java/me/rerere/rikkahub/ui'
SOURCE = (UI / 'components/ui/UIAvatar.kt').read_text(encoding='utf-8')
PICKER = SOURCE.split('internal fun AvatarPicker(', 1)[1].split('internal fun AvatarContent(', 1)[0]
MENU = PICKER.split('if (visible) {', 1)[1].split('SaltModalSheet(', 1)[0]


class AvatarMenuTest(unittest.TestCase):
    def test_first_level_is_anchored_and_secondary_pickers_live_outside_it(self):
        self.assertIn('AnchoredActionMenu(onDismissRequest = onDismissRequest)', MENU)
        self.assertIn('verticalScroll(rememberScrollState())', MENU)
        self.assertEqual(re.findall(r'ActionMenuItem\(stringResource\(R.string\.(\w+)', MENU), [
            'chat_album', 'avatar_pick_emoji', 'avatar_input_url', 'avatar_reset',
        ])
        self.assertEqual(MENU.count('runAfterDismiss {'), 4)
        self.assertIn('runAfterDismiss { onUpdate(Avatar.Dummy) }', MENU)
        self.assertEqual(PICKER.count('SaltModalSheet('), 1)
        self.assertIn('visible = showEmojiPicker', PICKER)
        self.assertIn('if (showUrlInput)', PICKER)
        self.assertNotIn('AnimatedAlertDialog(', MENU)

    def test_editable_avatars_and_provider_anchor_the_same_picker(self):
        avatar = SOURCE.split('fun UIAvatar(', 1)[1].split('internal fun AvatarPicker(', 1)[0]
        self.assertIn('if (onUpdate != null)', avatar)
        self.assertIn('focus.clearFocus()', avatar)
        self.assertIn('            AvatarPicker(', avatar)
        provider = (UI / 'components/ui/ProviderAvatar.kt').read_text()
        button = provider.split('internal fun ProviderAvatarButton(', 1)[1]
        self.assertLess(button.index('Box {'), button.index('IconButton('))
        self.assertIn('AvatarPicker(', button)
        self.assertIn('AvatarContent(provider.name, value)', provider)
        self.assertIn('AutoAIIcon(name = provider.name', provider)
        self.assertNotIn('anchored:', PICKER)

    def test_profile_overlay_stays_in_sheet_and_does_not_size_the_form(self):
        page = (UI / 'pages/setting/SettingPreferencesGeneralPage.kt').read_text()
        sheet = page.split('visible = editing,', 1)[1].split('var languageTag', 1)[0]
        self.assertLess(sheet.index('ProfileEditorMenuHost {'), sheet.index('UIAvatar('))
        self.assertIn('onUpdate = { avatar = it }', sheet)
        self.assertIn('userAvatar = avatar', sheet)
        host = page.split('private fun ProfileEditorMenuHost(', 1)[1].split('\n}', 1)[0]
        self.assertIn('LocalActionMenuHost provides host', host)
        self.assertIn('Box(Modifier.matchParentSize()) { ActionMenuOverlay(host) }', host)
        self.assertLess(host.index('actionMenuBackdrop(host)'), host.index('verticalScroll('))

    def test_background_actions_are_anchored_to_button_and_remove_is_conditional(self):
        background = (UI / 'pages/assistant/detail/BackgroundPicker.kt').read_text()
        button, actions = background.split('AnchoredActionMenu(', 1)
        self.assertLess(button.index('Box {'), button.index('FilledTonalButton('))
        menu, url = actions.split('if (showUrlInput)', 1)
        self.assertNotIn('AnimatedAlertDialog(', menu)
        self.assertIn('AnimatedAlertDialog(', url)
        self.assertIn('runAfterDismiss { imagePickerLauncher.launch("image/*") }', menu)
        self.assertIn('runAfterDismiss { videoPickerLauncher.launch("video/*") }', menu)
        self.assertIn('showUrlInput = true', menu)
        remove = menu.split('if (background != null)', 1)[1]
        self.assertIn('assistant_page_remove_background', remove)
        self.assertIn('runAfterDismiss { onUpdate(null, null, false) }', remove)

    def test_album_routes_video_and_crop(self):
        self.assertIn('PickVisualMedia.ImageAndVideo', MENU)
        self.assertIn('aspectRatio = 1f', PICKER)
        self.assertIn('crop.toImageCrop()', PICKER)
        picker = PICKER.split('val albumPickerLauncher =')[1].split('if (visible)')[0]
        self.assertIn('getFileMimeType(source)', picker)
        video, image = picker.split('} else {')
        self.assertIn('startsWith("video/"', video)
        self.assertIn('Avatar.Video(', video)
        self.assertIn('launchImageCrop(source)', image)
