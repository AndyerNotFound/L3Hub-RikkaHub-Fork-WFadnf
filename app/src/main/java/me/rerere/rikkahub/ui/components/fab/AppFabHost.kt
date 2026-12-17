package me.rerere.rikkahub.ui.components.fab

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import me.rerere.rikkahub.ui.theme.rememberSpatialSpec

private val NoFabAction: () -> Unit = {}

/** One permanent body outside NavDisplay. Only the page slots and gesture session change owners. */
@Composable
fun AppFabHost(state: AppFabState, modifier: Modifier = Modifier, hidden: Boolean = false) {
    val claim = state.active
    CompositionLocalProvider(LocalDensity provides (claim?.anchor?.density ?: LocalDensity.current)) {
        FabOverlay(state, claim, modifier, hidden)
    }
}

@Composable
private fun FabOverlay(state: AppFabState, claim: FabClaim?, modifier: Modifier, hidden: Boolean) {
    // Bridge the short gap between a stack update and the incoming page's first layout.
    // Retain only presentation data: never a stale page callback, editor or gesture.
    var lastFace by remember { mutableStateOf<AppFabSpec?>(null) }
    val ready = claim != null && (claim.anchor == null || claim.anchor.bounds != null)
    if (ready && claim != null) {
        SideEffect {
            lastFace = claim.spec.copy(onClick = NoFabAction, wheel = emptyList(), sides = emptyList())
        }
    }
    val spec = if (ready) claim?.spec else lastFace
    val anchor = claim?.anchor
    val composer = claim?.composer?.takeIf { ready }
    val slot = anchor?.bounds
    val visible = ready && (anchor != null || !hidden)
    var retiring by remember { mutableStateOf(false) }
    LaunchedEffect(ready) {
        if (!ready) delay(80)
        retiring = !ready
    }
    val hideTarget = if (ready) !visible else retiring
    val hide by animateFloatAsState(if (hideTarget) 1f else 0f, rememberFixedSpec(240), label = "fabHide")
    val expanded = composer?.expanded == true
    val progress by animateFloatAsState(if (expanded) 1f else 0f,
        rememberFixedSpec(if (expanded) 280 else 200), label = "composerBounds")
    val t = if (composer == null) 0f else progress.coerceIn(0f, 1f)
    val wheelState = remember(claim?.owner) { FabWheelState() }
    val holding = wheelState.open
    val lastSides = remember { arrayOfNulls<AppFabSpec>(1) }
    val round = composer?.microphone == true
    val side by animateDpAsState(when {
        round -> 72.dp
        composer?.ring == true -> 48.dp
        else -> APP_FAB_DP.dp
    }, rememberSpatialSpec(), label = "fabSide")
    val radius by animateDpAsState(when {
        round -> 36.dp
        composer?.ring == true -> 24.dp
        else -> 16.dp
    }, rememberSpatialSpec(), label = "fabRadius")
    val target = spec?.containerColor?.takeUnless { it == Color.Unspecified }
        ?: FloatingActionButtonDefaults.containerColor
    val tint by animateColorAsState(target, rememberEffectsSpec(), label = "fabTint")
    val shape = RoundedCornerShape(androidx.compose.ui.unit.lerp(radius, 32.dp * (1f - (composer?.fullscreen ?: 0f)), t))
    val background = if (composer == null) tint else lerp(
        lerp(tint, composer.editorColor, t), composer.opaqueColor.copy(alpha = 1f), composer.fullscreen,
    )
    val density = LocalDensity.current
    val navBottom = WindowInsets.navigationBars.getBottom(density)
    var origin by remember { mutableStateOf(Offset.Zero) }
    BoxWithConstraints(modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }) {
        val bottom = constraints.maxHeight - navBottom
        val centerX = constraints.maxWidth / 2f
        val stripCenter = with(density) { bottom - FabDockOffset.toPx() }
        val interactive = visible && !expanded && hide < 1f && t == 0f
        val width = slot?.width?.roundToInt()?.coerceIn(1, constraints.maxWidth.coerceAtLeast(1)) ?: constraints.maxWidth
        val height = anchor?.heightLimit?.takeIf { it > 0 }?.coerceAtMost(constraints.maxHeight) ?: constraints.maxHeight
        // 首页和聊天页同一个 FAB 尺寸/阴影/图标；聊天页只是点开时变成输入栏
        val fabSize = APP_FAB_DP.dp
        val wheelRadius = minOf(132.dp, (with(density) { width.toDp() } - fabSize) / 2).coerceAtLeast(1.dp)
        val wheelPx = with(density) { wheelRadius.toPx() }
        val wheelItems = spec?.wheel.orEmpty()
        val wheelTargets = remember(wheelItems.size, wheelPx) { wheelCenters(wheelItems.size, wheelPx) }
        val wheelProgress by key(wheelState) {
            animateFloatAsState(if (holding) 1f else 0f, rememberFixedSpec(170), label = "fabWheel")
        }
        val wheelDiameter = minOf(48.dp, wheelRadius * 0.39f)
        // 轮盘上跟四个侧键是同一个格子的那几格，交给侧键自己滑过去画。
        val sideSlots = spec?.sides?.map { side ->
            wheelItems.indexOfFirst { it.icon == side.icon && it.label == side.label }
        }.orEmpty()
        val carriedBySides = sideSlots.filter { it >= 0 }.toSet()
        val hasSides = spec != null && spec.sides.size == 4
        if (hasSides) lastSides[0] = spec
        val sideSpec = if (hasSides) spec else lastSides[0]
        // 四个侧键随页面淡入淡出 / 收放，不硬切消失
        AnimatedVisibility(
            visible = visible && hasSides,
            enter = fadeIn(rememberFixedSpec(180)) + scaleIn(rememberFixedSpec(180), initialScale = 0.86f),
            exit = fadeOut(rememberFixedSpec(160)) + scaleOut(rememberFixedSpec(160), targetScale = 0.86f),
            modifier = Modifier.align(Alignment.BottomCenter)
                .padding(bottom = with(density) { navBottom.toDp() } + FabStripPadding)
                .graphicsLayer { translationY = hide * size.height },
        ) {
            if (sideSpec != null && sideSpec.sides.size == 4) {
                StripWithSides(
                    sideSpec,
                    enabled = interactive && hasSides,
                    holding = holding,
                    wheelCenters = wheelTargets,
                    wheelDiameterPx = with(density) { wheelDiameter.toPx() },
                    selectedWheel = wheelState.selected,
                )
            }
        }
        val elevation by animateDpAsState(if (composer == null || t == 0f) 6.dp else 0.dp, rememberEffectsSpec(), label = "fabShadow")
        val decoration = if (composer != null && (expanded || t > 0f)) composer.decoration(shape) else Modifier
        val extended = spec?.expanded == true
        // 位置固定：不跟随页面、不插值滑动。锚点只在输入栏展开时把表面从固定位置带过去。
        val restCenter = Offset(centerX, stripCenter)
        val anchorCenter = slot?.let { it.center - origin }
        val center = if (anchorCenter != null && t > 0f) {
            androidx.compose.ui.geometry.lerp(restCenter, anchorCenter, t)
        } else {
            restCenter
        }
        val placement = Modifier.layout { measurable, limits ->
            val child = measurable.measure(limits)
            layout(limits.maxWidth, limits.maxHeight) {
                child.place((center.x - child.width / 2f).roundToInt(), (center.y - child.height / 2f).roundToInt())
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
                state.fabBounds = box
                if (composer != null) {
                    composer.onBounds(box)
                    if (!expanded) composer.onAnchor(coordinates, tint)
                }
            }
            .then(if (composer == null) Modifier else composer.water(t))
        // Keep placement on a separate parent: onGloballyPositioned must see the actual body,
        // not a full-screen layout (menu bounds and new-chat transform use these coordinates).
        Box(placement, contentAlignment = Alignment.Center) {
            Box(body.fabBounds(anchor, side, width, height, t, extended), contentAlignment = Alignment.Center) {
                if (ready && composer != null && (expanded || t > 0f)) {
                    key(claim?.owner) { EditorSlot(composer, t) }
                }
                if (spec != null && t < 1f) {
                    val foreground = if (composer == null) contentColorFor(target)
                        else if (tint.luminance() > 0.18f) Color.Black else Color.White
                    CompositionLocalProvider(LocalContentColor provides foreground) {
                        FabFace(spec, side, composer, t) {
                            key(claim?.owner) {
                                if (!interactive) Modifier else fabHit(
                                    claim?.owner, spec, composer, wheelRadius, wheelState,
                                    onPick = wheelPick@{ offset ->
                                        val bounds = state.fabBounds ?: return@wheelPick
                                        val half = with(density) { wheelDiameter.toPx() } / 2f
                                        val c = bounds.center + offset
                                        state.wheelPick = Rect(c.x - half, c.y - half, c.x + half, c.y + half)
                                    },
                                    onPickEnd = { state.wheelPick = null },
                                )
                            }
                        }
                    }
                }
            }
            // The 64dp progress ring surrounds the 48dp surface; never clip it to that surface.
            if (composer?.ring == true && t < 1f) {
                CircularProgressIndicator(
                    Modifier.size(ChatFabSize).graphicsLayer { alpha = (1f - t * 3f).coerceIn(0f, 1f) },
                    color = tint,
                    strokeWidth = 4.dp,
                )
            }
            // 角标跟着按钮或进度环，不参与表面裁剪，也不跟着展开中的编辑器拉到屏幕边缘。
            val count = composer?.noticeCount ?: 0
            if (count > 0 && t < 1f / 3f) {
                Box(Modifier.size(if (composer?.ring == true) ChatFabSize else side)) {
                    Badge(
                        Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-6).dp)
                            .graphicsLayer { alpha = (1f - t * 3f) * (1f - hide) },
                    ) { Text(if (count > 99) "99+" else count.toString()) }
                }
            }
        }
        // 轮盘画在宿主这一层，和 FAB、侧键同一套坐标；侧键自己占的格子留空给侧键。
        if (wheelProgress > 0f && wheelItems.isNotEmpty()) {
            FabWheelTargets(
                items = wheelItems,
                centers = wheelTargets,
                fabCenter = center,
                diameter = wheelDiameter,
                selected = wheelState.selected,
                progress = wheelProgress,
                skip = carriedBySides,
                showVoiceHint = holding && composer?.startVoice != null,
            )
        }
    }
}

// Measure long drafts at their final width once, not at every intermediate animation width.
private fun Modifier.fabBounds(
    anchor: FabAnchor?, side: Dp, width: Int, height: Int, t: Float, extended: Boolean,
) = layout { measurable, limits ->
    val child = measurable.measure(Constraints(maxWidth = width, maxHeight = height))
    val start = side.toPx()
    if (anchor != null) {
        if (t > 0f) anchor.editorHeight = child.height
        anchor.expansion = t
    }
    val w = if (extended) child.width else (start + (child.width - start) * t).roundToInt()
    val h = (start + (child.height - start) * t).roundToInt()
    layout(w.coerceIn(0, limits.maxWidth), h.coerceIn(0, limits.maxHeight)) {
        child.place((w - child.width) / 2, if (t >= 1f) h - child.height else (h - child.height) / 2)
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
    Box(Modifier.fillMaxWidth().graphicsLayer { alpha = ((t - 0.4f) / 0.6f).coerceIn(0f, 1f) }) {
        composer.editor(armed && t == 1f)
    }
}

@Composable
private fun FabFace(
    spec: AppFabSpec, size: Dp, composer: FabComposer?, t: Float, hit: @Composable () -> Modifier,
) {
    Box(Modifier.graphicsLayer { alpha = (1f - t * 3f).coerceIn(0f, 1f) }
        .then(if (composer != null) Modifier.testTag("chat_input_fab") else Modifier)
        .semantics { contentDescription = spec.label }.then(hit()), contentAlignment = Alignment.Center) {
        Row(if (spec.expanded) Modifier.padding(horizontal = 20.dp, vertical = 16.dp) else Modifier.size(size),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
        ) {
            FabIcon(spec, 24.dp)
            if (spec.expanded) Text(spec.label, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

@Composable
private fun fabHit(
    owner: Any?, spec: AppFabSpec, composer: FabComposer?, radius: Dp,
    wheel: FabWheelState, onPick: (Offset) -> Unit, onPickEnd: () -> Unit = {},
): Modifier = if (spec.wheel.isNotEmpty() || composer?.startVoice != null) {
    fabWheelGesture(
        owner, spec.wheel, radius, composer?.voiceLabel.orEmpty(), spec.onClick,
        composer?.startVoice, wheel, onPick, onPickEnd, recording = composer?.microphone == true,
    )
} else {
    Modifier.combinedClickable(role = Role.Button, onClick = spec.onClick)
}
