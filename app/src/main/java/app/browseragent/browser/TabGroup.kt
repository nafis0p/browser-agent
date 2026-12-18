package app.browseragent.browser

/** How many group colours the tab window offers (0 until GROUP_COLOR_COUNT - 1). */
const val GROUP_COLOR_COUNT = 8

/** One Chrome-like tab group: a name and a colour. Its tabs point at it with BrowserTab.groupId. */
data class TabGroup(val id: Int, val name: String, val color: Int)
