from pathlib import Path
import unittest


ROOT = Path(__file__).resolve().parents[2]
APP = ROOT / "app/src/main/java/me/rerere/rikkahub"
ROUTE = APP / "RouteActivity.kt"
APP_FAB = APP / "ui/components/dock/Dock.kt"
PAGES = APP / "ui/pages"


class DockHostTest(unittest.TestCase):
    def test_route_hosts_the_fab_and_reserves_its_height(self):
        route = ROUTE.read_text(encoding="utf-8")
        self.assertIn("LocalDock provides appFab", route)
        self.assertIn("DockHost(appFab, hidden = fabHider.hidden)", route)
        self.assertIn("Column(modifier = Modifier.fillMaxSize())", route)
        self.assertIn(".weight(1f)", route)
        self.assertNotIn("FabStripSpace", route)
        self.assertNotIn("consumeWindowInsets(WindowInsets.navigationBars)", route)
        self.assertLess(route.index("NavDisplay("), route.index("DockHost(appFab"))

    def test_fab_strip_is_only_drawn_while_a_page_claims_it(self):
        fab = APP_FAB.read_text(encoding="utf-8")
        host = APP_FAB.with_name("DockHost.kt").read_text()
        self.assertNotIn("state.active ?: return", host)
        self.assertEqual(host.count(".testTag(DOCK_TAG)"), 1)
        self.assertNotIn("reservesStrip", fab)
        self.assertNotIn("FabStripSpace", fab)
        self.assertIn("StripWithSides(", host)
        self.assertIn("wheelCenters = wheelTargets", host)
        self.assertIn("FabWheelTargets(", host)
        self.assertNotIn("FloatingActionButton(", fab + host)
        self.assertIn(".border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = t), shape)", host)
        self.assertIn("navigationBars.getBottom(density)", host)
        self.assertIn("claims[screen]?.owner === owner", fab)

    def test_clipped_surface_keeps_badge_and_ring_outside(self):
        host = APP_FAB.with_name("DockHost.kt").read_text()
        body = host.split("val body = Modifier.graphicsLayer", 1)[1].split("Box(placement,", 1)[0]
        self.assertLess(body.index(".shadow("), body.index(".clip(shape)"))
        for layer in (".then(decoration)", ".background(background)", "composer.water(t)"):
            self.assertLess(body.index(".clip(shape)"), body.index(layer))
        placement = host.split("Box(placement,", 1)[1].split("FabWheelTargets(", 1)[0]
        self.assertIn("EditorSlot(composer, t, hit)", placement)
        self.assertIn("\n                CircularProgressIndicator(", placement)
        self.assertIn("\n                    Badge(", placement)
        self.assertNotIn("Badge(", host.split("private fun FabFace(", 1)[1])
        water = (APP_FAB.parents[1] / "ai/FabWater.kt").read_text()
        self.assertIn("(1f - 4f * expansion).coerceIn(0f, 1f)", water)

    def test_fab_only_adds_scroll_tail_not_window_insets(self):
        fab = APP_FAB.read_text(encoding="utf-8")
        scaffold = APP_FAB.with_name("DockScaffold.kt").read_text(encoding="utf-8")
        self.assertIn("internal val FabStripHeight = FabDockOffset + DockSize / 2 + FabStripPadding", fab)
        self.assertIn("contentWindowInsets: WindowInsets = ScaffoldDefaults.contentWindowInsets", scaffold)
        self.assertIn("contentWindowInsets = contentWindowInsets,", scaffold)
        self.assertIn("viewport.calculateBottomPadding() + clearance", scaffold)
        self.assertNotIn("withDockStrip", scaffold)
        self.assertNotIn(".padding(", scaffold)
        for page in sorted(PAGES.rglob("*.kt")):
            source = page.read_text(encoding="utf-8")
            self.assertNotIn("import androidx.compose.material3.Scaffold\n", source, page)
            if "DockScaffold as Scaffold" in source:
                self.assertRegex(source, r"\bScaffold\s*[({]", page)
        self.assertNotIn("FabStripHeight", ROUTE.read_text(encoding="utf-8"))
        chat = (PAGES / "chat/ChatPage.kt").read_text(encoding="utf-8")
        self.assertIn("fabClearance: Dp = 0.dp", scaffold)
        self.assertNotIn("fabClearance =", chat)
        self.assertIn("+ PageDockClearance", chat.split("val browsePadding =", 1)[1])
        for page in PAGES.rglob("*.kt"):
            source = page.read_text(encoding="utf-8")
            if "ProvidePageDock(" in source or page.name == "SettingProviderModels.kt":
                self.assertIn("PageDockClearance", source, page)
            else:
                self.assertNotIn("PageDockClearance", source, page)
        skill = (PAGES / "extensions/skills/SkillDetailPage.kt").read_text()
        self.assertIn("fabClearance = if (readOnly) 0.dp else PageDockClearance", skill)

    def test_preview_and_translation_use_fixed_page_actions(self):
        for page in PAGES.rglob("*.kt"):
            self.assertNotRegex(page.read_text(), r"(?:AnchoredDockAction|FloatingActionButton)\s*\(", page)
        chat = (PAGES / "chat/ChatPage.kt").read_text()
        preview = chat.split("val showPreviewDock = view.showsPreview", 1)[1].split("val densityForInsets", 1)[0]
        self.assertIn("ProvidePageDock(", preview)
        self.assertIn("actions.onViewChange(ChatPageView.Messages)", preview)
        translator = (PAGES / "translator/TranslatorPage.kt").read_text()
        dock = translator.split("ProvidePageDock(", 1)[1].split("Scaffold(", 1)[0]
        self.assertEqual(dock.count("DockAction("), 2)
        self.assertIn("translationLanguageName(targetLanguage)", dock)
        self.assertIn("if (translating) vm.cancelTranslation() else if (canTranslate) vm.translate()", dock)
        self.assertIn("avoidIme = true", dock)
        self.assertNotIn("HorizontalFloatingToolbar", translator)
        self.assertIn(".imePadding()", translator)
        self.assertIn("bottom = PageDockClearance", translator)
        self.assertIn("1 -> listOf(sides[0], primary)", APP_FAB.read_text())
        row = APP_FAB.with_name("HomeDock.kt").read_text()
        self.assertIn("primaryIndex = dock.primaryIndex", row)
        self.assertIn("primaryIndex: Int get() = actions.size / 2", row)

    def test_fixed_headers_do_not_shorten_the_scrolling_viewport(self):
        for name in ("assistant/AssistantPage", "assistant/detail/AssistantMemoryPage",
                     "assistant/detail/AssistantExtensionsPage", "backup/BackupPage",
                     "extensions/QuickMessagesPage", "extensions/PromptPage", "log/LogPage",
                     "extensions/workspace/WorkspaceDetailPage", "quickstart/QuickStartPage",
                     "search/SearchPage", "setting/SettingProviderDetailPage", "setting/SettingMediaPage",
                     "setting/SettingMediaProviderDetailPage", "setting/SettingMcpDetailPage",
                     "setting/SettingSpeechPage", "translator/TranslatorPage"):
            text = (PAGES / (name + ".kt")).read_text(encoding="utf-8")
            self.assertRegex(text, r"\.padding\(\w+\.viewport\)", name)
            self.assertNotRegex(text, r"\.consumeWindowInsets\((it|innerPadding|contentPadding)\)", name)
        for name in ("SettingProviderDetailPage", "SettingProviderModels"):
            provider = (PAGES / "setting" / (name + ".kt")).read_text(encoding="utf-8")
            self.assertNotIn("bottom = 128.dp", provider)
            self.assertIn("PageDockClearance", provider)
        for name in ("Basic", "LocalTool", "Prompt", "Request"):
            form = (PAGES / f"assistant/detail/Assistant{name}Page.kt").read_text(encoding="utf-8")
            self.assertIn("innerPadding = innerPadding.viewport", form)
            self.assertLess(form.index(".verticalScroll("), form.index(".padding(bottom = 16.dp)"))

    def test_chat_slot_is_independent_of_system_and_selection_bars(self):
        anchor = APP_FAB.with_name("DockAnchor.kt").read_text(encoding="utf-8")
        self.assertIn("(FabStripHeight - 8.dp).toPx()", anchor)
        slot = anchor.split("fun slot(): Modifier", 1)[1].split("internal data class FabDock", 1)[0]
        self.assertNotIn("compact", slot)
        self.assertNotIn("wheelActive", slot)
        self.assertIn("Spacer(Modifier.width(ChatFabSize).then(anchor.slot()))", anchor)
        history = (PAGES / "history/HistoryPage.kt").read_text(encoding="utf-8")
        self.assertIn("HistorySelectionBar(", history)
        self.assertIn(".navigationBarsPadding()", history)
        self.assertNotIn("PageDockClearance", history)
        imggen = (PAGES / "imggen/LegacyImageHistoryPage.kt").read_text(encoding="utf-8")
        self.assertNotIn("bottomBar =", imggen)
        stats = (PAGES / "stats/StatsPage.kt").read_text(encoding="utf-8")
        self.assertIn("bottomInset: Dp = 0.dp", stats)
        self.assertIn("Spacer(Modifier.height(bottomInset))", stats)
        # 统计页固定顶栏在 Scaffold topBar；滚动区用尾部 spacer 让出导航栏与 FAB，不缩短视口。
        self.assertIn(".verticalScroll(", stats)
        self.assertNotIn("navigationBarsPadding()", stats)
        self.assertIn("padding.calculateBottomPadding()", stats)
        self.assertIn("innerPadding.calculateBottomPadding()", stats)
        home = (PAGES / "home/HomePage.kt").read_text(encoding="utf-8")
        self.assertIn("val contentPadding = innerPadding", home)
        for name in ("extensions/QuickMessagesPage.kt", "extensions/skills/SkillDetailPage.kt",
                     "extensions/workspace/WorkspacePage.kt",
                     "mediacreation/MediaCreationSessionsPage.kt", "setting/SettingWebPage.kt"):
            self.assertNotIn("bottom = 96.dp", (PAGES / name).read_text(encoding="utf-8"), name)
        skills = (PAGES / "extensions/skills/SkillsPage.kt").read_text(encoding="utf-8")
        self.assertNotIn("16.dp + 72.dp", skills)

    def test_chat_home_and_page_docks_share_compact_geometry(self):
        dimensions = APP_FAB.read_text().split("internal object DockDimensions {", 1)[1].split("}", 1)[0]
        for value in ("ButtonSize = 36.dp", "IconSize = 24.dp", "Margin = 4.dp",
                      "Height = ButtonSize + Margin * 2", "CornerRadius = Height / 2",
                      "ButtonRadius = CornerRadius - Margin", "CompactInset = 32.dp", "ExpandedInset = 8.dp"):
            self.assertIn(value, dimensions)
        host = APP_FAB.with_name("DockHost.kt").read_text()
        self.assertIn("docked -> DockDimensions.CornerRadius", host)
        self.assertIn("if (imeBottom > 0) DockDimensions.ExpandedInset else DockDimensions.CompactInset", host)
        self.assertIn("maxOf(navBottom, imeBottom)", host)
        self.assertIn("safe.getLeft(density, direction) + inset", host)
        self.assertIn("safe.getRight(density, direction) - inset", host)
        self.assertIn("(bottom - inset)", host)
        row = APP_FAB.with_name("HomeDock.kt").read_text()
        self.assertIn("RowHeight = DockDimensions.ButtonSize", row)
        self.assertIn("Gap = DockDimensions.Margin", row)
        self.assertEqual(2, row.count(".padding(DockDimensions.Margin)"))
        self.assertIn(".clip(RoundedCornerShape(DockDimensions.ButtonRadius))", row)
        self.assertIn("Arrangement.spacedBy(Gap)", row)
        self.assertIn("PageDockClearance = DockDimensions.CompactInset + DockDimensions.Height + 8.dp", row)
        self.assertIn("HomeDockClearance = HomeDockTabsClearance + RowHeight + Gap", row)
        self.assertIn("HomeDockShift = (RowHeight + Gap) / 2", row)

    def test_expanded_dock_handoff_uses_last_placed_surface(self):
        host = APP_FAB.with_name("DockHost.kt").read_text()
        self.assertIn("val transitionKey = if (docked) claim?.owner else mode", host)
        self.assertIn("val startFrame = remember(transitionKey)", host)
        self.assertIn("if (waiting) lastEditor.frame else startFrame", host)
        self.assertEqual(2, host.count("contentProgress = if (waiting) 1f else fraction"))
        dock = APP_FAB.with_name("HomeDock.kt").read_text()
        self.assertIn("* contentProgress", dock)
        self.assertIn("FabFrame(bottomCenter, lastEditor.surfaceWidth, lastEditor.surfaceHeight)", host)
        self.assertIn("lerp(source.bottomCenter, targetBottom, fraction)", host)
        self.assertNotIn("lerp(source.center,", host)
        for axis in ("width", "height"):
            target = "target" + axis.capitalize()
            self.assertIn(f"lerp(source?.{axis} ?: {target}, {target}, fraction)", host)

    def test_chat_slot_uses_local_insets_not_animated_page_coordinates(self):
        anchor = APP_FAB.with_name("DockAnchor.kt").read_text()
        host = APP_FAB.with_name("DockHost.kt").read_text()
        chat = (APP_FAB.parents[1] / "ai/ChatInput.kt").read_text()
        self.assertIn("Box(anchor.pane())", chat)
        self.assertIn("pane.localPositionOf(coordinates, Offset.Zero)", anchor)
        self.assertNotIn("positionInRoot()", anchor)
        self.assertIn("pane.size.height - local.y - coordinates.size.height - imeLiftPx", anchor)
        self.assertIn("direction == LayoutDirection.Ltr", anchor)
        self.assertIn("hostWidth - paneWidth", anchor)
        self.assertIn("slot?.resolve(constraints.maxWidth, constraints.maxHeight", host)
        self.assertNotIn("slot.left - origin.x", host)

    def test_dock_slides_as_a_group_without_restarting_on_route_handoff(self):
        host = APP_FAB.with_name("DockHost.kt").read_text()
        self.assertIn("val slide = remember { Animatable(1f) }", host)
        self.assertIn("LaunchedEffect(hideTarget, slideSpec)", host)
        self.assertIn("unclaimed && retiring", host)
        self.assertIn("val progress by key(bar != null)", host)
        placement = host.split("val placement = Modifier.layout", 1)[1].split("Box(placement,", 1)[0]
        self.assertIn("lerp(top, limits.maxHeight, hide)", placement)
        self.assertNotIn("1f - hide", placement)
        self.assertNotIn("translationY = hide * size.height", host)

    def test_compact_composer_keeps_the_dock_and_editor_while_wheel_morphs(self):
        host = APP_FAB.with_name("DockHost.kt").read_text()
        self.assertIn("composer?.compact == true && (holding || wheelState.voiceHeld)", host)
        self.assertIn("val t = dockProgress * (1f - squeeze)", host)
        self.assertIn("anchor.expansion = if (hasComposer) dockProgress else 0f", host)
        self.assertIn("lerp(restCenter, target, dockProgress)", host)
        self.assertIn("Modifier.matchParentSize().wrapContentSize(unbounded = true)", host)
        container = (APP_FAB.parents[1] / "ai/ChatInputContainer.kt").read_text()
        self.assertIn("compact = !expanded", container)
        row = (APP_FAB.parents[1] / "ai/ComposerActions.kt").read_text()
        self.assertLess(row.index("field(SingleLineExpansion("), row.index(".then(compactHit)"))
        self.assertLess(row.index(".then(compactHit)"), row.index("more(unit)"))
        self.assertIn("val modelBase = composerModelButtonsWidth(unit, hasReasoning)", row)
        self.assertIn("val left = composerLeftButtonsWidth(unit, hasReasoning)", row)
        self.assertIn("modelBase + spare * progress, false, true,", row)
        fields = (APP_FAB.parents[1] / "ai/ChatInputFields.kt").read_text()
        self.assertIn("CompactComposerHeight = DockDimensions.Height", row)
        self.assertIn("ComposerButtonSize = DockDimensions.ButtonSize", row)
        self.assertIn("ComposerButtonIconSize = DockDimensions.IconSize", row)
        self.assertIn("ComposerButtonMargin = DockDimensions.Margin", row)
        self.assertIn("else -> Color.Transparent", row)
        self.assertIn("primary -> if (stop) colors.error else colors.primary", row)
        self.assertIn(".background(background)", row)
        self.assertNotIn(".background(background.copy(", row)
        self.assertIn("val right = composerRightButtonsWidth(unit, extras)", row)
        self.assertIn("field(SingleLineExpansion(progress, left, right))", row)
        self.assertNotIn("Spacer(Modifier.width(2.dp", row)
        self.assertIn("Spacer(Modifier.width(ComposerButtonMargin))", row)
        self.assertIn("Spacer(Modifier.width(ComposerButtonMargin * recordingSlot))", row)
        chat = (APP_FAB.parents[1] / "ai/ChatInput.kt").read_text()
        self.assertIn("Box(Modifier.padding(horizontal = ComposerButtonMargin))", chat)
        self.assertIn("ComposerCornerRadius = DockDimensions.CornerRadius", row)
        self.assertIn("DockDimensions.ButtonRadius", row)
        self.assertIn(".width(width).height(ComposerButtonSize)", row)
        self.assertIn(".height(ComposerButtonSize)", row)
        self.assertNotIn("LocalJoinedActionHeight", row)
        self.assertNotIn("val rowHeight", row)
        self.assertIn("padding(vertical = ComposerButtonMargin)", row)
        self.assertIn("ComposerButtonSize - lineHeight", fields)
        self.assertIn("lerp(ComposerButtonSize, 200.dp, t)", fields)
        self.assertIn("cornerRadius = ComposerCornerRadius", container)
        self.assertIn("composer.cornerRadius * (1f - composer.fullscreen)", host)
        self.assertIn("anchor?.surfaceBounds = Rect(", host)
        self.assertIn("anchor.editorHeight = dockHeight", host)
        wheel = APP_FAB.with_name("DockWheel.kt").read_text()
        self.assertIn("(change.position - down.position).getDistance() > viewConfiguration.touchSlop", wheel)
        # ChatUsageOverlay.kt 现在只承载顶栏用量按钮；浮条定位与 Dock 联动逻辑已移除。
        overlay = (APP_FAB.parents[1] / "ai/ChatUsageOverlay.kt").read_text()
        self.assertIn("fun ChatUsageButton(", overlay)
        self.assertNotIn("usageStripOffset", overlay)
        self.assertNotIn("usageHeightPx", overlay)
        self.assertNotIn("UsageStripHeight", overlay + container)
        self.assertNotIn("anchor.editorHeight + anchor.fabLiftPx", overlay)

    def test_fab_and_wheel_pages_do_not_capture_a_transition_source(self):
        route = ROUTE.read_text(encoding="utf-8")
        launcher = (APP / "ui/activity/FabPageActivity.kt").read_text()
        sources = [APP_FAB, APP_FAB.with_name("DockHost.kt"), APP_FAB.with_name("DockWheel.kt"),
                   PAGES / "home/HomePage.kt", PAGES / "chat/ChatPage.kt", ROUTE,
                   APP / "ui/activity/ContainerLauncher.kt", APP / "ui/components/ai/ChatUsageOverlay.kt"]
        for path in sources:
            self.assertNotRegex(path.read_text(), r"NewChatReveal|FabSource|FabWheelExit|takeTransitionSource|ContainerSource\.fromWheel", path)
        self.assertIn("routeEnter(targetState.previousEntries.isEmpty(), routeMotion)", route)
        self.assertIn("launcher.launch(intent)", launcher)
        self.assertNotRegex(launcher, r"containerOptions|PixelCopy|installContainerTransform")
        self.assertNotIn("navigator.navigate(Screen.Home)", route)

    def test_wheel_destinations_have_an_activity(self):
        import re
        launcher = (APP / "ui/activity/FabPageActivity.kt").read_text()
        pages = set(re.findall(r"Screen\.(\w+)", launcher))
        self.assertNotIn("openFromFab(Screen.", ROUTE.read_text())
        for path in (PAGES / "home/HomePage.kt", PAGES / "chat/ChatPage.kt"):
            source = path.read_text()
            if path.name == "ChatPage.kt":
                source = source.split("onFloatingBarItemClick =", 1)[1].split("modifier = modifier,", 1)[0]
            requested = set(re.findall(r"(?:openFromFab|open)\(Screen\.(\w+)", source))
            self.assertTrue(requested, path)
            self.assertFalse(requested - pages, (path, requested - pages))

    def test_scrolling_hides_the_fab_until_it_settles(self):
        fab = APP_FAB.read_text(encoding="utf-8")
        route = ROUTE.read_text(encoding="utf-8")
        self.assertIn("FAB_IDLE_REVEAL_MILLIS", fab)
        self.assertIn("rememberDockHider()", route)
        self.assertIn(".then(fabScroll)", route)
        fab_source = (Path(__file__).resolve().parents[2] / "app/src/main/java/me/rerere/rikkahub/ui/components/dock/Dock.kt").read_text()
        self.assertIn("Modifier.nestedScroll(connection)", fab_source)
        self.assertIn("DockHost(appFab, hidden = fabHider.hidden)", route)
        self.assertIn("if (consumed.y != 0f) hider.onScroll()", fab)

    def test_fab_keeps_its_place_and_rolls_its_icon_across_pages(self):
        fab = APP_FAB.read_text(encoding="utf-8")
        host = APP_FAB.with_name("DockHost.kt").read_text()
        self.assertIn("label = \"appFabIconRoll\"", fab)
        self.assertIn("slideInVertically { it }", fab)
        self.assertIn("slideOutVertically { -it }", fab)
        transition = APP_FAB.with_name("DockSideTransition.kt").read_text(encoding="utf-8")
        self.assertNotIn("key(sideSpec.sides.size)", host)
        self.assertIn("fabSideIndex(position, sideCount)", fab)
        self.assertIn("travelTo(index, x)", fab)
        self.assertIn("FabSideHighlight(sideCount, spec.highlight, fourFraction", fab)
        self.assertIn("app_fab_highlight", transition)
        # 固定坐标：不再按 owner 插值滑动，也不再跟页面锚点走
        self.assertNotIn("rememberFabPosition", fab + host)
        self.assertIn("FabDockOffset", fab)
        self.assertIn("val restCenter = Offset(centerX, stripCenter)", host)
        self.assertIn("holding = holding", host)
        # 侧键和轮盘格子是同一颗悬浮按钮：同一个组件、同一条光谱描边、同一档阴影
        self.assertIn("fun FabSpectrumButton(", fab)
        self.assertIn("fabSidesToWheel", fab)
        self.assertIn("wheelCenters.getOrNull(slot)", fab)
        self.assertIn("translationX = dx * travel", fab)
        self.assertIn("translationY = dy * travel", fab)
        wheel = APP_FAB.with_name("DockWheel.kt").read_text(encoding="utf-8")
        self.assertIn("FabSpectrumButton(", wheel)
        self.assertEqual(fab.count("FabSpectrumButton("), 2, "side button + definition only")
        self.assertIn("shadowElevation = if (emphasis > 0.5f) 6.dp else 2.dp", fab)
        self.assertNotIn("shadowElevation = if (active) 6.dp else 2.dp", wheel)
        # 侧键占的轮盘格子不再重复画，由侧键自己滑上去
        self.assertIn("carriedBySides", host)
        self.assertIn("skip = carriedBySides", host)
        self.assertIn("internal fun FabWheelTargets(", wheel)

    def test_only_visual_content_rolls_inside_the_existing_side_button(self):
        fab = APP_FAB.read_text(encoding="utf-8")
        transition = APP_FAB.with_name("DockSideTransition.kt").read_text(encoding="utf-8")
        self.assertIn("FabSideFace(val icon: ImageVector, val label: String)", transition)
        self.assertIn("targetState = face", transition)
        self.assertIn("slideInVertically(slide)", transition)
        self.assertIn("slideOutVertically(slide)", transition)
        self.assertIn("rememberFixedSpec<IntOffset>", transition)
        self.assertNotIn(".clickable(", transition)
        self.assertIn("contentDescription = null", transition)
        self.assertIn("content.semantics { contentDescription = label }", fab)
        self.assertIn("remember(faces)", fab)
        self.assertIn("animateColorAsState(drawing.color", fab)
        self.assertIn("sideEnabled && index != null && opacity > 0f", fab)
        self.assertIn("if (enabled) Modifier else Modifier.clearAndSetSemantics {}", fab)

    def test_pages_hand_their_primary_action_to_the_global_fab(self):
        pages = [
            "stats/StatsPage.kt",
            "extensions/QuickMessagesPage.kt",
            "extensions/skills/SkillsPage.kt",
            "extensions/skills/SkillDetailPage.kt",
            "extensions/workspace/WorkspacePage.kt",
            "mediacreation/MediaCreationSessionsPage.kt",
            "setting/SettingWebPage.kt",
        ]
        for page in pages:
            source = (PAGES / page).read_text(encoding="utf-8")
            self.assertIn("ProvidePageDock(", source, page)
            self.assertNotIn("floatingActionButton = {", source, page)
        home = (PAGES / "home/HomePage.kt").read_text(encoding="utf-8")
        self.assertIn("ProvideDock(", home)
        self.assertIn("FloatingBarContent.HomeNavigation(", home)

    def test_only_explicit_page_actions_get_a_dock(self):
        route = ROUTE.read_text(encoding="utf-8")
        dock = APP_FAB.read_text(encoding="utf-8")
        self.assertNotIn("fallbackFab", route)
        self.assertNotIn("presentFallback", route + dock)
        self.assertNotIn("PageDockSpec(", route)
        self.assertIn("get() = route()?.let { claims[it] }", dock)
        self.assertIn("LocalFabLauncher provides openFromFab", route)
        provider = (PAGES / "setting/SettingProviderDetailPage.kt").read_text(encoding="utf-8")
        self.assertIn("ProvidePageDock(", provider)

class DockGlobalContractTest(unittest.TestCase):
    def test_dock_owns_global_action_state_and_route_host(self):
        app = Path(__file__).resolve().parents[2] / "app/src/main/java/me/rerere/rikkahub"
        component = app / "ui/components/dock"
        self.assertTrue((component / "Dock.kt").is_file())
        self.assertTrue((component / "DockHost.kt").is_file())
        dock = (component / "Dock.kt").read_text(encoding="utf-8")
        host = (component / "DockHost.kt").read_text(encoding="utf-8")
        route = (app / "RouteActivity.kt").read_text(encoding="utf-8")
        for api in ("data class DockAction", "data class DockActionSpec", "class DockState", "fun ProvideDock("):
            self.assertIn(api, dock)
        self.assertIn("fun DockHost(state: DockState", host)
        self.assertIn("DockHost(appFab", route)
        self.assertIn("LocalDock provides appFab", route)

    def test_no_legacy_fab_package_or_public_fab_host_api_remains(self):
        app = Path(__file__).resolve().parents[2] / "app/src"
        sources = [p for base in (app / "main", app / "test") for p in base.rglob("*.kt")]
        all_kotlin = "\n".join(p.read_text(encoding="utf-8") for p in sources)
        self.assertNotIn("ui.components.fab", all_kotlin)
        for retired in ("class AppFabState", "fun AppFabHost(", "fun ProvideAppFab(", "data class AppFabSpec"):
            self.assertNotIn(retired, all_kotlin)
        self.assertFalse((app / "main/java/me/rerere/rikkahub/ui/components/fab").exists())
