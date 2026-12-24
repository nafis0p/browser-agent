package app.browseragent.ui

/** One action that can sit in the toolbar button slot beside the address bar. */
internal data class ToolbarActionOption(
    val key: String,
    val title: String,
    val subtitle: String,
    val icon: String,
    val fallback: String,
)

/**
 * The choices for the toolbar action button. The AI button is the default; the others make the
 * same spot useful for a new tab, sharing, printing and other common browser actions.
 */
internal val TOOLBAR_ACTIONS: List<ToolbarActionOption> = listOf(
    ToolbarActionOption(
        "ai",
        "AI assistant",
        "Open or close the AI chat with the sparkles button (hidden when the AI is off or not allowed in private tabs).",
        "sparkles",
        "AI",
    ),
    ToolbarActionOption(
        "new_tab",
        "New tab",
        "Open a fresh tab on the normal start page.",
        "new_tab",
        "+",
    ),
    ToolbarActionOption(
        "new_private_tab",
        "New private tab",
        "Open a fresh tab in the private window.",
        "incognito",
        "\ud83d\udd76",
    ),
    ToolbarActionOption(
        "share",
        "Share link",
        "Send the address of the page you are on to another app.",
        "share",
        "\u2197",
    ),
    ToolbarActionOption(
        "print",
        "Print",
        "Open Android's print dialog for the page you are on.",
        "print",
        "\ud83d\udda8\ufe0f",
    ),
    ToolbarActionOption(
        "find",
        "Find in page",
        "Search for words on the page you are on.",
        "search_in_page",
        "\ud83d\udd0d",
    ),
    ToolbarActionOption(
        "reader",
        "Reader mode",
        "Show a clean, distraction-free article view. Tap again to return to the page.",
        "reader",
        "\ud83d\udcd6",
    ),
    ToolbarActionOption(
        "pip",
        "Picture-in-picture",
        "Play the page's video in a small floating window while you use other apps.",
        "pip",
        "\u25eb",
    ),
    ToolbarActionOption(
        "downloads",
        "Downloads",
        "Open your downloads.",
        "download",
        "\u2193",
    ),
    ToolbarActionOption(
        "bookmarks",
        "Bookmarks",
        "Open your saved bookmarks.",
        "bookmark",
        "\ud83d\udcd1",
    ),
    ToolbarActionOption(
        "none",
        "No button",
        "Hide the button beside the address bar. AI chat stays available from the side menu.",
        "close",
        "\u2715",
    ),
)

/** Looks up an action key, falling back to the AI button for an unknown saved value. */
internal fun toolbarActionOf(key: String): ToolbarActionOption =
    TOOLBAR_ACTIONS.firstOrNull { it.key == key } ?: TOOLBAR_ACTIONS.first()
