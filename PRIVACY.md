# Privacy

Browser Agent has no server of its own and collects nothing about you. Everything below stays on your phone unless it is listed under "What leaves your phone".

## What is kept on your phone
- Tabs, history, bookmarks (with their folders), downloads and saved pages.
- Installed extensions, and which official Browser Agent plugins you chose to add.
- Cookies and site data, like any browser (you can block or clear them under Settings > Privacy & security).
- Passwords you chose to save. They are encrypted with a key of the Android Keystore that cannot leave the phone. Viewing them asks for your phone lock.
- Your AI providers, keys and models, and the personal data you typed for the AI to use. API keys are stored with Android's encrypted preferences.
- Private tabs keep nothing: no history, no cookies after they close, no saved tabs, no bookmarks, and no passwords are offered for saving. Their pages are hidden from screenshots by default. Extensions do not run in private tabs unless you turn on "Allow in private tabs" for that extension. If you turn on "AI in private tabs", those chats stay in memory only and are never saved to AI chat history. If you turn on "Lock private tabs with biometrics", Android's fingerprint, face or screen-lock prompt runs on your phone; the app never sees or stores your biometric data. If you turn on "Open links in private tab", links and files that other apps send to Browser Agent open in a private tab.

## What leaves your phone
- **Websites you visit** receive the requests that any browser sends. You can reduce this with the cookie policy, HTTPS-only mode and an ad blocker such as uBlock Origin.
- **Link and image previews** fetch the link's page details and preview image, or the image itself, from the site using the cookies of the tab they were opened from (the private session for a private tab), and do not save them to history. **Selected text** is only sent to your search engine if you open the search from its preview page, and to your AI provider only if you tap Send in the AI panel; password selections never offer Search web or Ask AI.
- **Your network status stays on the phone.** Android's network state is read only to show "No internet connection" instead of "Site not found" when an address cannot be reached.
- **Reader mode and picture-in-picture** run on your phone. Reader mode reads the page already loaded and shows a cleaned copy; picture-in-picture only moves the page's video into Android's floating window. Neither sends page text or other data anywhere. A video in a picture-in-picture window is visible over other apps, just like any floating video.
- **Search suggestions.** While you type in the address bar, the text is sent to your search engine to get suggestions. Turn this off under Settings > Search.
- **Translation language models.** Page translation runs on your phone with Firefox Translations (Mozilla Bergamot). The page text is not sent to Google or another translation service. The first time you translate a language pair, the needed language model and engine are downloaded from Mozilla's servers.
- **The home screen widgets** have no data of their own and send nothing. Each button only opens Browser Agent with the action you tapped (search/address entry, AI, a starter prompt, new tab, private tab, tabs or bookmarks). Ask AI starter prompts only fill the AI input box; nothing is sent to the AI provider until you tap Send.
- **The AI provider you chose**, only when you use the AI. No provider or model is set up by default. It receives your messages, and the text and the list of buttons and fields of the page you are on, so it can answer and act. Text that matches personal data you stored (your email, password, phone, address, card) and the saved logins of the site is replaced by placeholders before anything is sent. If DeepThink is on, the request also asks a supporting provider to think more deeply; the reasoning it returns is shown in the chat. It may be passed back within the same turn so tool steps can continue, but reasoning from earlier turns is removed and never sent in later turns. The AI does not work in private tabs unless you turn on "AI in private tabs" (off by default); when it is on, the same messages and page text go to your provider, but private-tab chats are not saved. When you ask about a video, the captions of that video are read by the app (from YouTube, or from the page) and only the parts the AI asks for are sent.
- **Update checks.** When the browser starts, and when you tap Check for updates under Settings > About, it asks GitHub for the latest Browser Agent release so it can tell you when a newer version exists. No account or device ID is sent; GitHub sees the request like any other web request from your phone. If a newer version is available, the notification opens the release page or APK download.
- **Extensions** run with the permissions you approved when you added them. If you turn on "Allow in private tabs" for an extension, it can also see and change pages in private tabs while the extension is enabled. Extensions and their updates are downloaded from addons.mozilla.org. Official Browser Agent plugins ship inside the APK and never download anything to be added or updated, and updates of the browser engine are not downloaded by the app (it ships with the version in the APK).

## Your choices
- Turn the AI off: Settings > AI settings > Behaviour & privacy.
- Stop AI in private tabs: the same page, "AI in private tabs" (off by default).
- Do not tell the AI what you do by hand: the same page.
- Do not remember where the video Ask AI button was dragged: the same page, "Remember Ask AI button position".
- Keep private pages out of bookmarks when bookmarking several tabs or a whole tab group: private tabs are skipped automatically.
- Turn background media playback off: Settings > Tabs & gestures > Media.
- Forget a site's cookies when you leave it: open the shield in the address bar > Cookies and site data > "Forget me when I close the site", or block its cookies there.
- Stop an extension in private tabs: Extensions > Allow in private tabs (off by default for every extension).
- Choose whether links from other apps open privately, or lock private tabs behind your screen lock: Settings > Privacy & security > Private tabs.
- Clear history, cookies, site data, AI chats: Settings > Privacy & security.

There is no account, no advertising and no analytics.
