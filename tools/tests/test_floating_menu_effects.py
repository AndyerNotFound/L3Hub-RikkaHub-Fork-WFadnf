"""Source contracts for LWA's same-window menu backdrops. No Android build required."""
from pathlib import Path
import unittest


APP = Path(__file__).resolve().parents[2] / 'app/src/main/java/me/rerere/rikkahub'
COMPONENTS = APP / 'ui/components'


def component(path: str) -> str:
    return (COMPONENTS / path).read_text(encoding='utf-8')


class FloatingMenuEffectsTest(unittest.TestCase):
    def test_composer_shares_the_editor_source_without_a_second_tint(self):
        container = component('ai/ChatInputContainer.kt')
        self.assertIn('chatInputHaze(haze,', container)
        self.assertIn('ComposerMenuLayer(panel, haze)', container)
        menu = component('ai/ComposerMenu.kt').split('fun ComposerMenuLayer(', 1)[1]
        self.assertIn('hazeState = hazeState', menu.split('ActionMenuSurface(', 1)[1])
        surface = component('ui/ActionMenu.kt').split('internal val ActionMenuItemShapes', 1)[0]
        self.assertIn('canGlassPane(hazeState)', surface)
        self.assertIn('modifier.glassSurface(shape, color, hazeState)', surface)
        self.assertIn('color = if (useEffect) Color.Transparent else color', surface)
        for unwanted in ('SeparateWindowContent', 'MenuOverlayAlphaFloor', 'minAlpha', 'tintAlpha'):
            self.assertNotIn(unwanted, surface)

    def test_anchors_draw_above_the_page_but_inside_their_own_window(self):
        anchored = component('ui/AnchoredActionMenu.kt')
        self.assertNotIn('androidx.compose.ui.window.Popup', anchored)
        self.assertIn('hazeState = backdrop', anchored)
        self.assertIn('host.menu === entry', anchored)
        self.assertIn('BackHandler', anchored)
        self.assertIn('detectTapGestures', anchored)
        route = (APP / 'RouteActivity.kt').read_text(encoding='utf-8')
        self.assertLess(route.index('actionMenuBackdrop(actionMenus)'), route.index('NavDisplay('))
        self.assertLess(route.index('DockHost(appFab'), route.index('ActionMenuOverlay(actionMenus,'))
        picker = (APP / 'ui/pages/chat/ChatFolderPickerSheet.kt').read_text(encoding='utf-8')
        self.assertIn('val host = rememberActionMenuHost()', picker)
        self.assertIn('LocalActionMenuHost provides host', picker)
        self.assertLess(picker.index('actionMenuBackdrop(host)'), picker.index('ActionMenuOverlay(host)'))
        host = component('ui/ActionMenuHost.kt')
        self.assertIn('LocalSeparateWindow provides false', host)
        self.assertIn('AnchoredMenuLayer(entry, host.backdrop,', host)
        self.assertIn('if (LocalSeparateWindow.current) null else hazeState', component('ui/GlassSurface.kt'))

    def test_add_provider_menu_anchors_to_plus_and_dismisses_before_actions(self):
        page = (APP / 'ui/pages/setting/SettingProviderPage.kt').read_text(encoding='utf-8')
        button = page.split('private fun AddButton(', 1)[1].split('\n}', 1)[0]
        self.assertNotIn('SaltModalSheet(', button)
        anchor, menu = button.split('AnchoredActionMenu(', 1)
        self.assertLess(anchor.index('Box {'), anchor.index('IconButton('))
        self.assertIn('HugeIcons.Add01', anchor)
        self.assertIn('setting_provider_page_add_provider', anchor)
        self.assertIn('verticalScroll(rememberScrollState())', menu)
        create, restore = menu.split('if (removedBuiltIns.isNotEmpty())', 1)
        self.assertIn('template.typeName()', create)
        self.assertIn('runAfterDismiss { onAdd(template.copyProvider(Uuid.random())) }', create)
        self.assertIn('setting_provider_page_restore_builtin', restore)
        self.assertIn('runAfterDismiss { onRestore(provider) }', restore)

    def test_idle_and_disabled_hosts_do_not_capture_the_page(self):
        host = component('ui/ActionMenuHost.kt')
        capture = host.index('return hazeSource(host.backdrop)')
        self.assertLess(host.index('host.menu == null && !host.dockNeedsBackdrop'), capture)
        self.assertLess(host.index('!LocalSettings.current.displaySetting.supportsPaneEffect'), capture)
        request = host.index('host.dockNeedsBackdrop = true')
        self.assertLess(host.index('!visible || !canGlassPane(host.backdrop)'), request)
        self.assertIn('onDispose { host.dockNeedsBackdrop = false }', host)
        pane = component('ui/GlassSurface.kt').split('val DisplaySetting.supportsPaneEffect', 1)[1]
        self.assertIn('BackgroundEffectType.OFF -> false', pane)
        self.assertIn('BackgroundEffectType.BLUR -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.S', pane)

    def test_visible_home_and_page_docks_use_one_effect_without_covering_it(self):
        dock = component('dock/DockHost.kt')
        self.assertIn('val docked = home != null || pageDock != null', dock)
        self.assertIn('rememberDockBackdrop((docked && (visible || hide < 1f)) || wheelVisible)', dock)
        self.assertIn('docked -> LocalUiSlots.current.inputBar', dock)
        self.assertIn('dockBackdrop != null -> Modifier.effectSurface(', dock)
        self.assertIn('tintAlpha = if (docked || composer != null) null', dock)
        self.assertIn('-> composer.decoration(shape)', dock)
        self.assertIn('if (dockBackdrop == null) restingBackground else Color.Transparent', dock)
        for call in ('HomeDock(', 'PageDock('):
            self.assertIn('hasBackdrop = dockBackdrop != null', dock.split(call, 1)[1].split(')', 1)[0])
        row = component('dock/HomeDock.kt')
        self.assertNotIn('.effectSurface(', row)
        container = row.split('val container = when {', 1)[1].split('}', 1)[0]
        transparent = container.index('hasBackdrop -> Color.Transparent')
        self.assertLess(container.index('-> action.containerColor'), transparent)
        self.assertLess(container.index('primary -> colors.primary'), transparent)
        self.assertIn('else -> colors.surfaceContainerHigh', container)
        self.assertIn('HomeTabs(dock, active, hasBackdrop)', row)
        self.assertIn('if (hasBackdrop) Color.Transparent else colors.surfaceContainerHigh', row)
        self.assertIn('colors.primary.copy(alpha = 0.26f)', row)

    def test_wheel_center_targets_carried_sides_and_label_share_the_page_source(self):
        dock = component('dock/DockHost.kt')
        self.assertIn('holding || wheelProgress > 0f', dock)
        for call in ('StripWithSides(', 'FabWheelTargets('):
            self.assertIn('backdrop = wheelBackdrop', dock.split(call, 1)[1].split('\n            )', 1)[0])
        self.assertIn('val wheelBackdrop = if (wheelVisible) dockBackdrop else null', dock)
        self.assertIn('hazeState = dockBackdrop', dock)
        self.assertIn('composer?.opaqueColor ?: surface', dock)
        button = component('dock/Dock.kt').split('fun FabSpectrumButton(', 1)[1]
        self.assertIn('effectSurface(CircleShape, base, backdrop)', button)
        self.assertIn('if (backdrop == null) base else Color.Transparent', button)
        wheel = component('dock/DockWheel.kt')
        self.assertIn('backdrop = backdrop', wheel)
        self.assertIn('effectSurface(CircleShape, colors.surfaceContainerHigh, backdrop)', wheel)
        spectrum = component('dock/DockSpectrum.kt')
        self.assertIn('Stroke(outer - inner)', spectrum)
        self.assertNotIn('drawCircle(surface', spectrum)
