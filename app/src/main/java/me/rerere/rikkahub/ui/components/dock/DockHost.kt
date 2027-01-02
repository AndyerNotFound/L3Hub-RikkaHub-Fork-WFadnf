package me.rerere.rikkahub.ui.components.dock

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Badge
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import me.rerere.rikkahub.ui.components.ui.effectSurface
import me.rerere.rikkahub.ui.components.ui.effectSurfaceAlpha
import me.rerere.rikkahub.ui.components.ui.rememberDockBackdrop
import me.rerere.rikkahub.ui.context.LocalSettings
import me.rerere.rikkahub.ui.theme.LocalUiSlots
import me.rerere.rikkahub.ui.theme.rememberEffectsSpec
import me.rerere.rikkahub.ui.theme.rememberFixedSpec

internal val NoFabAction: () -> Unit = {}

/** One permanent body outside NavDisplay. Only the page slots and gesture session change owners. */
@Composable
fun DockHost(state: DockState, modifier: Modifier = Modifier, hidden: Boolean = false) {
    val claim = state.active
    val density = claim?.anchor?.density ?: LocalDensity.current
    CompositionLocalProvider(LocalDensity provides density) {
        FabOverlay(claim, modifier, hidden)
    }
}

@Composable
private fun FabOverlay(
    claim: FabClaim?, modifier: Modifier, hidden: Boolean,
) {
    // Bridge the short gap between a stack update and the incoming page's first layout.
    // Retain only presentation data: never a stale page callback, editor or gesture.
    var lastBar by remember { mutableStateOf<FloatingBarSpec?>(null) }
    val readyBar = claim?.bar?.takeIf { bar ->
        val chat = bar.content as? FloatingBarContent.ChatEditor
        chat == null || chat.anchor.dock != null
    }
    val ready = readyBar != null
    if (readyBar != null) {
        SideEffect {
            // Keep only inert presentation while a chat anchor waits for first layout.
            lastBar = readyBar.presentationOnly()
        }
    }
    val bar = readyBar ?: lastBar
    val spec = bar?.action
    val anchor = claim?.anchor?.takeIf { ready }
    val composer = (readyBar?.content as? FloatingBarContent.ChatEditor)?.composer
    val slot = anchor?.dock
    val home = (bar?.content as? FloatingBarContent.HomeNavigation)?.dock
    val pageDock = (bar?.content as? FloatingBarContent.PageActions)?.dock
    val docked = home != null || pageDock != null
    val visible = readyBar?.action?.visible == true && (anchor != null || docked || !hidden)
    var retiring by remember { mutableStateOf(false) }
    // 新页已声明聊天栏时等它量完，不把锚点尚未就绪当成没有 Dock。
    val unclaimed = claim == null
    LaunchedEffect(unclaimed) {
        if (unclaimed) delay(80)
        retiring = unclaimed
    }
    val hideTarget = if (ready) !visible else lastBar?.action?.visible != true || (unclaimed && retiring)
    val slide = remember { Animatable(1f) }
    val slideSpec = rememberFixedSpec<Float>(240)
    LaunchedEffect(hideTarget, slideSpec) {
        slide.animateTo(if (hideTarget) 1f else 0f, slideSpec)
    }
    val hide by slide.asState()
    // 离场画完就卸下旧按钮和标签，未声明 Dock 的页面不保留上一页的点击区域。
    if (unclaimed && retiring && hide == 1f && lastBar != null) SideEffect { lastBar = null }
    val lastEditor = remember { EditorGeometry() }
    val waiting = !ready && lastBar != null && lastEditor.frame != null
    val expanded = composer?.expanded == true || composer?.compact == true || docked || waiting
    // 首次挂载就按最终尺寸滑入，只有同一栏内部的 FAB / 编辑器切换才做形变。
    val progress by key(bar != null) {
        animateFloatAsState(if (expanded) 1f else 0f,
            rememberFixedSpec(if (expanded) 280 else 200), label = "composerBounds")
    }
    val dockProgress = progress.coerceIn(0f, 1f)
    // 两端都已展开时 dockProgress 不变。只在栏类型交接时捕获上一帧，
    // 同页换行、键盘和轮盘仍直接跟随原 FAB 布局，不追着每次测量重启动画。
    val mode = when {
        waiting -> lastEditor.mode
        !expanded -> null
        else -> bar?.content?.let { it::class }
    }
    // 普通页面的 dock 即使类型相同，也按页面 owner 交接；首页 Pager 自身滑动不重启。
    val transitionKey = if (docked) claim?.owner else mode
    val startFrame = remember(transitionKey) { if (mode != null) lastEditor.frame else null }
    val handoff = remember(transitionKey) { Animatable(if (startFrame == null) 1f else 0f) }
    val handoffSpec = rememberFixedSpec<Float>(280)
    LaunchedEffect(handoff) {
        if (startFrame != null) handoff.animateTo(1f, handoffSpec)
    }
    val source = if (waiting) lastEditor.frame else startFrame
    val fraction = if (waiting) 0f else handoff.value.coerceIn(0f, 1f)
    val wheelState = remember(claim?.owner) { FabWheelState() }
    val holding = wheelState.open

    val round = holding || wheelState.voiceHeld || composer?.microphone == true
    // 轮盘只收拢外壳。编辑器按原宽度挂载，页面占位和手势原点不跟随外壳缩小。
    val squeeze by key(claim?.owner) {
        fabSidesToWheel((docked && holding) || (composer?.compact == true && (holding || wheelState.voiceHeld)))
    }
    val t = dockProgress * (1f - squeeze)
    if (anchor != null) SideEffect { anchor.wheelActive = holding || wheelState.voiceHeld }
    // 让轮盘、录音、生成环接力使用同一块表面。手势中途反向时从当前帧继续。
    val roundProgress by animateFloatAsState(
        if (round) 1f else 0f, rememberFixedSpec(170), label = "fabRound",
    )
    val ringProgress by animateFloatAsState(
        if (!round && composer?.ring == true) 1f else 0f, rememberFixedSpec(170), label = "fabRing",
    )
    val baseSide = androidx.compose.ui.unit.lerp(DOCK_ACTION_DP.dp, 48.dp, ringProgress)
    val side = androidx.compose.ui.unit.lerp(baseSide, 72.dp, roundProgress)
    val baseRadius = androidx.compose.ui.unit.lerp(16.dp, 24.dp, ringProgress)
    val radius = androidx.compose.ui.unit.lerp(baseRadius, 36.dp, roundProgress)
    val target = spec?.containerColor?.takeUnless { it == Color.Unspecified }
        ?: FloatingActionButtonDefaults.containerColor
    val tint by animateColorAsState(target, rememberEffectsSpec(), label = "fabTint")
    val editorRadius = when {
        docked -> DockDimensions.CornerRadius
        composer != null -> composer.cornerRadius * (1f - composer.fullscreen)
        else -> lastEditor.radius
    }
    val shape = RoundedCornerShape(androidx.compose.ui.unit.lerp(radius, editorRadius, t))
    val surface = when {
        docked -> LocalUiSlots.current.inputBar
        composer != null -> lerp(composer.editorColor, composer.opaqueColor.copy(alpha = 1f), composer.fullscreen)
        else -> lastEditor.color
    }
    val restingBackground = if (composer == null) lerp(tint, surface, t) else lerp(
        lerp(tint, composer.editorColor, t), composer.opaqueColor.copy(alpha = 1f), composer.fullscreen,
    )
    val density = LocalDensity.current
    val navBottom = WindowInsets.navigationBars.getBottom(density)
    var origin by remember { mutableStateOf(Offset.Zero) }
    BoxWithConstraints(modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }) {
        val imeBottom = if (pageDock?.avoidIme == true) WindowInsets.ime.getBottom(density) else 0
        val bottom = constraints.maxHeight - maxOf(navBottom, imeBottom)
        val centerX = constraints.maxWidth / 2f
        val stripCenter = with(density) { bottom - FabDockOffset.toPx() }
        val interactive = visible && !expanded && hide < 1f && dockProgress == 0f
        val dock = if (docked) {
            val safe = WindowInsets.safeDrawing
            val direction = LocalLayoutDirection.current
            val edgeInset = if (imeBottom > 0) DockDimensions.ExpandedInset else DockDimensions.CompactInset
            val inset = with(density) { edgeInset.roundToPx() }
            val left = safe.getLeft(density, direction) + inset
            val right = constraints.maxWidth - safe.getRight(density, direction) - inset
            FabDock(left.toFloat(), (bottom - inset).toFloat(), (right - left).coerceAtLeast(1))
        } else slot?.resolve(constraints.maxWidth, constraints.maxHeight, LocalLayoutDirection.current)
        val width = (dock?.width ?: constraints.maxWidth)
            .coerceIn(1, constraints.maxWidth.coerceAtLeast(1))
        // 聊天页的轮盘沿用首页的半径，手势原点取单行栏的实测中心。
        val fabSize = DOCK_ACTION_DP.dp
        val wheelRadius = minOf(132.dp, (with(density) { width.toDp() } - fabSize) / 2).coerceAtLeast(1.dp)
        val wheelPx = with(density) { wheelRadius.toPx() }
        val wheelItems = spec?.wheel.orEmpty()
        val wheelTargets = remember(wheelItems.size, wheelPx) { wheelCenters(wheelItems.size, wheelPx) }
        // 手势随 owner 注销，同一组图标仍然滑完收起动画。
        val wheelProgress by key(wheelItems.map { it.icon }) { fabSidesToWheel(holding) }
        val wheelVisible = (holding || wheelProgress > 0f) && wheelItems.isNotEmpty()
        // 首页和页面栏滑出后才释放源；聊天输入栏只在轮盘展开期间借用整页源。
        val dockBackdrop = rememberDockBackdrop((docked && (visible || hide < 1f)) || wheelVisible)
        val wheelBackdrop = if (wheelVisible) dockBackdrop else null
        var compactCenter by remember(wheelState) { mutableStateOf<Offset?>(null) }
        val selected = wheelState.selected
        val wheelDiameter = minOf(48.dp, wheelRadius * 0.39f)
        // 轮盘上跟侧键重合的格子，交给侧键自己滑过去画。
        val sideSlots = spec?.sides?.map { side ->
            wheelItems.indexOfFirst { it.icon == side.icon && it.label == side.label }
        }.orEmpty()
        val carriedBySides = sideSlots.filter { it >= 0 }.toSet()
        val currentSides = spec?.takeIf { it.sides.size == 2 || it.sides.size == 4 }
        // 侧键也滑过导航栏，离场期间不再响应点击。
        val sideInset = navBottom + with(density) { FabStripPadding.roundToPx() }
        AnimatedVisibility(
            visible = visible && currentSides != null,
            enter = slideInVertically(rememberFixedSpec(240)) { it + sideInset },
            exit = slideOutVertically(rememberFixedSpec(240)) { it + sideInset },
            modifier = Modifier.align(Alignment.BottomCenter)
                .padding(bottom = with(density) { sideInset.toDp() }),
        ) {
            // 只在整组退出时需要旧画面；随 AnimatedVisibility 销毁，不带走旧页的操作。
            var previous by remember { mutableStateOf<DockActionSpec?>(null) }
            if (currentSides != null) {
                SideEffect {
                    previous = currentSides.copy(
                        onClick = NoFabAction,
                        sides = currentSides.sides.map { it.copy(onClick = NoFabAction) },
                        wheel = emptyList(),
                    )
                }
            }
            val sideSpec = currentSides ?: previous
            if (sideSpec != null) {
                StripWithSides(
                    sideSpec,
                    enabled = visible && interactive && currentSides != null,
                    holding = holding,
                    travel = wheelProgress,
                    wheelCenters = wheelTargets,
                    wheelDiameterPx = with(density) { wheelDiameter.toPx() },
                    selectedWheel = selected,
                    backdrop = wheelBackdrop,
                )
            }
        }
        val elevation = 6.dp * (1f - t)
        // Dock 变成轮盘中心时仍只着色一次。只有原本实色的独立 FAB 需要渐变到全局浓度。
        val decoration = when {
            dockBackdrop != null -> Modifier.effectSurface(
                shape = shape,
                baseColor = lerp(tint, composer?.opaqueColor ?: surface, t),
                hazeState = dockBackdrop,
                tintAlpha = if (docked || composer != null) null else {
                    val alpha = LocalSettings.current.displaySetting.effectSurfaceAlpha
                    androidx.compose.ui.util.lerp(1f, alpha, wheelProgress)
                },
            )
            composer != null && (expanded || t > 0f) -> composer.decoration(shape)
            else -> Modifier
        }
        val background = if (dockBackdrop == null) restingBackground else Color.Transparent
        val extended = spec?.expanded == true && !round && composer == null
        val extension by animateFloatAsState(
            if (extended) 1f else 0f, rememberFixedSpec(220), label = "fabExtension",
        )
        var lastLabel by remember { mutableStateOf("") }
        if (extended && spec != null && lastLabel != spec.label) SideEffect { lastLabel = spec.label }
        val label = if (extended) spec?.label.orEmpty() else lastLabel
        val restCenter = Offset(centerX, stripCenter)
        val editorDock = dock?.takeIf { docked || composer != null }?.let {
            Offset(it.left + it.width / 2f, it.bottom)
        }
        // 首页长按围绕上行主键收拢，内部反向位移，保持原指针与轮盘使用同一原点。
        val shift = if (home != null) HomeDockShift * squeeze else 0.dp
        if (editorDock != null && dockProgress > 0f) {
            SideEffect {
                lastEditor.radius = editorRadius
                lastEditor.color = composer?.opaqueColor ?: surface
            }
        }
        val placement = Modifier.layout { measurable, limits ->
            val child = measurable.measure(limits)
            layout(limits.maxWidth, limits.maxHeight) {
                // fabBounds 刚量完这一帧。换行或发送时不能拿上次重组的高度算中心，
                // 也不能用外层 Box 的高度代替表面高度（生成环和角标可能更高）。
                val lift = if (editorDock != null && anchor != null) {
                    anchor.updateFabLift(editing = expanded || dockProgress > 0f)
                } else 0
                val target = if (editorDock != null && dockProgress > 0f) {
                    val point = editorDock.copy(y = editorDock.y - lastEditor.height / 2f - shift.roundToPx())
                    lastEditor.center = point.copy(y = point.y - lift)
                    point
                } else lastEditor.center
                // 只插值形变。键盘移动多少就平移多少，即使收起动画比键盘先结束。
                val destination = if (target == null || dockProgress == 0f) restCenter
                    else androidx.compose.ui.geometry.lerp(restCenter, target, dockProgress)
                // 按底边交接，单、双行切换只向上伸缩。旧帧已含键盘抬升，不能再减一次。
                val targetBottom = destination.copy(y = destination.y + lastEditor.targetHeight / 2f - lift)
                val bottomCenter = if (source == null) targetBottom else {
                    androidx.compose.ui.geometry.lerp(source.bottomCenter, targetBottom, fraction)
                }
                lastEditor.mode = mode
                lastEditor.frame = if (mode != null && ready) {
                    FabFrame(bottomCenter, lastEditor.surfaceWidth, lastEditor.surfaceHeight)
                } else if (mode == null) null else lastEditor.frame
                // 整组从实际停靠位置滑到窗口外，包含底部留白和系统栏，不污染下一页的交接帧。
                val top = (bottomCenter.y - (lastEditor.surfaceHeight + child.height) / 2f).roundToInt()
                child.place(
                    (bottomCenter.x - child.width / 2f).roundToInt(),
                    androidx.compose.ui.util.lerp(top, limits.maxHeight, hide),
                )
            }
        }
        val body = Modifier.graphicsLayer {
            alpha = if (spec == null || hide == 1f) 0f else 1f
        }.testTag(DOCK_TAG)
            .then(if (visible) Modifier else Modifier.clearAndSetSemantics {})
            .shadow(elevation.coerceAtLeast(0.dp), shape, clip = false)
            .clip(shape)
            .then(decoration)
            .background(background)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = t), shape)
            .then(if (composer == null) Modifier else composer.water(t))
        Box(placement, contentAlignment = Alignment.Center) {
            Box(body.fabBounds(anchor, side, width, t, dockProgress, composer, docked, lastEditor, source, fraction), contentAlignment = Alignment.Center) {
                if (home != null && spec != null) {
                    key(claim?.owner) {
                        val collapsed = hidden && !holding
                        val hit = when {
                            readyBar?.action == null || !visible || collapsed || readyBar.action.loading -> Modifier
                            else -> fabHit(claim?.owner, readyBar.action, null, wheelRadius, wheelState)
                                .onGloballyPositioned {
                                    compactCenter = it.positionInRoot() - origin + Offset(it.size.width / 2f, it.size.height / 2f)
                                }
                        }
                        HomeDock(
                            dock = home, collapsed = collapsed,
                            hasBackdrop = dockBackdrop != null,
                            active = readyBar?.action != null && visible && !holding && t == 1f, progress = t,
                            contentProgress = if (waiting) 1f else fraction,
                            primaryHit = hit, modifier = Modifier.offset(y = shift),
                        )
                    }
                }
                if (pageDock != null && spec != null) {
                    key(claim?.owner) {
                        val hit = when {
                            readyBar?.action == null || !visible || readyBar.action.loading -> Modifier
                            else -> fabHit(claim?.owner, readyBar.action, null, wheelRadius, wheelState)
                                .onGloballyPositioned {
                                    compactCenter = it.positionInRoot() - origin + Offset(it.size.width / 2f, it.size.height / 2f)
                                }
                        }
                        PageDock(
                            dock = pageDock,
                            hasBackdrop = dockBackdrop != null,
                            active = readyBar?.action != null && visible && !holding && t == 1f,
                            progress = t,
                            contentProgress = if (waiting) 1f else fraction,
                            primaryHit = hit,
                        )
                    }
                }
                if (ready && composer != null && (expanded || t > 0f)) {
                    key(claim?.owner) {
                        val hit = if (composer.compact && visible && readyBar?.action != null) {
                            fabHit(claim?.owner, readyBar.action, composer, wheelRadius, wheelState)
                                .onGloballyPositioned {
                                    compactCenter = it.positionInRoot() - origin + Offset(it.size.width / 2f, it.size.height / 2f)
                                }
                        } else Modifier
                        EditorSlot(composer, t, hit)
                    }
                }
                if (spec != null && t < 1f) {
                    val foreground = if (composer == null) contentColorFor(target)
                        else if (tint.luminance() > 0.18f) Color.Black else Color.White
                    // 圆形 FAB 比单行栏高；不让图标参与编辑器测量，否则长按会挤动消息。
                    val face = if (docked || composer?.compact == true) {
                        Modifier.matchParentSize().wrapContentSize(unbounded = true)
                    } else Modifier
                    Box(face, contentAlignment = Alignment.Center) {
                        CompositionLocalProvider(LocalContentColor provides foreground) {
                            FabFace(spec, side, composer, t, extension, label) {
                                key(claim?.owner) {
                                    if (!interactive) Modifier else fabHit(
                                        claim?.owner, spec, composer, wheelRadius, wheelState,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            // 进度环随按钮外沿移动，淡出结束再卸载；放大时不会穿进按钮内部。
            val outerSide = side + (ChatFabSize - 48.dp) * ringProgress
            val faceAlpha = (1f - t * 3f).coerceIn(0f, 1f) * (1f - hide)
            if (ringProgress > 0f && faceAlpha > 0f) {
                CircularProgressIndicator(
                    Modifier.size(outerSide).graphicsLayer { alpha = faceAlpha * ringProgress },
                    color = tint,
                    strokeWidth = 4.dp,
                )
            }
            // 角标跟着按钮或进度环，不参与表面裁剪，也不跟着展开中的编辑器拉到屏幕边缘。
            val count = composer?.noticeCount ?: 0
            val badgeProgress by animateFloatAsState(
                if (count > 0) 1f else 0f, rememberFixedSpec(170), label = "fabBadge",
            )
            var lastCount by remember(claim?.owner) { mutableStateOf(count) }
            if (count > 0 && count != lastCount) SideEffect { lastCount = count }
            val shownCount = if (count > 0) count else lastCount
            if (shownCount > 0 && badgeProgress > 0f && faceAlpha > 0f) {
                Box(Modifier.size(outerSide)) {
                    Badge(
                        Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-6).dp)
                            .graphicsLayer { alpha = faceAlpha * badgeProgress },
                    ) { Text(if (shownCount > 99) "99+" else shownCount.toString()) }
                }
            }
        }
        // 轮盘画在宿主这一层，和 FAB、侧键同一套坐标；侧键自己占的格子留空给侧键。
        if (wheelProgress > 0f && wheelItems.isNotEmpty()) {
            FabWheelTargets(
                items = wheelItems,
                centers = wheelTargets,
                fabCenter = compactCenter ?: restCenter.copy(y = stripCenter - (anchor?.fabLiftPx ?: 0)),
                diameter = wheelDiameter,
                selected = selected,
                progress = wheelProgress,
                skip = carriedBySides,
                backdrop = wheelBackdrop,
                showVoiceHint = holding && composer?.startVoice != null,
            )
        }
        // 和编辑器同一窗口，放在裁剪、点击区和进度环以外的最上层。
        composer?.overlay?.invoke()
    }
}

private data class FabFrame(val bottomCenter: Offset, val width: Float, val height: Float)

private class EditorGeometry {
    var mode: kotlin.reflect.KClass<out FloatingBarContent>? = null
    var frame: FabFrame? = null
    var surfaceWidth = 0f
    var surfaceHeight = 0f
    var targetHeight = 0f
    var center: Offset? = null
    var width = 0
    var height = 0
    var radius = DockDimensions.CornerRadius
    var color = Color.Transparent
}

// Measure long drafts at their final width once, not at every intermediate animation width.
private fun Modifier.fabBounds(
    anchor: DockAnchor?, side: Dp, width: Int, t: Float, dockProgress: Float,
    composer: DockComposer?, docked: Boolean, lastEditor: EditorGeometry,
    source: FabFrame?, fraction: Float,
) = layout { measurable, limits ->
    val hasComposer = composer != null || docked
    val height = anchor?.heightLimit?.takeIf { it > 0 }?.coerceAtMost(limits.maxHeight) ?: limits.maxHeight
    val child = measurable.measure(Constraints(maxWidth = width, maxHeight = height))
    val start = side.toPx()
    // 录音开始时按钮会重新排布；松手前保持原占位和轮盘中心。
    val dockHeight = if (composer?.compact == true && anchor?.wheelActive == true && anchor.editorHeight > 0) {
        anchor.editorHeight.coerceAtMost(height)
    } else child.height
    if (anchor != null) {
        if (hasComposer) anchor.editorHeight = dockHeight
        anchor.expansion = if (hasComposer) dockProgress else 0f
    }
    if (hasComposer && dockProgress > 0f) {
        lastEditor.width = child.width
        lastEditor.height = dockHeight
    }
    // t == 0 时编辑器可能已挂载并量到整行宽度，但聊天按钮的起点始终是正方形。
    // 其他页面仍按文字量宽，支持 Extended FAB。
    val faceWidth = if (hasComposer) start else child.width.toFloat().coerceAtLeast(start)
    val editorWidth = if (hasComposer) child.width else lastEditor.width
    val editorHeight = if (hasComposer) child.height else lastEditor.height
    val targetWidth = faceWidth + (editorWidth - faceWidth) * t
    val targetHeight = start + (editorHeight - start) * t
    val w = androidx.compose.ui.util.lerp(source?.width ?: targetWidth, targetWidth, fraction)
        .roundToInt().coerceIn(0, limits.maxWidth)
    val h = androidx.compose.ui.util.lerp(source?.height ?: targetHeight, targetHeight, fraction)
        .roundToInt().coerceIn(0, limits.maxHeight)
    lastEditor.surfaceWidth = w.toFloat()
    lastEditor.surfaceHeight = h.toFloat()
    lastEditor.targetHeight = targetHeight
    layout(w, h) {
        // 读数条和底部遮罩仍跟随输入栏的实际外框。
        if (composer != null) coordinates?.let {
            val pos = it.positionInWindow()
            anchor?.surfaceBounds = Rect(pos.x, pos.y, pos.x + w, pos.y + h)
        }
        child.place((w - child.width) / 2, (h - child.height) / 2)
    }
}

@Composable
private fun EditorSlot(composer: DockComposer, t: Float, compactHit: Modifier) {
    // 只防进入页面时的连点。聚焦、收回单行不重新禁用中止键。
    var armed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(250)
        armed = true
    }
    // 输入栏入场/退场只做 Fade；外壳尺寸仍按 dock progress 做连续形变。
    val editorAlpha by animateFloatAsState(
        if (t >= 0.5f) 1f else 0f,
        rememberEffectsSpec(),
        label = "composerFade",
    )
    Box(Modifier.fillMaxWidth().graphicsLayer { alpha = editorAlpha }) {
        composer.editor(armed && t == 1f, compactHit)
    }
}

@Composable
private fun FabFace(
    spec: DockActionSpec, size: Dp, composer: DockComposer?, t: Float,
    extension: Float, label: String, hit: @Composable () -> Modifier,
) {
    Box(Modifier.graphicsLayer { alpha = (1f - t * 3f).coerceIn(0f, 1f) }
        .then(if (composer != null) Modifier.testTag("chat_input_fab") else Modifier)
        .semantics { contentDescription = spec.label }.then(hit()), contentAlignment = Alignment.Center) {
        val inset = androidx.compose.ui.unit.lerp((size - 24.dp) / 2f, 20.dp, extension)
        Row(
            modifier = Modifier.height(size).padding(horizontal = inset),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
        ) {
            FabIcon(spec, 24.dp)
            if (extension > 0f) {
                // 先按目标宽度排版，再揭开文字；反向收起时保留原标签，图标自然回到中心。
                Text(
                    text = label,
                    modifier = Modifier.clearAndSetSemantics {}.clipToBounds()
                        .layout { measurable, constraints ->
                            val child = measurable.measure(constraints)
                            layout((child.width * extension).roundToInt(), child.height) {
                                child.placeRelative(0, 0)
                            }
                        }
                        .graphicsLayer { alpha = extension }
                        .animateContentSize(rememberFixedSpec(180))
                        .padding(start = 12.dp),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun fabHit(
    owner: Any?, spec: DockActionSpec, composer: DockComposer?, radius: Dp,
    wheel: FabWheelState,
): Modifier = if (spec.wheel.isNotEmpty() || composer?.startVoice != null) {
    fabWheelGesture(
        owner, spec.wheel, radius, composer?.voiceLabel.orEmpty(), spec.onClick,
        composer?.startVoice, wheel, recording = composer?.microphone == true,
    )
} else {
    Modifier.combinedClickable(role = Role.Button, onClick = spec.onClick)
}
