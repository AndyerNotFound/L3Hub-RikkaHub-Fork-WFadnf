package me.rerere.rikkahub.ui.components.fab

/** One app-owned floating surface with content-specific interaction/rendering modes. */
sealed interface FloatingBarContent {
    data class HomeNavigation(val dock: HomeDockSpec) : FloatingBarContent

    /** Page-owned editor state stays with the chat route; the host only renders it. */
    data class ChatEditor internal constructor(
        val anchor: FabAnchor,
        val composer: FabComposer? = null,
    ) : FloatingBarContent
}

/** The action face and its optional persistent bar content are published as one route claim. */
data class FloatingBarSpec(
    val action: AppFabSpec,
    val content: FloatingBarContent? = null,
)

internal fun FloatingBarSpec.presentationOnly(): FloatingBarSpec = copy(
    action = action.copy(
        onClick = NoFabAction,
        wheel = emptyList(),
        sides = emptyList(),
    ),
    content = (content as? FloatingBarContent.HomeNavigation)?.let { home ->
        FloatingBarContent.HomeNavigation(
            home.dock.copy(
                topActions = home.dock.topActions.map { it.copy(onClick = NoFabAction) },
                tabs = home.dock.tabs.map { it.copy(onClick = NoFabAction) },
            ),
        )
    },
)
