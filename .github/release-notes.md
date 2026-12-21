## Browser Agent 2.0.0

The second release.

**Install:** download `browser-agent-v2.0.0.apk` below and open it (Android 8.0 or newer). The `SHA256SUMS.txt` file lets you check the download.

**What's new**
- AI chat improvements: the chat panel is anchored to the top of the page and can be resized by dragging its bottom edge, with a themed background, clearer message bubbles, a tidier steps list and a redesigned empty state. Replies now render LaTeX math offline (inline `$...$` or `\(...\)`, display `$$...$$` or `\[...\]`) alongside Markdown, tables and code.
- Video Ask AI button: drag the Ask AI button on a video to any corner you like. The new "Remember Ask AI button position" switch under Settings > AI settings > Behaviour & privacy keeps that place on other videos; turn it off for the default position.
- Settings cleanup: the duplicate "Backup & restore" entry was removed from AI settings and stays under Data in the main settings list.
- Tab groups: create and name a group, pick a colour, add tabs, open the grouped tabs together, then edit, disband or close the whole group. Normal tabs, Incognito and Tab groups are always one tap away from the tab switcher, the tab strip mode button and the side menu. The Normal view shows every tab group plus ungrouped tabs, the Tab groups view shows only groups, tabs are picked with a circle for bookmarking or deleting together, and a tab can be dragged onto a group card to join it. Group menus include "Bookmark all tabs" and "Disband group" (keeps the tabs open).
- AI in private tabs (optional, off by default): when on, AI chat and Ask AI on videos work in private tabs too, and private-tab chats are never saved to AI chat history.
- Incognito notification: while private tabs are open, an ongoing "Incognito is open" notification lets you close all of them with one tap.
- Background media playback: audio and video keep playing when you switch tabs or leave the app, with notification controls to pause or stop. Playback stops when the browser is swiped away from recent apps, and the Close button stops both the media and the playback notification. Turn it off under Settings > Tabs & gestures > Media if you prefer media to pause when you leave.
- Per-page orientation locks: pages that ask for portrait or landscape rotate the screen only when they ask, instead of forcing landscape everywhere.
- Site panel pages for permissions, cookies and site data, and app redirects. Cookies can be set per site to follow the browser setting, block all cookies, block third-party cookies, allow all cookies, or "Forget me when I close the site", alongside a clear button.
- Top tab bar like Chrome desktop (favicon, truncated title and close button) that switches tabs and hides together with the toolbar when scroll-to-hide is on.
- Move a private tab to a normal tab from the browser menu, the private start page or the private tab overview (same address, fresh normal tab; the private session is closed).
- Extension fixes: every extension has its own "Allow in private tabs" switch (off by default), extension settings pages open directly in a tab (including from a button inside the extension popup), and extension popups close reliably (including when the extension opens its own settings page).
- Final UI polish: consistent icons across the app, clearer password and control buttons, download and AI controls, and cleaner empty states.
- Redesigned built-in error pages: a cleaner no-network page and 404 page with the address, clear actions and helpful suggestions.
- New appearance and start-page customization: a pure black mode for OLED screens in dark theme, a custom accent colour with RGB sliders alongside more colour presets, show or hide the top tab strip and the toolbar AI button, and start-page options for the greeting with an optional name, recently visited pages, the AI card, 2/3/4 shortcut columns, backgrounds and text size.
- Redesigned settings: a searchable settings hub with grouped cards, clearer page headers, a live appearance preview with theme cards, and a consistent look across browser, AI, agent, provider and backup settings.

**Known limits**
- Ask AI on videos is experimental: reading captions can fail on some videos (YouTube changes this often).
- AI in private tabs is off by default. When it is on, requests go to the AI provider you chose, but chats are not saved.
- Background media playback and the incognito notice use notifications; on Android 13 and newer, allow notifications for the ongoing controls.
- The first install of a build signed with this release key cannot be placed over a debug build: uninstall the debug build first (your data in it will be lost).

See the README and PRIVACY pages in the repository for details.
