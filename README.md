# Browser Agent

A private-first web browser for Android, built on the Firefox engine (GeckoView), with an AI assistant that can read the page you are on and do things in it for you. You choose the AI provider and keep your own API keys.

## What it does

**Browsing**
- Firefox engine, tabs (with tab sleep to save memory), tab groups (name, colour, add tabs, open, ungroup or close), private tabs, find in page, on-device page translation (Firefox Translations, not Google), page zoom per site, text size, desktop site, print, offline pages, bookmarks with folders, history, passwords.
- Reader mode: open the menu or choose Reader mode for the toolbar button to see the main article in a clean, isolated view; exit from the Reader bar, the menu or Escape. The original page stays underneath, unchanged.
- Picture-in-picture: send the page's video to Android's floating window from the menu or toolbar button and keep using other apps; leaving the window restores the page.
- A Chrome-desktop-style floating tab strip: each tab shows its favicon, a truncated title and a close button; tap a tab to switch to it. It hides together with the floating pill toolbar when the scroll-to-hide setting is on. The start page has a quick dock (Private, Tabs, Bookmarks), grouped shortcuts, an AI card and a recent-pages card.
- Tab groups: create and name a group, pick a colour, add tabs, open the grouped tabs together, then edit, disband or close the whole group. Normal tabs, Incognito and Tab groups can be switched from the tab switcher, the tab strip mode button or the side menu at any time. The Normal view shows all tab groups and ungrouped tabs; the Tab groups view shows only groups. Tabs can be picked for bookmarking or deleting together, dragged onto a group card to join it, and every group can bookmark all its tabs or disband while keeping the tabs open.
- Preview pages: long-press a link or an image and choose Preview page or Preview image to see its title, description, image and address first. Open it in this tab, a new tab or a private tab; a preview opened from a private tab stays private. Link and image previews use the cookies of the tab they were opened from (the private session for a private tab), so pages and images behind a login load as they do in that tab, and previews are not added to history.
- Selected text: selecting text on a page adds Search web and Ask AI to the selection menu (never for password fields). Search web opens a preview page for a search with your chosen search engine, ready to open in this tab, a new tab or a private tab; Ask AI opens the AI panel with the selected text ready to edit and send.
- Downloads with pause and resume, a progress notification with buttons, and a choice of where files go.
- Background media playback (on by default): audio and video keep playing when you switch tabs or leave the app, including sites that pause on page visibility changes (such as YouTube), with a notification to pause or stop them. Playback stops when the browser is swiped away from recent apps, and Close stops the notification too. Turn it off under Settings > Tabs & gestures > Media.
- Private tabs: an ongoing "Incognito is open" notification is shown while private tabs are open; tap it to close all private tabs at once. Any private tab can be moved to a normal tab from the menu or the private start page: the same address opens in a normal tab and the private session is closed. Choose "Open links in private tab" under Settings > Privacy & security > Private tabs to send links and files opened from other apps straight to a private tab, and "Lock private tabs with biometrics" to require your fingerprint, face or screen lock before private tabs are shown and whenever you return to the app.
- Home screen widgets: choose Search (a wide search/address bar), Ask AI (a prompt button with Summarize, Explain and Research starters that open the AI panel with the prompt ready to edit) or Quick actions (New tab, Private, Tabs and Bookmarks). The widgets show no page data and only open the browser with the chosen action; starter prompts are not sent until you tap Send.
- Per-page orientation locks: a page or fullscreen video can ask for portrait or landscape, and the rest of the browser follows the phone.
- Extensions from addons.mozilla.org (uBlock Origin works), popups and sign-in windows, HTTP login boxes, file and camera uploads, colour, date and time inputs, form suggestions and datalists.
- Official plugins: optional add-ons made by Browser Agent (Back to top, Video speed and Dark pages) are listed under Extensions with an Official badge. Nothing is installed until you tap Download; each can be turned off in private tabs, disabled or removed like any other extension. Their files are bundled in the app, so adding them works offline.
- Extensions open their own settings (options) page directly in a tab, and their popups close cleanly (with Close, Back, or when the extension sends you to its settings page). Every extension has an "Allow in private tabs" switch under Extensions; it is off by default.
- Open in app: links that belong to another app (Play Store, chats, videos) can open there.
- Can be set as the default browser.
- First-run guide: a welcome message on a new install points to AI setup, appearance customization and setting Browser Agent as the default browser.
- Update notifications: when a newer release is available on GitHub, a friendly notification (with a randomly chosen nudge, shown once per version) offers the release page and direct APK download. Updates can still be checked manually under Settings > About.
- Per-site permissions (location, camera, microphone, notifications) with a clear-cookies button, per-site cookie choices (follow the browser, block all, block third-party, allow all, and "Forget me when I close the site"), a global cookie policy, HTTPS-only mode and the Global Privacy Control signal.
- Gestures: pull to refresh, hide the toolbar while scrolling, slide the toolbar to switch tabs. All can be turned off.

**AI assistant**
- No AI provider is set up by default. The AI panel and start-page card offer a shortcut to add one under Settings > AI settings > Providers & models; the browser works normally without it.
- Works with any OpenAI-compatible provider. Several providers and models can be chained, so another one is tried when one fails.
- Replies stream into the chat as they arrive. DeepThink asks models and providers that support thinking to reason more deeply, and shows reasoning in a separate collapsible card (from reasoning fields or leading think/thinking/thought tags). It is disabled for models that do not support thinking. Within the same turn, reasoning may be sent back so tool steps can continue; reasoning from earlier turns is never sent in later turns.
- Reads the page, clicks, fills in forms, scrolls and works across tabs. Personal data such as your email, passwords and card details are never shown to the AI: it writes placeholders and the app fills in the real values after you approve.
- Passwords of the built-in password manager are filled the same way and are never sent to the AI.
- Ask AI on videos (experimental): a button on a video lets you ask about it using its captions. Drag the button to a corner you like; turn on "Remember Ask AI button position" under Settings > AI settings > Behaviour & privacy to keep that place on other videos.
- AI chat is a resizable panel anchored to the top of the page with a themed background: drag its bottom edge to change its height. Replies show Markdown, tables, code and LaTeX math (inline `$...$` or `\(...\)`, display `$$...$$` or `\[...\]`) offline using readable Unicode.
- AI in private tabs is off by default. Turn it on under Settings > AI settings > Behaviour & privacy: AI chat and Ask AI on videos then work in private tabs too, but private-tab chats are kept in memory only and are never saved to AI chat history. When it is off, private tabs have no AI button and no Ask AI on videos.

## Install

Download the APK of the latest version from the [Releases](../../releases) page and open it on your phone (Android 8.0 or newer; 32-bit and 64-bit ARM phones). Android will ask you to allow installs from your browser or file manager the first time.

A new version installs over the old one and keeps your settings, because every release is signed with the same key.

## First steps

1. The first time you open the browser, a short welcome guide offers shortcuts to set up the optional AI, customize the browser and make it your default browser.
2. To set up the AI, open the menu (the three dots) > Settings > AI settings > Providers & models. No AI provider is filled in by default.
3. Tap Add provider (its OpenAI-compatible API address and your key) and Add model (give it a name and a route such as `ProviderName: model-id`), then tap Save.
4. Tap the AI button in the toolbar (or the AI card on the start page) and ask for something, for example: "find the cheapest flight to ...".

The AI is optional: turn it off under Settings > AI settings > Behaviour & privacy and the app is a normal browser. If the AI button is tapped before a provider is set up, it offers a shortcut to the same setup page.

When a newer release is published on GitHub, the app checks at startup and shows a notification once per version with a link to the release and APK download. You can also check manually and download updates under Settings > About.

## Privacy

See [PRIVACY.md](PRIVACY.md). In short: nothing is sent to us. When you use the AI, the text of the page you are on (without the personal data you stored) goes to the provider you chose.

## Build it yourself

The project builds with the workflow in `.github/workflows`:
- `build.yml` builds a debug APK on every push.
- `release.yml` builds a signed release APK when a tag such as `v2.0.0` is created, and attaches it to a GitHub release. It needs the secret `RELEASE_PASSWORD` (the password of the release key stored encrypted in `app/release.keystore.enc.b64`).

The launcher icon is `icons/app_icon.png`; the toolbar and menu icons are SVG files in `app/src/main/assets/icons/`.

## Licences

The browser engine is [GeckoView](https://mozilla.github.io/geckoview/) (Mozilla Public License 2.0). Other libraries: Jetpack Compose, AndroidX, OkHttp, kotlinx.serialization and AndroidSVG (Apache License 2.0).
