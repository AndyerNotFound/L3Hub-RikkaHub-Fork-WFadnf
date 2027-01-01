package me.rerere.rikkahub.ui.components.ai

import me.rerere.rikkahub.ui.pages.chat.ChatStatus

// Reading is an explicit override, not a change to the draft or its editing target.
internal enum class InputIntent { Automatic, Reading, Dictating }

// 普通输入栏的尺寸只跟键盘、草稿走。语音听写时仍保留录音入口。
internal fun showEditor(
    intent: InputIntent,
    keyboardVisible: Boolean,
    draft: Boolean,
    recording: Boolean,
): Boolean = if (recording) intent == InputIntent.Automatic else keyboardVisible || draft

internal data class FabAppearance(val status: ChatStatus, val ring: Boolean, val microphone: Boolean)

internal fun fabAppearance(status: ChatStatus, draft: Boolean, microphone: Boolean): FabAppearance {
    val tint = when (status) {
        ChatStatus.Done, ChatStatus.Running -> if (draft) ChatStatus.Editing else status
        else -> status
    }
    return FabAppearance(tint, status == ChatStatus.Running && !microphone, microphone)
}
