package me.rerere.rikkahub.data.files

/**
 * Startup-only GC. Resolve every reference before removing anything; unreadable DB/drafts retain all.
 * Conversation ownership is not a liveness test: branches and copied conversations can share archives.
 */
internal suspend fun collectToolOutputGarbage(
    store: ToolOutputStore,
    olderThan: Long,
    draftReferences: suspend () -> Set<String>,
    hasPersistedReference: suspend (String) -> Boolean,
): Int {
    val drafts = draftReferences()
    // Newly created files are protected by the store; referenced candidates must not starve later orphans.
    val candidates = store.candidates(olderThan)
    val unused = candidates.filter { candidate ->
        candidate.id !in drafts && !hasPersistedReference(candidate.id)
    }
    return unused.take(128).count { store.removeUnreferenced(it) }
}
