"""Source guards for Salt Sheet single-visible arbitration."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[2]
UI = ROOT / "ui/src/main/java/me/rerere/ui/components"


class SheetVisibilityCoordinatorSourceTest(unittest.TestCase):
    def test_wrapper_passes_coordinated_visibility_and_keeps_pending_state(self):
        source = (UI / "SheetMotion.kt").read_text(encoding="utf-8")
        self.assertIn("rememberCoordinatedSheetVisibility(visible)", source)
        self.assertIn("visible = coordinatedVisibility.visible", source)
        # A hidden-but-still-requested sibling must keep its saveable state for takeover;
        # a real close lets Salt clear saveable state and geometry after the exit animation.
        self.assertIn("retainStateWhenHidden = coordinatedVisibility.requested", source)
        self.assertNotIn("retainStateWhenHidden = true", source)
        close = source.index("retainStateWhenHidden = coordinatedVisibility.requested")
        visible = source.index("visible = coordinatedVisibility.visible")
        self.assertLess(visible, close)
        self.assertNotIn("visible = visible,", source)
        self.assertNotIn("LocalSheetVisibilityEntry", source)

    def test_requested_visibility_is_separate_from_current_window_ownership(self):
        source = (UI / "SheetVisibilityCoordinator.kt").read_text(encoding="utf-8")
        self.assertIn("requested = visible,", source)
        self.assertIn("visible = coordinator.isVisible(entry)", source)

        wrapper = (UI / "SheetMotion.kt").read_text(encoding="utf-8")
        self.assertIn("visible = coordinatedVisibility.visible", wrapper)
        self.assertIn("retainStateWhenHidden = coordinatedVisibility.requested", wrapper)

    def test_coordinator_is_scoped_to_window_and_restores_pending_requests(self):
        source = (UI / "SheetVisibilityCoordinator.kt").read_text(encoding="utf-8")
        for token in (
            "LocalWindowInfo.current",
            "coordinatorsByWindow.getOrPut(window)",
            "private var activationOrder by mutableStateOf<List<SheetVisibilityEntry>>",
            "activationOrder.filterNot { it === entry } + entry",
            "activationOrder.lastOrNull() === entry",
            "DisposableEffect(coordinator, entry)",
            "coordinator.unregister(entry)",
            "WeakHashMap<WindowInfo, SheetVisibilityCoordinator>()",
            "coordinatorsByWindow.getOrPut(window) { SheetVisibilityCoordinator() }",
        ):
            self.assertIn(token, source)
        self.assertNotIn("ownerWindow", source)
        self.assertNotIn("coordinator.register(entry)", source)
        self.assertNotIn("coordinatorsByWindow.remove", source)
        self.assertNotIn("LocalSheetVisibilityEntry", source)

    def test_kotlin_tests_cover_stack_and_window_lifecycles(self):
        source = (ROOT / "ui/src/test/java/me/rerere/ui/components/SheetVisibilityCoordinatorTest.kt").read_text(
            encoding="utf-8"
        )
        for token in (
            "singleRequestBecomesVisible",
            "mostRecentlyOpenedSiblingTakesOverAndEarlierRequestResumes",
            "threeRequestsRestoreInLastInFirstOutOrder",
            "closingObscuredRequestDoesNotRestoreItLater",
            "reopeningRequestMovesItBackToTheTop",
            "unregisteringActiveSheetRestoresEarlierRequest",
            "unregisteringLastSheetClearsActiveRequest",
            "separateWindowCoordinatorsCanEachShowASheet",
        ):
            self.assertIn(token, source)
        self.assertNotIn("nestedSheetTakesOverAndClosingItRestoresParent", source)
        self.assertNotIn("hiddenAncestorGatesChildUntilItIsReopened", source)


if __name__ == "__main__":
    unittest.main()
