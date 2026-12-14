"""Source guards for the avatar picker sheet."""
from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[2]
UI = ROOT / 'app/src/main/java/me/rerere/rikkahub/ui'
SOURCE = (UI / 'components/ui/UIAvatar.kt').read_text(encoding='utf-8')
SHEET = SOURCE.split('visible = showPickOption,')[1].split('SaltModalSheet(')[0]


class AvatarSheetTest(unittest.TestCase):
    def test_single_row_and_cancel_action(self):
        header, row = SHEET.split('Row(')
        self.assertIn('avatar_cancel', header.split('actions = {')[1])
        self.assertEqual(re.findall(r'AvatarActionButton\(R.string\.(\w+)', row), [
            'chat_album', 'avatar_pick_emoji', 'avatar_input_url', 'avatar_reset',
        ])
        self.assertIn('avatar_pick_emoji, HugeIcons.LookTop', row)

    def test_album_routes_video_and_crop(self):
        self.assertIn('PickVisualMedia.ImageAndVideo', SHEET)
        picker = SOURCE.split('val albumPickerLauncher =')[1].split('Box(')[0]
        self.assertIn('getFileMimeType(source)', picker)
        video, image = picker.split('} else {')
        self.assertIn('startsWith("video/"', video)
        self.assertIn('Avatar.Video(', video)
        self.assertIn('launchImageCrop(source)', image)
