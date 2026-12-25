package app.browseragent.browser

/**
 * An optional plugin made by Browser Agent. It is bundled with the app, marked "Official" in
 * Extensions, and only added when the user taps Download; nothing is installed by default.
 *
 * [asset] is a folder under assets/official/ holding the WebExtension files. It is added as a
 * built-in extension only when the user taps Download, so it needs no Mozilla signature and no
 * network connection.
 */
class OfficialPlugin(
    val id: String,
    val name: String,
    val description: String,
    val version: String,
    val asset: String,
    val icon: String,
    val iconFallback: String,
)

/** The official plugins that come with Browser Agent. All of them are optional. */
object OfficialPlugins {
    val all: List<OfficialPlugin> = listOf(
        OfficialPlugin(
            id = "back-to-top@browseragent.app",
            name = "Back to top",
            description = "Adds a small button when you scroll down a page so one tap takes you back to the top.",
            version = "1.0",
            asset = "back-to-top",
            icon = "arrow_up_left",
            iconFallback = "\u2191",
        ),
        OfficialPlugin(
            id = "video-speed@browseragent.app",
            name = "Video speed",
            description = "Adds a small button on pages with video to cycle the playback speed: 1x, 1.25x, 1.5x and 2x.",
            version = "1.0",
            asset = "video-speed",
            icon = "video",
            iconFallback = "\u25b6",
        ),
        OfficialPlugin(
            id = "dark-pages@browseragent.app",
            name = "Dark pages",
            description = "Turns light pages dark with a colour inversion that keeps photos and videos looking normal. Turn it off or remove it at any time.",
            version = "1.0",
            asset = "dark-pages",
            icon = "eye-slashed",
            iconFallback = "\ud83c\udf19",
        ),
    )

    /** True when the add-on id is one of the official Browser Agent plugins. */
    fun isOfficial(id: String): Boolean = all.any { it.id == id }

    /** The official plugin with this add-on id, or null for an add-on from somewhere else. */
    fun byId(id: String): OfficialPlugin? = all.firstOrNull { it.id == id }
}
