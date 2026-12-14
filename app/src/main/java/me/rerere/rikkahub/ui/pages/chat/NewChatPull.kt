package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Only nested scroll deltas inside a single touch count towards a new chat. */
internal class NewChatPull(private val threshold: Float, private val tolerance: Float) {
    private var tracking = false
    var distance by mutableFloatStateOf(0f)
        private set
    var armed by mutableStateOf(false)
        private set

    fun begin() {
        tracking = true
        distance = 0f
        armed = false
    }

    fun drag(y: Float): Float {
        if (!tracking) return 0f
        val consumed = minOf(y, distance)
        distance = (distance - consumed).coerceAtMost(threshold)
        // Allow a small finger wobble only after the full threshold was reached.
        armed = distance >= threshold || (armed && distance >= threshold - tolerance)
        return consumed
    }

    fun finish(releasedAtBottom: Boolean): Boolean {
        val create = tracking && armed && releasedAtBottom
        tracking = false
        armed = false
        distance = 0f
        return create
    }
}
