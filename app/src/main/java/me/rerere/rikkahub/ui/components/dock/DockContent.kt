package me.rerere.rikkahub.ui.components.dock

/** One app-owned floating surface with content-specific interaction/rendering modes. */
sealed interface FloatingBarContent {
    data class HomeNavigation(val dock: HomeDockSpec) : FloatingBarContent

    /** A page-level action dock: one row of one to three fixed actions, no tabs. */
    data class PageActions(val dock: PageDockSpec) : FloatingBarContent

    /** Page-owned editor state stays with the chat route; the host only renders it. */
    data class ChatEditor internal constructor(
        val anchor: DockAnchor,
        val composer: DockComposer? = null,
    ) : FloatingBarContent
}

/** The action face and its optional persistent bar content are published as one route claim. */
data class FloatingBarSpec(
    val action: DockActionSpec,
    val content: FloatingBarContent? = null,
)

internal fun FloatingBarSpec.presentationOnly(): FloatingBarSpec = copy(
    action = action.copy(
        onClick = NoFabAction,
        wheel = emptyList(),
        sides = emptyList(),
    ),
    content = when (content) {
        is FloatingBarContent.HomeNavigation -> FloatingBarContent.HomeNavigation(
            content.dock.copy(
                topActions = content.dock.topActions.map { it.copy(onClick = NoFabAction) },
                tabs = content.dock.tabs.map { it.copy(onClick = NoFabAction) },
            ),
        )
        is FloatingBarContent.PageActions -> FloatingBarContent.PageActions(
            content.dock.copy(
                actions = content.dock.actions.map { it.copy(onClick = NoFabAction) },
            ),
        )
        else -> null
    }
)
