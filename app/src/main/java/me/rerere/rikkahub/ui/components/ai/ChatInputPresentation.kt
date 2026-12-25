package me.rerere.rikkahub.ui.components.ai

import me.rerere.rikkahub.ui.pages.chat.ChatStatus

// Reading is an explicit override, not a change to the draft or its editing target.
internal enum class InputIntent { Automatic, Reading, Dictating }

internal fun showEditor(
    intent: InputIntent,
    focused: Boolean,
    requested: Boolean,
    draft: Boolean,
    recording: Boolean,
    menuOpen: Boolean = false,
): Boolean = when {
    menuOpen -> true
    requested -> true
    recording -> intent == InputIntent.Automatic
    focused -> true
    draft -> true
    intent == InputIntent.Reading -> false
    else -> draft
}

internal data class FabAppearance(val status: ChatStatus, val ring: Boolean, val microphone: Boolean)

internal fun fabAppearance(status: ChatStatus, draft: Boolean, microphone: Boolean): FabAppearance {
    val tint = when (status) {
        ChatStatus.Done, ChatStatus.Running -> if (draft) ChatStatus.Editing else status
        else -> status
    }
    return FabAppearance(tint, status == ChatStatus.Running && !microphone, microphone)
}
