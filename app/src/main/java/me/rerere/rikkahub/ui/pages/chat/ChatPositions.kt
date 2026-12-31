package me.rerere.rikkahub.ui.pages.chat

/** ChatListNormal 在消息前只有一个固定的配置首项，不能把它当作一条消息。 */
internal const val ChatHeaderItemCount = 1

internal fun chatListIndex(messageIndex: Int): Int =
    if (messageIndex < 0) -1 else messageIndex + ChatHeaderItemCount

internal fun messageIndexFromChatList(itemIndex: Int): Int? =
    (itemIndex - ChatHeaderItemCount).takeIf { it >= 0 }
