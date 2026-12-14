"""Source guards for the app's modal toast host."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[2]
ROUTE = (ROOT / 'app/src/main/java/me/rerere/rikkahub/RouteActivity.kt').read_text()
HOST = (ROOT / 'ui/src/main/java/me/rerere/ui/toast/ToasterWindow.kt').read_text()


class ToasterWindowTest(unittest.TestCase):
    def test_shared_queue_and_inline_path(self):
        self.assertIn('LocalToaster provides toastState', ROUTE)
        self.assertRegex(ROUTE, r'ToasterWindow\(\s*state = toastState,')
        self.assertNotIn('rememberToasterState', HOST)
        self.assertIn('LocalWindowInfo.current.isWindowFocused', HOST)
        self.assertIn('Toaster(state, modifier)', HOST)
        self.assertIn('setContent { Toaster(state) }', HOST)

    def test_modal_window_does_not_capture_focus_or_outside_touches(self):
        self.assertIn('TYPE_APPLICATION,', HOST)
        self.assertNotIn('TYPE_APPLICATION_OVERLAY', HOST)
        self.assertIn('FLAG_NOT_FOCUSABLE', HOST)
        self.assertIn('FLAG_NOT_TOUCH_MODAL', HOST)
        self.assertNotIn('FLAG_NOT_TOUCHABLE', HOST)
        self.assertEqual(HOST.count('LayoutParams.WRAP_CONTENT'), 2)

    def test_empty_queue_and_disposal(self):
        self.assertLess(HOST.index('if (state.items.isEmpty()) return'), HOST.index('manager.addView'))
        self.assertIn('WindowManager.BadTokenException', HOST)
        self.assertRegex(HOST, r'onDispose \{\s*manager.removeViewImmediate\(view\)\s*view.disposeComposition\(\)')
