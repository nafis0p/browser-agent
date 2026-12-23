## Browser Agent 2.5.0

**Install:** download `browser-agent-v2.5.0.apk` below and open it (Android 8.0 or newer). The `SHA256SUMS.txt` file lets you check the download.

**What's new**
- PDF viewing and Ask about PDF: PDF links open in the browser, and an "Ask about PDF" button lets you ask the AI questions about the document using its extracted text. Text extraction is more reliable across different PDF types (including compressed and multi-page documents); scanned image-only PDFs still need text recognition. The AI chat also keeps the page or video context visible while you work.
- Password manager improvements: more reliable saving and autofill across sign-in forms, clearer save/update prompts, and a redesigned Passwords screen with search, show/hide, copy with automatic clipboard clearing, edit and delete. Passwords stay encrypted on the phone and are never shared with the AI.
- Smarter address bar: search-results pages now show the search words instead of the full address, ready to edit and search again with one tap. This works with built-in, custom and one-time search engines, and still finds the words when a search site adds extra parameters, reorders them, or uses a country/mobile address.
- Local addresses work over http by default when no scheme is typed, including `localhost`, `127.0.0.1`, private network addresses such as `192.168.x.x`, `10.x.x.x` and `172.16–31.x.x`, and IPv6 loopback. `0.0.0.0` is opened as `127.0.0.1` so local servers on the phone (and `adb reverse`) work even though Firefox blocks the unspecified host.
- Reopen closed tab: the side menu and tab switcher now have "Reopen closed tab", along with the existing Undo snackbar in the tab switcher, so a tab closed from the top tab strip or menu can be brought back.
- About page: see the app version and build, Firefox engine (GeckoView) version and Android version, check GitHub for a newer release, and read help about AI providers, Base URLs, API keys, privacy and free options.
- Final polish: clearer Base URL wording, Next/Done keyboard navigation between form fields, consistent trash icons for delete actions, and fixes for video Ask AI context and settings/backup details.

**Known limits**
- Ask AI on videos is experimental: reading captions can fail on some videos (YouTube changes this often).
- PDF answers depend on the PDF containing selectable text; image-only scans cannot be read without OCR.
- AI in private tabs is off by default. When it is on, requests go to the AI provider you chose, but chats are not saved.
- Background media playback and the incognito notice use notifications; on Android 13 and newer, allow notifications for the ongoing controls.
- A new version installs over the old one and keeps your data when both are signed with the release key. If you are coming from a debug build signed with another key, uninstall it first (its data will be lost).

See the README and PRIVACY pages in the repository for details.
