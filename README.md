# Browser Agent

A private-first web browser for Android, built on the Firefox engine (GeckoView), with an AI assistant that can read the page you are on and do things in it for you. You choose the AI provider and keep your own API keys.

## What it does

**Browsing**
- Firefox engine, tabs (with tab sleep to save memory), private tabs, find in page, page zoom per site, text size, desktop site, print, offline pages, bookmarks, history, passwords.
- Downloads with pause and resume, a progress notification with buttons, and a choice of where files go.
- Extensions from addons.mozilla.org (uBlock Origin works), popups and sign-in windows, HTTP login boxes, file and camera uploads, colour, date and time inputs, form suggestions and datalists.
- Open in app: links that belong to another app (Play Store, chats, videos) can open there.
- Can be set as the default browser.
- Per-site permissions (location, camera, microphone, notifications) with a clear-cookies button, a cookie policy, HTTPS-only mode and the Global Privacy Control signal.
- Gestures: pull to refresh, hide the toolbar while scrolling, slide the toolbar to switch tabs. All can be turned off.

**AI assistant**
- Works with any OpenAI-compatible provider. Several providers and models can be chained, so another one is tried when one fails.
- Reads the page, clicks, fills in forms, scrolls and works across tabs. Personal data such as your email, passwords and card details are never shown to the AI: it writes placeholders and the app fills in the real values after you approve.
- Passwords of the built-in password manager are filled the same way and are never sent to the AI.
- Ask AI on videos (experimental): a button on a video lets you ask about it using its captions.
- The AI never works in private tabs.

## Install

Download the APK of the latest version from the [Releases](../../releases) page and open it on your phone (Android 8.0 or newer; 32-bit and 64-bit ARM phones). Android will ask you to allow installs from your browser or file manager the first time.

A new version installs over the old one and keeps your settings, because every release is signed with the same key.

## First steps

1. Open the menu (the three dots) > Settings > AI settings > Providers & models.
2. Add a provider (the address of its OpenAI-compatible API and your key) and a model name.
3. Tap the AI button in the toolbar and ask for something, for example: "find the cheapest flight to ...".

The AI is optional: turn it off under Settings > AI settings > Behaviour & privacy and the app is a normal browser.

## Privacy

See [PRIVACY.md](PRIVACY.md). In short: nothing is sent to us. When you use the AI, the text of the page you are on (without the personal data you stored) goes to the provider you chose.

## Build it yourself

The project builds with the workflow in `.github/workflows`:
- `build.yml` builds a debug APK on every push.
- `release.yml` builds a signed release APK when a tag such as `v1.0.0` is created, and attaches it to a GitHub release. It needs the secret `RELEASE_PASSWORD` (the password of the release key stored encrypted in `app/release.keystore.enc.b64`).

The launcher icon is `icons/app_icon.png`; the toolbar and menu icons are SVG files in `app/src/main/assets/icons/`.

## Licences

The browser engine is [GeckoView](https://mozilla.github.io/geckoview/) (Mozilla Public License 2.0). Other libraries: Jetpack Compose, AndroidX, OkHttp, kotlinx.serialization and AndroidSVG (Apache License 2.0).
