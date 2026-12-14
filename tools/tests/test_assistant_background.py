"""Source guard against transparent blur borders on assistant wallpapers."""

import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
CHAT = ROOT / 'app/src/main/java/me/rerere/rikkahub/ui/pages/chat'


class AssistantBackgroundTest(unittest.TestCase):
    def test_image_blur_clamps_edges(self) -> None:
        source = (CHAT / 'Background.kt').read_text(encoding='utf-8')
        cropped, plain = source.split('else -> AsyncImage(', 1)
        for name, branch in [('cropped', cropped.split('-> CroppedImage(')[1]),
                             ('plain', plain)]:
            with self.subTest(image=name):
                self.assertIn('BlurredEdgeTreatment.Rectangle', branch)
                self.assertNotIn('BlurredEdgeTreatment.Unbounded', branch)
