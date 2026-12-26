## Browser Agent 2.6.0

**Install:** download `browser-agent-v2.6.0.apk` below and open it (Android 8.0 or newer). The `SHA256SUMS.txt` file lets you check the download.

**What's new**
- Reader mode: open the menu > Reader mode, or choose Reader mode for the toolbar button, to see the main article of a page in a clean, distraction-free view. Exit from the Reader bar, the menu or Escape; the original page stays underneath, unchanged.
- Bookmark folders: organize bookmarks into folders, rename or delete folders, filter by folder, and move bookmarks between folders. Backups include the folder layout.
- Picture-in-picture: send the page's video to Android's floating picture-in-picture window from the menu or toolbar button and keep using other apps; leaving the window restores the page.
- Background playback: pages are kept visibly active so sites that pause on visibility changes (such as YouTube) keep audio and video playing when you leave the app or switch tabs; the media notification can pause or stop them.
- Home screen widgets: choose Search (a wide search/address bar), Ask AI (a prompt button with Summarize, Explain and Research starters that open the AI panel ready to edit) or Quick actions (New tab, Private, Tabs and Bookmarks). The widgets show no page data and only open the browser with the action you tap; AI starter prompts are not sent until you tap Send.
- Refreshed look: a redesigned start page with a quick dock (Private, Tabs, Bookmarks), grouped shortcuts and a recent-pages card, a floating pill toolbar and tab strip, and a more polished AI panel with updated starter cards and rounded surfaces.
- Official plugins: optional add-ons made by Browser Agent (Back to top, Video speed and Dark pages) now appear under Extensions with an Official badge. Tap Download to add one; they are bundled with the app, work offline, and can be turned off, disabled or removed like any other extension.
- Link and image previews: long-press a link or an image and choose Preview page or Preview image to see its title, description, image and address before opening it. Open it in this tab, a new tab or a private tab; previews opened from a private tab stay private.
- Selected text suggestions: selecting text on a page offers Search web and Ask AI in the selection menu. Search web opens a preview page for the search with your chosen engine, where you can open it in a new tab or this tab; Ask AI opens the AI panel with the selected text ready to edit and send. Password selections never show these actions.
- Private tab options: turn on "Open links in private tab" under Settings > Privacy & security > Private tabs to open links and files from other apps in a private tab, and "Lock private tabs with biometrics" to require your fingerprint, face or screen lock before private tabs are shown and when you return to the app. The check runs through Android on your phone.
- Streaming AI replies and DeepThink: AI answers appear in the chat as they stream in. The DeepThink toggle asks supporting models to reason more deeply, shows their reasoning in a separate collapsible card, and is disabled for models/providers without thinking support. Reasoning from earlier turns is never sent in later turns (same-turn tool follow-ups may pass back that turn's reasoning).
- Missing-site errors: an address that cannot be resolved now shows its own "Site not found" page. "No internet connection" is kept for offline or failed connections, and HTTP 404 keeps its own "Page not found" page.
- First-run welcome guide: a new install opens with a short welcome message and one-tap guides to set up the optional AI, customize the browser (theme, colours, start page and search) or make Browser Agent the default browser.
- No AI provider by default: fresh installs start with no provider, API key or model pre-filled. The AI panel and start-page card point straight to Providers & models, where you add your own provider and model; the browser works fully without the AI.
- Update notifications: when GitHub has a newer release, the browser checks at launch and shows a friendly notification (with a randomly chosen line such as "Hey, vX.Y.Z is available!" or "You're lagging behind — vX.Y.Z is out") once per version. Tap it to open the release, or use Download update to get the APK directly. Manual checks under Settings > About still work.
- On-device page translation: open the menu > Translate page. Translation runs on your phone with Firefox Translations (Mozilla Bergamot), not Google or a cloud translation service. A language model that is not on the phone yet is downloaded once from Mozilla.
- PDFs from anywhere: PDFs opened from other apps, download notifications and the Downloads screen now open in a browser tab, and the PDF viewer keeps working offline.
- Custom search engines can be edited: change the name, results address or suggestions address of a saved engine and save your changes without adding it again.
- More control: pick what the toolbar button beside the address bar does (AI, new tab, private tab, share, print, find, reader mode, picture-in-picture, downloads, bookmarks or nothing), swipe tab and group cards to close them, use the new home button, choose whether the AI chat opens at the bottom or top of the page, and keep one-time verification codes out of password saving and autofill.
- Clearer permission prompts: location, camera, microphone and notification prompts and site settings use matching icons, so you can see at a glance what a site is asking for.
- PDF viewing and Ask about PDF: PDF links open in the browser, and an "Ask about PDF" button lets you ask the AI questions about the document using its extracted text. Text extraction is more reliable across different PDF types (including compressed and multi-page documents); scanned image-only PDFs still need text recognition. The AI chat also keeps the page or video context visible while you work.
- Password manager improvements: more reliable saving and autofill across sign-in forms, clearer save/update prompts, and a redesigned Passwords screen with search, show/hide, copy with automatic clipboard clearing, edit and delete. Passwords stay encrypted on the phone and are never shared with the AI.
- Smarter address bar: search-results pages now show the search words instead of the full address, ready to edit and search again with one tap. This works with built-in, custom and one-time search engines, and still finds the words when a search site adds extra parameters, reorders them, or uses a country/mobile address.
- Local addresses work over http by default when no scheme is typed, including `localhost`, `127.0.0.1`, private network addresses such as `192.168.x.x`, `10.x.x.x` and `172.16–31.x.x`, and IPv6 loopback. `0.0.0.0` is opened as `127.0.0.1` so local servers on the phone (and `adb reverse`) work even though Firefox blocks the unspecified host.
- Reopen closed tab: the side menu and tab switcher now have "Reopen closed tab", along with the existing Undo snackbar in the tab switcher, so a tab closed from the top tab strip or menu can be brought back.
- About page: see the app version and build, Firefox engine (GeckoView) version and Android version, check GitHub for a newer release, and read help about AI providers, Base URLs, API keys, privacy and free options.
- Final polish: clearer Base URL wording, Next/Done keyboard navigation between form fields, consistent trash icons for delete actions, and fixes for video Ask AI context and settings/backup details.

**Known limits**
- Reader mode picks the main article automatically; pages without a recognizable article keep their normal view.
- Picture-in-picture depends on the video and device supporting Android's floating window; the video is fitted to the window and the page is restored when you close it.
- Ask AI on videos is experimental: reading captions can fail on some videos (YouTube changes this often).
- PDF answers depend on the PDF containing selectable text; image-only scans cannot be read without OCR.
- AI in private tabs is off by default. When it is on, requests go to the AI provider you chose, but chats are not saved.
- Background media playback and the incognito notice use notifications; on Android 13 and newer, allow notifications for the ongoing controls and update alerts.
- The startup update check contacts GitHub's release API to compare the latest published version with the installed one; notifications need Android's notification permission on Android 13 and newer.
- A new version installs over the old one and keeps your data when both are signed with the release key. If you are coming from a debug build signed with another key, uninstall it first (its data will be lost).

See the README and PRIVACY pages in the repository for details.
