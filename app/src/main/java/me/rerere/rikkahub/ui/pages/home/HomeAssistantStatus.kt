package me.rerere.rikkahub.ui.pages.home

import kotlin.uuid.Uuid
import me.rerere.rikkahub.service.ChatError
import me.rerere.rikkahub.ui.pages.chat.ChatStatus

// An assistant can have several active conversations. Attention states outrank
// ambient activity: Awaiting > Failed > Editing > Running. A retry supersedes its own error.
internal data class HomeAssistantStatus(
    val awaiting: Set<Uuid>,
    val failed: Set<Uuid>,
    val running: Set<Uuid>,
    val editing: Set<Uuid>,
) {
    val ids: Set<Uuid> get() = awaiting + failed + running + editing

    fun byAssistant(owners: Map<Uuid, Uuid>): Map<Uuid, ChatStatus> = buildMap {
        fun applyStatus(ids: Set<Uuid>, status: ChatStatus) {
            for (id in ids) owners[id]?.let { put(it, status) }
        }

        applyStatus(running, ChatStatus.Running)
        applyStatus(editing, ChatStatus.Editing)
        applyStatus(failed - running, ChatStatus.Failed)
        applyStatus(awaiting, ChatStatus.Awaiting)
    }
}

internal fun currentHomeFailures(
    errors: List<ChatError>,
    generationStart: (Uuid) -> Long?,
): Set<Uuid> = buildSet {
    for (error in errors) {
        val id = error.conversationId ?: continue
        val started = generationStart(id)
        if (started == null || error.timestamp >= started) add(id)
    }
}
