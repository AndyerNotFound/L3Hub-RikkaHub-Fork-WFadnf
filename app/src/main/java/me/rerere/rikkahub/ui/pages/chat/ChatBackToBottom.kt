package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** 列表层提供是否离开底部和跳转动作，输入栏层只负责摆放按钮。 */
@Stable
internal class ChatBackToBottomState {
    private var visibility by mutableStateOf<(() -> Boolean)?>(null)
    private var jumpHandler by mutableStateOf<(() -> Unit)?>(null)

    val visible: Boolean get() = visibility?.invoke() ?: false
    internal val jump: (() -> Unit)? get() = jumpHandler

    internal fun bind(visibility: () -> Boolean, jump: () -> Unit) {
        if (this.visibility !== visibility) this.visibility = visibility
        if (jumpHandler !== jump) jumpHandler = jump
    }

    internal fun clear() {
        visibility = null
        jumpHandler = null
    }
}

internal fun shouldShowBackToBottom(
    canScrollForward: Boolean,
    followLocked: Boolean,
    followPending: Boolean,
    selecting: Boolean,
): Boolean = canScrollForward && !followLocked && !followPending && !selecting
