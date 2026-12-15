package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.platform.LocalDensity
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.ui.components.message.ChatMessageNerdLine
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import me.rerere.rikkahub.data.datastore.UsagePlacement

internal val MeterHeight = 56.dp

// Both hosts keep their footprint during handoff. Only the active host draws the meter.
internal class UsageAnchors(
    val placement: UsagePlacement,
    private val meter: androidx.compose.runtime.State<@Composable (Float, UIMessage?) -> Unit>,
) {
    private data class Slot(val owner: Any, val y: Int)
    private var message by mutableStateOf<Slot?>(null)
    private var dock by mutableStateOf<Slot?>(null)
    private val pinned by derivedStateOf { docked(placement, message?.y, dock?.y) }
    val followsMessage get() = placement != UsagePlacement.FIXED

    @Composable
    fun MessageSlot(latest: UIMessage, onShowUsage: (() -> Unit)?) {
        if (!followsMessage) return
        // Measure the start of the tracks, excluding the token header even when pinned.
        val owner = remember(this) { Any() }
        DisposableEffect(owner) {
            onDispose { if (message?.owner === owner) message = null }
        }
        val trackHeight = with(LocalDensity.current) { MeterHeight.roundToPx() }
        Column(Modifier.fillMaxWidth().onGloballyPositioned {
            if (placement == UsagePlacement.AUTO) {
                val bottom = it.positionInRoot().y + it.size.height
                message = Slot(owner, (bottom - trackHeight).roundToInt())
            }
        }) {
            if (pinned) {
                ChatMessageNerdLine(message = latest, onShowConversationUsage = onShowUsage)
                Spacer(Modifier.height(MeterHeight))
            } else {
                meter.value(0f, latest)
            }
        }
    }

    @Composable
    fun DockSlot(progress: Float) {
        if (placement == UsagePlacement.FOLLOW) return
        val owner = remember(this) { Any() }
        DisposableEffect(owner) {
            onDispose { if (dock?.owner === owner) dock = null }
        }
        Box(Modifier.fillMaxWidth().height(MeterHeight).onGloballyPositioned {
            if (placement == UsagePlacement.AUTO) dock = Slot(owner, it.positionInRoot().y.roundToInt())
        }) {
            if (pinned) meter.value(1f - progress, null)
        }
    }
}

internal fun docked(mode: UsagePlacement, messageY: Int?, dockY: Int?): Boolean = when (mode) {
    UsagePlacement.FOLLOW -> false
    UsagePlacement.FIXED -> true
    UsagePlacement.AUTO -> messageY == null || (dockY != null && messageY >= dockY)
}
