"""Non-compiling guards for settings card gesture, reveal, and transition regressions.

These complement the real touch/measurement tests in app/src/test; they do not
replace Kotlin compilation, Android lint, or running the Compose tests in CI.
"""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[2]
UI = ROOT / "app/src/main/java/me/rerere/rikkahub/ui"
TEST_UI = ROOT / "app/src/test/java/me/rerere/rikkahub/ui"


class SettingsCardRegressionsTest(unittest.TestCase):
    def test_transition_snapshot_does_not_own_the_touch_stream(self):
        source_path = UI / "pages/setting/SettingsCardSource.kt"
        self.assertTrue(source_path.is_file(), "A drawing-only transition source is required")
        source = source_path.read_text(encoding="utf-8")
        self.assertRegex(source, r"override fun dispatchTouchEvent\([^)]*\)\s*=\s*false")
        self.assertIn("AbstractComposeView", source)
        self.assertIn("Surface(", source)
        self.assertIn("onClick = { onClick(source.value) }", source)
        self.assertIn("transitionName = transitionName", source)
        self.assertIn("disposeComposition()", source)

    def test_source_window_does_not_reanimate_the_returning_card(self):
        source = (UI.parent / "RouteActivity.kt").read_text(encoding="utf-8")
        main_window = source.split("if (childHost == null ||", 1)[1].split("if (childHost == null) {", 1)[0]
        self.assertIn("childHost.root == Screen.Setting", main_window)
        self.assertIn("childHost.root is Screen.Chat", main_window)
        self.assertIn("setExitSharedElementCallback", main_window)
        self.assertIn("window.sharedElementReenterTransition = null", main_window)
        self.assertIn("window.sharedElementsUseOverlay = false", main_window)

    def test_child_window_keeps_the_material_container_transforms(self):
        settings = (UI / "activity/SettingsCardActivity.kt").read_text(encoding="utf-8")
        self.assertIn("installContainerTransform(", settings)
        self.assertIn("finishContainer(!display.disableAnimations)", settings)
        source = (UI / "activity/ActivityContainerTransform.kt").read_text(encoding="utf-8")
        self.assertIn("setEnterSharedElementCallback(MaterialContainerTransformSharedElementCallback())", source)
        self.assertIn("window.sharedElementEnterTransition = transform(entering = true)", source)
        self.assertIn("window.sharedElementReturnTransition = transform(entering = false)", source)
        self.assertIn("finishAfterTransition()", source)

    def test_homepage_grid_does_not_restyle_settings_subpages(self):
        source = (UI / "theme/SettingsCards.kt").read_text(encoding="utf-8")
        self.assertIn("LocalSettingsCards provides false", source)
        self.assertNotIn("settingsCardLayout", source)
        self.assertNotIn("LocalUiSlots", source)

        settings = (ROOT / "app/src/main/java/me/rerere/rikkahub/ui/pages/setting/SettingsLinks.kt")
        links = settings.read_text(encoding="utf-8")
        self.assertIn("if (LocalSettingsCards.current)", links)
        self.assertIn("CardGroup(title =", links)

    def test_settings_are_always_a_grid_and_assistants_are_always_rows(self):
        tab = (UI / "pages/home/HomeAssistantsTab.kt").read_text(encoding="utf-8")
        settings = (UI / "pages/setting/SettingPage.kt").read_text(encoding="utf-8")
        preferences = (UI / "pages/setting/SettingPreferencesUIPage.kt").read_text(encoding="utf-8")
        model = (UI.parent / "data/datastore/Settings.kt").read_text(encoding="utf-8")
        for source in (tab, settings, preferences, model):
            self.assertNotIn("settingsCardLayout", source)
        self.assertNotIn("SettingsListGroup", settings)
        self.assertIn("columns = SettingsGridColumns", settings)
        self.assertIn("GridCells.Fixed(1)", tab)
        self.assertIn("itemGap = 0.dp", tab)
        self.assertIn("GridItemSpan(maxLineSpan)", tab)
        page = (UI / "pages/assistant/AssistantPage.kt").read_text(encoding="utf-8")
        self.assertIn("AssistantManagementList(", page)
        self.assertIn("canDelete = settings.assistants.size > 1", page)
        self.assertNotIn("settingsCardLayout", page)
        self.assertNotIn("assistantCardBounds(", page)
        self.assertNotIn("LocalSettingsCards provides", page)
        self.assertNotIn(".animateItem()", page)

    def test_assistant_reordering_uses_ids_and_excludes_the_filter_header(self):
        grid = (UI / "pages/assistant/AssistantGrid.kt").read_text(encoding="utf-8")
        self.assertIn("columns = GridCells.Fixed(1)", grid)
        self.assertIn("reorderEnabled = !filtering", grid)
        self.assertIn("ScrollMoveMode.INSERT", grid)
        self.assertIn("longPressReorder(dragging, enabled = canReorder)", grid)
        self.assertIn("from.key as? Uuid", grid)
        self.assertIn("to.key as? Uuid", grid)
        self.assertNotIn("from.index", grid)
        self.assertNotIn("to.index", grid)
        tab = (UI / "pages/home/HomeAssistantsTab.kt").read_text(encoding="utf-8")
        self.assertIn("onMove(from, to, visibleIds)", tab)

    def test_im_rows_use_whole_row_sources_for_chat_not_edit(self):
        home = UI / "pages/home"
        for filename in ("HomeAssistantItem.kt", "HomeConversationsTab.kt"):
            row = (home / filename).read_text(encoding="utf-8")
            self.assertIn("source.modifier", row)
            self.assertNotIn("assistantCardBounds(", row)
        launcher = (home / "HomeChatLauncher.kt").read_text(encoding="utf-8")
        self.assertIn("rememberContainerLauncher(HomeChatActivity.TRANSITION_NAME", launcher)
        self.assertIn("if (twoPane) navigator.navigateToChat(chat)", launcher)

    def test_settings_launch_sources_include_popup_and_scaled_drawer_avatar(self):
        chat = (UI / "pages/chat/ChatPage.kt").read_text(encoding="utf-8")
        drawer = (UI / "pages/chat/ChatDrawer.kt").read_text(encoding="utf-8")
        profile = (UI / "pages/home/ProfilePage.kt").read_text(encoding="utf-8")
        for page in (chat, profile):
            self.assertIn("rememberSettingsLauncher()", page)
            self.assertNotIn("navigate(Screen.Setting)", page)
        self.assertIn("onOpenSettings(settingsSource)", drawer)
        self.assertIn("FloatingBarItem.SETTINGS -> actions.onOpenSettings", chat)
        popup = (UI / "components/ai/SettingsMenuSource.kt").read_text(encoding="utf-8")
        self.assertIn("positionOnScreen()", popup)
        self.assertIn("layer.toImageBitmap()", popup)
        self.assertIn("ContainerSnapshot(bounds", popup)

    def test_home_grid_preserves_scaffold_and_bottom_insets(self):
        source = (UI / "pages/setting/SettingPage.kt").read_text(encoding="utf-8")
        self.assertIn("LazyVerticalGrid(", source)
        self.assertIn("contentPadding = innerPadding + PaddingValues(", source)
        self.assertIn("GridItemSpan(maxLineSpan)", source)

    def test_reveal_does_not_use_an_overshooting_spatial_spring(self):
        source = (UI / "components/ui/CardGroup.kt").read_text(encoding="utf-8")
        reveal = source.split("val progresses =", 1)[1].split("val laidOut =", 1)[0]
        self.assertIn("fastEffectsSpec<Float>()", reveal)
        self.assertNotIn("fastSpatialSpec", reveal)

    def test_revealed_rows_have_stable_composition_identity(self):
        source = (UI / "components/ui/CardGroup.kt").read_text(encoding="utf-8")
        render = source.split("var rendered =", 1)[1].split("@Preview", 1)[0]
        self.assertRegex(render, r"items\.forEachIndexed\s*\{\s*index, item\s*->\s*key\(index\)")

    def test_runtime_tests_cover_touch_and_intermediate_animation_frames(self):
        grid = (TEST_UI / "pages/setting/SettingsGridScrollTest.kt").read_text(encoding="utf-8")
        self.assertIn("performTouchInput", grid)
        self.assertIn("swipe(", grid)
        self.assertIn("canScrollForward", grid)
        self.assertIn("transitionName", grid)
        reveal = (TEST_UI / "components/ui/CardGroupRevealTest.kt").read_text(encoding="utf-8")
        self.assertIn("MotionScheme.expressive()", reveal)
        self.assertIn("advanceTimeByFrame()", reveal)
        self.assertIn("DisposableEffect", reveal)
        self.assertIn("assertMonotonicHeight", reveal)


if __name__ == "__main__":
    unittest.main()
