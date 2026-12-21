package me.rerere.rikkahub.ui.components.fab

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.animateContentSize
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
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.derivedStateOf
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
import me.rerere.rikkahub.ui.theme.rememberEffectsSpec
import me.rerere.rikkahub.ui.theme.rememberFixedSpec
import me.rerere.rikkahub.ui.components.ai.LocalNewChatReveal

internal val NoFabAction: () -> Unit = {}

/** One permanent body outside NavDisplay. Only the page slots and gesture session change owners. */
@Composable
fun AppFabHost(state: AppFabState, modifier: Modifier = Modifier, hidden: Boolean = false) {
    val reveal = LocalNewChatReveal.current
    val request = reveal.current
    val departure by remember(request) { derivedStateOf { request?.departingWheel } }
    val claim = if (departure == null) state.active else null
    val density = departure?.density ?: claim?.anchor?.density ?: LocalDensity.current
    val semantics = if (request != null) Modifier.clearAndSetSemantics {} else Modifier
    CompositionLocalProvider(LocalDensity provides density) {
        FabOverlay(state, claim, departure, modifier.then(semantics).graphicsLayer {
            compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
            alpha = reveal.fabAlpha
        }, hidden)
    }
}

@Composable
private fun FabOverlay(
    state: AppFabState, claim: FabClaim?, departure: FabWheelExit?, modifier: Modifier, hidden: Boolean,
) {
    // Bridge the short gap between a stack update and the incoming page's first layout.
    // Retain only presentation data: never a stale page callback, editor or gesture.
    var lastFace by remember { mutableStateOf<AppFabSpec?>(null) }
    val ready = departure != null || (claim != null && (claim.anchor == null || claim.anchor.dock != null))
    if (ready && claim != null) {
        SideEffect {
            lastFace = claim.spec.copy(onClick = NoFabAction, wheel = emptyList(), sides = emptyList())
        }
    }
    val spec = departure?.face ?: if (ready) claim?.spec else lastFace
    val anchor = claim?.anchor
    val composer = claim?.composer?.takeIf { ready }
    val slot = anchor?.dock
    val visible = departure != null || (ready && claim?.spec?.visible != false && (anchor != null || !hidden))
    var retiring by remember { mutableStateOf(false) }
    LaunchedEffect(ready) {
        if (!ready) delay(80)
        retiring = !ready
    }
    val hideTarget = if (ready) !visible else retiring || lastFace?.visible == false
    val hide by animateFloatAsState(if (hideTarget) 1f else 0f, rememberFixedSpec(240), label = "fabHide")
    val expanded = composer?.expanded == true
    val progress by animateFloatAsState(if (expanded) 1f else 0f,
        rememberFixedSpec(if (expanded) 280 else 200), label = "composerBounds")
    val t = progress.coerceIn(0f, 1f)
    // 离开聊天页时只保留最后一次测量的几何数据，不持有旧编辑器或手势。
    val lastEditor = remember { EditorGeometry() }
    val wheelState = remember(claim?.owner) { FabWheelState() }
    val holding = wheelState.open

    val round = holding || wheelState.voiceHeld || composer?.microphone == true
    // 让轮盘、录音、生成环接力使用同一块表面。手势中途反向时从当前帧继续。
    val roundProgress by animateFloatAsState(
        if (round) 1f else 0f, rememberFixedSpec(170), label = "fabRound",
    )
    val ringProgress by animateFloatAsState(
        if (!round && composer?.ring == true) 1f else 0f, rememberFixedSpec(170), label = "fabRing",
    )
    val baseSide = androidx.compose.ui.unit.lerp(APP_FAB_DP.dp, 48.dp, ringProgress)
    val side = androidx.compose.ui.unit.lerp(baseSide, 72.dp, roundProgress)
    val baseRadius = androidx.compose.ui.unit.lerp(16.dp, 24.dp, ringProgress)
    val radius = androidx.compose.ui.unit.lerp(baseRadius, 36.dp, roundProgress)
    val target = spec?.containerColor?.takeUnless { it == Color.Unspecified }
        ?: FloatingActionButtonDefaults.containerColor
    val tint by animateColorAsState(target, rememberEffectsSpec(), label = "fabTint")
    val editorRadius = if (composer != null) 32.dp * (1f - composer.fullscreen) else lastEditor.radius
    val shape = RoundedCornerShape(androidx.compose.ui.unit.lerp(radius, editorRadius, t))
    val background = if (composer == null) lerp(tint, lastEditor.color, t) else lerp(
        lerp(tint, composer.editorColor, t), composer.opaqueColor.copy(alpha = 1f), composer.fullscreen,
    )
    val density = LocalDensity.current
    val navBottom = WindowInsets.navigationBars.getBottom(density)
    var origin by remember { mutableStateOf(Offset.Zero) }
    BoxWithConstraints(modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }) {
        val bottom = constraints.maxHeight - navBottom
        val centerX = constraints.maxWidth / 2f
        val stripCenter = with(density) { bottom - FabDockOffset.toPx() }
        val request = LocalNewChatReveal.current.current
        val incoming = request != null && departure == null
        val interactive = visible && !expanded && hide < 1f && t == 0f && request == null
        val width = (departure?.width ?: slot?.width ?: constraints.maxWidth)
            .coerceIn(1, constraints.maxWidth.coerceAtLeast(1))
        // 首页和聊天页同一个 FAB 尺寸/阴影/图标；聊天页只是点开时变成输入栏
        val fabSize = APP_FAB_DP.dp
        val wheelRadius = minOf(132.dp, (with(density) { width.toDp() } - fabSize) / 2).coerceAtLeast(1.dp)
        val wheelPx = with(density) { wheelRadius.toPx() }
        val wheelItems = spec?.wheel.orEmpty()
        val wheelTargets = remember(wheelItems.size, wheelPx) { wheelCenters(wheelItems.size, wheelPx) }
        // 手势随 owner 注销，画面只跟菜单和转场走。回到首页时同一组图标也要滑完。
        val travel by key(request, wheelItems.map { it.icon }) { fabSidesToWheel(holding) }
        val wheelProgress = if (departure != null && request != null) {
            departure.fraction * request.remainingTravel
        } else travel
        val selected = departure?.picked ?: wheelState.selected
        val wheelDiameter = minOf(48.dp, wheelRadius * 0.39f)
        // 轮盘上跟侧键重合的格子，交给侧键自己滑过去画。
        val sideSlots = spec?.sides?.map { side ->
            wheelItems.indexOfFirst { it.icon == side.icon && it.label == side.label }
        }.orEmpty()
        val carriedBySides = sideSlots.filter { it >= 0 }.toSet()
        val currentSides = spec?.takeIf { it.sides.size == 2 || it.sides.size == 4 }
        // 轮盘已经淡完的旧侧键不能在新页淡入时再闪一次。普通导航仍原位滚动交接。
        key(incoming) {
            // 保留离场的侧键画到淡出结束，但不再响应点击。
            AnimatedVisibility(
                visible = visible && currentSides != null,
                enter = fadeIn(rememberFixedSpec(180)) + scaleIn(rememberFixedSpec(180), initialScale = 0.86f),
                exit = fadeOut(rememberFixedSpec(160)) + scaleOut(rememberFixedSpec(160), targetScale = 0.86f),
                modifier = Modifier.align(Alignment.BottomCenter)
                    .padding(bottom = with(density) { navBottom.toDp() } + FabStripPadding)
                    .graphicsLayer { translationY = hide * size.height },
            ) {
                // 只在整组退出时需要旧画面；随 AnimatedVisibility 销毁，不带走旧页的操作。
                var previous by remember { mutableStateOf<AppFabSpec?>(null) }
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
                    )
                }
            }
        }
        val elevation = 6.dp * (1f - t)
        val decoration = if (composer != null && (expanded || t > 0f)) composer.decoration(shape) else Modifier
        val extended = spec?.expanded == true && !round && composer == null
        val extension by animateFloatAsState(
            if (extended) 1f else 0f, rememberFixedSpec(220), label = "fabExtension",
        )
        var lastLabel by remember { mutableStateOf("") }
        if (extended && spec != null && lastLabel != spec.label) SideEffect { lastLabel = spec.label }
        val label = if (extended) spec?.label.orEmpty() else lastLabel
        val restCenter = Offset(centerX, stripCenter)
        val editorDock = if (composer != null && slot != null) {
            Offset(slot.left + slot.width / 2f, slot.bottom) - origin
        } else null
        if (composer != null && editorDock != null && t > 0f) {
            SideEffect {
                lastEditor.radius = editorRadius
                lastEditor.color = lerp(composer.editorColor, composer.opaqueColor.copy(alpha = 1f), composer.fullscreen)
            }
        }
        val placement = Modifier.layout { measurable, limits ->
            val child = measurable.measure(limits)
            layout(limits.maxWidth, limits.maxHeight) {
                // fabBounds 刚量完这一帧。换行或发送时不能拿上次重组的高度算中心，
                // 也不能用外层 Box 的高度代替表面高度（生成环和角标可能更高）。
                val lift = if (editorDock != null && anchor != null) {
                    anchor.updateFabLift(editing = expanded || t > 0f)
                } else 0
                val target = if (editorDock != null && t > 0f) {
                    val point = editorDock.copy(y = editorDock.y - lastEditor.height / 2f)
                    lastEditor.center = point.copy(y = point.y - lift)
                    point
                } else lastEditor.center
                // 只插值形变。键盘移动多少就平移多少，即使收起动画比键盘先结束。
                val center = if (target == null || t == 0f) restCenter
                    else androidx.compose.ui.geometry.lerp(restCenter, target, t)
                child.place(
                    (center.x - child.width / 2f).roundToInt(),
                    (center.y - child.height / 2f).roundToInt() - lift,
                )
            }
        }
        val body = Modifier.graphicsLayer {
            alpha = if (spec == null) 0f else 1f - hide
            translationY = hide * size.height
        }.testTag(APP_FAB_TAG)
            .then(if (visible) Modifier else Modifier.clearAndSetSemantics {})
            .shadow(elevation.coerceAtLeast(0.dp), shape, clip = false)
            .clip(shape)
            .then(decoration)
            .background(background)
            .border(1.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = t), shape)
            .onGloballyPositioned { coordinates ->
                val pos = coordinates.positionInWindow()
                val box = Rect(pos.x, pos.y, pos.x + coordinates.size.width, pos.y + coordinates.size.height)
                state.mainSource = if (interactive) FabSource(box, with(density) { radius.toPx() }, tint) else null
            }
            .then(if (composer == null) Modifier else composer.water(t))
        // Keep placement on a separate parent: onGloballyPositioned must see the actual body,
        // not a full-screen layout (menu bounds and new-chat transform use these coordinates).
        Box(placement, contentAlignment = Alignment.Center) {
            Box(body.fabBounds(anchor, side, width, t, composer, lastEditor), contentAlignment = Alignment.Center) {
                if (ready && composer != null && (expanded || t > 0f)) {
                    key(claim?.owner) { EditorSlot(composer, t) }
                }
                if (spec != null && t < 1f) {
                    val foreground = if (composer == null) contentColorFor(target)
                        else if (tint.luminance() > 0.18f) Color.Black else Color.White
                    key(incoming) {
                        CompositionLocalProvider(LocalContentColor provides foreground) {
                            FabFace(spec, side, composer, t, extension, label) {
                                key(claim?.owner) {
                                    if (!interactive) Modifier else fabHit(
                                        claim?.owner, spec, composer, wheelRadius, wheelState,
                                        onPick = { index ->
                                            val source = wheelItems.getOrNull(index)?.let { wheelState.source(index, it) }
                                            state.wheelPick = source?.copy(wheel = FabWheelExit(
                                                spec, index, wheelProgress, density, width, composer?.noticeCount ?: 0,
                                            ))
                                        },
                                        onPickEnd = { state.wheelPick = null },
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
            val count = departure?.noticeCount ?: composer?.noticeCount ?: 0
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
                fabCenter = restCenter.copy(y = stripCenter - (anchor?.fabLiftPx ?: 0)),
                diameter = wheelDiameter,
                selected = selected,
                progress = wheelProgress,
                departure = departure,
                skip = carriedBySides,
                showVoiceHint = holding && composer?.startVoice != null,
                wheel = wheelState,
            )
        }
        // 和编辑器同一窗口，放在裁剪、点击区和进度环以外的最上层。
        composer?.overlay?.invoke()
    }
}

private class EditorGeometry {
    var center: Offset? = null
    var width = 0
    var height = 0
    var radius = 32.dp
    var color = Color.Transparent
}

// Measure long drafts at their final width once, not at every intermediate animation width.
private fun Modifier.fabBounds(
    anchor: FabAnchor?, side: Dp, width: Int, t: Float,
    composer: FabComposer?, lastEditor: EditorGeometry,
) = layout { measurable, limits ->
    val hasComposer = composer != null
    val height = anchor?.heightLimit?.takeIf { it > 0 }?.coerceAtMost(limits.maxHeight) ?: limits.maxHeight
    val child = measurable.measure(Constraints(maxWidth = width, maxHeight = height))
    val start = side.toPx()
    if (anchor != null) {
        if (hasComposer) anchor.editorHeight = child.height
        anchor.expansion = if (hasComposer) t else 0f
    }
    if (hasComposer && t > 0f) {
        lastEditor.width = child.width
        lastEditor.height = child.height
    }
    // t == 0 时编辑器可能已挂载并量到整行宽度，但聊天按钮的起点始终是正方形。
    // 其他页面仍按文字量宽，支持 Extended FAB。
    val faceWidth = if (hasComposer) start else child.width.toFloat().coerceAtLeast(start)
    val editorWidth = if (hasComposer) child.width else lastEditor.width
    val editorHeight = if (hasComposer) child.height else lastEditor.height
    val w = (faceWidth + (editorWidth - faceWidth) * t).roundToInt()
    val h = (start + (editorHeight - start) * t).roundToInt()
    layout(w.coerceIn(0, limits.maxWidth), h.coerceIn(0, limits.maxHeight)) {
        // 菜单在同一宿主中稍后放置，不能等全局布局结束才回传键盘抬升后的顶边。
        if (composer != null) coordinates?.let {
            val pos = it.positionInWindow()
            composer.onBounds(Rect(pos.x, pos.y, pos.x + it.size.width, pos.y + it.size.height))
        }
        child.place((w - child.width) / 2, (h - child.height) / 2)
    }
}

@Composable
private fun EditorSlot(composer: FabComposer, t: Float) {
    var armed by remember(composer.expanded) { mutableStateOf(false) }
    LaunchedEffect(composer.expanded) {
        if (composer.expanded) {
            delay(250)
            armed = true
        }
    }
    // 图标到 1/3 才完全淡出，编辑器提前接入，避免一帧空壳。
    Box(Modifier.fillMaxWidth().graphicsLayer { alpha = ((t - 0.2f) / 0.8f).coerceIn(0f, 1f) }) {
        composer.editor(armed && t == 1f)
    }
}

@Composable
private fun FabFace(
    spec: AppFabSpec, size: Dp, composer: FabComposer?, t: Float,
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
    owner: Any?, spec: AppFabSpec, composer: FabComposer?, radius: Dp,
    wheel: FabWheelState, onPick: (Int) -> Unit, onPickEnd: () -> Unit = {},
): Modifier = if (spec.wheel.isNotEmpty() || composer?.startVoice != null) {
    fabWheelGesture(
        owner, spec.wheel, radius, composer?.voiceLabel.orEmpty(), spec.onClick,
        composer?.startVoice, wheel, onPick, onPickEnd, recording = composer?.microphone == true,
    )
} else {
    Modifier.combinedClickable(role = Role.Button, onClick = spec.onClick)
}
