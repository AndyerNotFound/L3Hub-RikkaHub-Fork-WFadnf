package me.rerere.rikkahub.ui.pages.chat

import kotlin.uuid.Uuid

/** Only the selected branch actually being written may enter the streaming window. */
internal fun isGeneratingReply(
    loading: Boolean,
    compressing: Boolean,
    replyMessageId: Uuid?,
    shownMessageId: Uuid,
    selectedMessageId: Uuid,
): Boolean = loading && !compressing && replyMessageId != null &&
    shownMessageId == replyMessageId && shownMessageId == selectedMessageId
