package app.browseragent

import android.Manifest
import android.app.Activity
import android.app.KeyguardManager
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.util.Rational
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.annotation.RequiresApi
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import app.browseragent.agent.AgentViewModel
import app.browseragent.browser.BrowserController
import app.browseragent.browser.BrowserUiAction
import app.browseragent.browser.DownloadNotifications
import app.browseragent.browser.MediaPlaybackManager
import app.browseragent.browser.PrivateTabsNotification
import app.browseragent.browser.UpdateNotification
import app.browseragent.browser.cachePdfForBrowser
import app.browseragent.browser.isPdfUri
import app.browseragent.data.ACCENTS
import app.browseragent.data.ReleaseInfo
import app.browseragent.data.Updates
import app.browseragent.ui.AppRoot

class MainActivity : ComponentActivity() {
    private val vm: AgentViewModel by viewModels()
    private lateinit var browser: BrowserController
    private lateinit var privateTabsNotification: PrivateTabsNotification
    private lateinit var mediaPlayback: MediaPlaybackManager
    private lateinit var updateNotification: UpdateNotification
    private var pendingUpdate: Pair<ReleaseInfo, String>? = null

    /** True between onResume and onStop; the private lock waits for the app to be visible. */
    private var appForeground by mutableStateOf(false)

    /** Goes up each time the app is sent to the background, so private tabs lock again. */
    private var privateLockEpoch by mutableIntStateOf(0)

    // Face/fingerprint/screen-lock confirmation for private tabs (also works on Android 8.x
    // through the phone lock screen).
    private var privateUnlockInFlight = false
    private var privateCredentialInFlight = false
    private var privateUnlockResult: ((Boolean) -> Unit)? = null
    private var privateUnlockCancel: CancellationSignal? = null
    private val privateCredentialUnlock = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        privateCredentialInFlight = false
        // The phone's lock screen was opened on purpose; its answer counts even though our
        // activity is still stopped while the result is delivered.
        finishPrivateUnlock(result.resultCode == Activity.RESULT_OK, allowWhileStopped = true)
    }

    private fun notificationPermissionGranted(): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    // Android 13 and newer: the incognito and update notifications need the user's permission.
    private val notificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (::browser.isInitialized) privateTabsNotification.update(browser.privateTabCount() > 0)
        val pending = pendingUpdate
        pendingUpdate = null
        if (pending != null && granted && ::updateNotification.isInitialized) {
            if (updateNotification.show(pending.first, pending.second)) {
                getSharedPreferences("app_prefs", MODE_PRIVATE).edit()
                    .putString("update_notified_tag", pending.first.tag)
                    .apply()
            }
        }
    }

    private fun askNotificationPermissionOnce() {
        if (Build.VERSION.SDK_INT < 33) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        val sp = getSharedPreferences("app_prefs", MODE_PRIVATE)
        if (sp.getBoolean("private_notif_asked", false)) return
        sp.edit().putBoolean("private_notif_asked", true).apply()
        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    // A page asked for the location, camera or microphone and Android needs the user's permission.
    private var androidPermissionDone: ((Boolean) -> Unit)? = null
    private val androidPermissions = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        val done = androidPermissionDone
        androidPermissionDone = null
        done?.invoke(results.isNotEmpty() && results.values.all { it })
    }

    /** A link from another app opens in a new tab (or a private one, if chosen in settings). */
    private fun openLink(url: String) {
        if (vm.prefs.openLinksInPrivate) {
            if (!browser.newPrivateTab(url)) {
                if (browser.current.isPrivate) {
                    browser.load(url)
                } else {
                    Toast.makeText(this, "Tab limit reached", Toast.LENGTH_SHORT).show()
                }
            }
        } else if (!browser.newTab(url)) {
            browser.load(url)
        }
    }

    /** Finishes one private-tab unlock request and tells the UI whether it succeeded. */
    private fun finishPrivateUnlock(ok: Boolean, allowWhileStopped: Boolean = false) {
        privateUnlockCancel = null
        privateUnlockInFlight = false
        val done = privateUnlockResult
        privateUnlockResult = null
        // A biometric answer that arrives after the app went away must not unlock it in secret.
        done?.invoke(ok && (appForeground || allowWhileStopped))
    }

    /** Falls back to the phone's PIN, pattern or password confirmation. */
    private fun launchPrivateCredentialUnlock() {
        privateUnlockCancel = null
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (keyguard == null || !keyguard.isDeviceSecure) {
            Toast.makeText(this, "Set up a screen lock to lock private tabs", Toast.LENGTH_LONG).show()
            finishPrivateUnlock(false)
            return
        }
        val intent = keyguard.createConfirmDeviceCredentialIntent(
            "Unlock private tabs",
            "Confirm your phone lock to see private tabs",
        )
        if (intent == null) {
            Toast.makeText(this, "Set up a screen lock to lock private tabs", Toast.LENGTH_LONG).show()
            finishPrivateUnlock(false)
            return
        }
        try {
            privateCredentialInFlight = true
            privateCredentialUnlock.launch(intent)
        } catch (e: Exception) {
            privateCredentialInFlight = false
            Toast.makeText(this, "Could not ask for your screen lock", Toast.LENGTH_SHORT).show()
            finishPrivateUnlock(false)
        }
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private fun launchPrivateBiometricPrompt(): Boolean {
        return try {
            val builder = BiometricPrompt.Builder(this)
                .setTitle("Unlock private tabs")
                .setSubtitle("Confirm your identity to see private tabs")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                builder.setAllowedAuthenticators(
                    BiometricManager.Authenticators.BIOMETRIC_STRONG or
                        BiometricManager.Authenticators.DEVICE_CREDENTIAL,
                )
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                builder.setDeviceCredentialAllowed(true)
            } else {
                builder.setNegativeButton("Cancel", ContextCompat.getMainExecutor(this)) { _, _ ->
                    finishPrivateUnlock(false)
                }
            }
            val cancel = CancellationSignal()
            privateUnlockCancel = cancel
            builder.build().authenticate(
                cancel,
                ContextCompat.getMainExecutor(this),
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        finishPrivateUnlock(true)
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        // No biometrics enrolled/available (or locked out): offer the phone lock instead.
                        // 7/9 = lockout, 11 = none enrolled, 1/12/14/15/18 = hardware/credential issues.
                        if (appForeground &&
                            (errorCode == 1 || errorCode == 7 || errorCode == 9 || errorCode == 11 ||
                                errorCode == 12 || errorCode == 14 || errorCode == 15 || errorCode == 18)
                        ) {
                            launchPrivateCredentialUnlock()
                        } else {
                            finishPrivateUnlock(false)
                        }
                    }

                    override fun onAuthenticationFailed() {
                        // Not recognised; the prompt stays up so the user can try again.
                    }
                },
            )
            true
        } catch (e: Exception) {
            privateUnlockCancel = null
            false
        }
    }

    /** Asks for biometrics or the screen lock before private tabs are shown. */
    private fun requestPrivateUnlock(done: (Boolean) -> Unit) {
        if (privateUnlockInFlight || isFinishing || isDestroyed) {
            done(false)
            return
        }
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (keyguard == null || !keyguard.isDeviceSecure) {
            Toast.makeText(this, "Set up a screen lock to lock private tabs", Toast.LENGTH_LONG).show()
            done(false)
            return
        }
        privateUnlockInFlight = true
        privateUnlockResult = done
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && launchPrivateBiometricPrompt()) return
        launchPrivateCredentialUnlock()
    }

    /** Opens a local PDF in the browser, copying other apps' files to a stable app copy first. */
    private fun openPdf(uri: Uri) {
        val original = uri.toString()
        if (uri.scheme.equals("content", ignoreCase = true) && uri.authority == packageName + ".files") {
            openLink(original)
            return
        }
        val app = applicationContext
        Thread({
            val url = cachePdfForBrowser(app, uri) ?: original
            runOnUiThread {
                if (!isFinishing && !isDestroyed) openLink(url)
            }
        }, "pdf-open").start()
    }

    /**
     * Opens the address another app asked this browser to open (a tapped link, a saved page or a
     * local PDF). True when the intent was a link for this browser.
     */
    private fun openIncoming(intent: Intent?): Boolean {
        if (intent == null || intent.action != Intent.ACTION_VIEW) return false
        val data = intent.data ?: return false
        when (data.scheme?.lowercase()) {
            "http", "https" -> openLink(data.toString())
            "file" -> if (isPdfUri(this, data, intent.type)) openPdf(data) else openLink(data.toString())
            "content" -> {
                if (!isPdfUri(this, data, intent.type)) return false
                openPdf(data)
            }
            else -> return false
        }
        return true
    }

    /** Performs an action tapped on the home screen widget. True when the intent was one. */
    private fun handleWidgetAction(intent: Intent?): Boolean {
        if (intent == null) return false
        val action = intent.action ?: return false
        val uiAction = when (action) {
            ACTION_WIDGET_SEARCH -> BrowserUiAction.FOCUS_ADDRESS
            ACTION_WIDGET_AI -> BrowserUiAction.OPEN_AI
            ACTION_WIDGET_NEW_TAB -> BrowserUiAction.NEW_TAB
            ACTION_WIDGET_PRIVATE_TAB -> BrowserUiAction.NEW_PRIVATE_TAB
            ACTION_WIDGET_TABS -> BrowserUiAction.OPEN_TABS
            ACTION_WIDGET_BOOKMARKS -> BrowserUiAction.OPEN_BOOKMARKS
            else -> return false
        }
        browser.requestUiAction(uiAction, intent.getStringExtra(EXTRA_WIDGET_PROMPT).orEmpty())
        // The action was for this launch only; do not run it again if the screen is recreated.
        setIntent(Intent(intent).setAction(Intent.ACTION_MAIN))
        return true
    }

    private fun clearOnExitWanted(): Boolean =
        getSharedPreferences("app_prefs", MODE_PRIVATE).getBoolean("clear_on_exit", false)

    /**
     * Ask GitHub in the background whether a newer release exists. A new version is announced
     * once with a notification (after asking for notification permission on Android 13+ if
     * needed). The user can also check manually under Settings > About.
     */
    private fun checkForUpdatesAtStartup() {
        val app = applicationContext
        Thread({
            val release = Updates.fetchLatestRelease() ?: return@Thread
            val (installed, _) = Updates.appVersion(app)
            if (Updates.isNewerVersion(release.tag, installed) != true) return@Thread
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val sp = getSharedPreferences("app_prefs", MODE_PRIVATE)
                if (sp.getString("update_notified_tag", null) == release.tag) return@runOnUiThread
                if (notificationPermissionGranted()) {
                    if (updateNotification.show(release, installed)) {
                        sp.edit().putString("update_notified_tag", release.tag).apply()
                    }
                } else if (Build.VERSION.SDK_INT >= 33 &&
                    sp.getString("update_permission_tag", null) != release.tag
                ) {
                    sp.edit().putString("update_permission_tag", release.tag).apply()
                    pendingUpdate = release to installed
                    notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }, "update-check").start()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        browser = BrowserController(this)
        browser.onEnterPictureInPicture = { width, height -> enterPip(width, height) }
        // While private tabs are open, an ongoing "Incognito is open" notification stays up; tapping it
        // brings the app back and closes all private tabs.
        privateTabsNotification = PrivateTabsNotification(this)
        updateNotification = UpdateNotification(this)
        browser.onPrivateTabsChanged = { open ->
            privateTabsNotification.update(open)
            if (open) askNotificationPermissionOnce()
        }
        // A page that locks orientation (for example a video in fullscreen) rotates the activity.
        browser.onOrientationLock = { orientation -> requestedOrientation = orientation }
        browser.onOrientationUnlock = { requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
        vm.attach(browser)
        browser.aiPrivateAllowed = { vm.prefs.aiInPrivate }
        browser.askAiAllowed = { tab ->
            vm.prefs.agentEnabled && (!tab.isPrivate || vm.prefs.aiInPrivate)
        }
        browser.askAiRememberPosition = { vm.prefs.askAiRememberPosition }
        vm.prefs.onAiAvailabilityChanged = { browser.refreshAskAi() }
        // Background media playback: a foreground service and media notification while something
        // plays (the setting decides whether playback may continue when the app is in the background).
        browser.backgroundPlaybackAllowed = { vm.prefs.backgroundPlayback }
        browser.refreshBackgroundPlayback()
        mediaPlayback = MediaPlaybackManager(this, browser, vm.prefs) { permissions, done ->
            val ask = browser.prompts.requestAndroid
            if (ask != null) ask(permissions, done) else done(false)
        }
        browser.onMediaStateChanged = { mediaPlayback.update() }
        vm.prefs.onBackgroundPlaybackChanged = {
            if (!vm.prefs.backgroundPlayback) browser.pauseBackgroundMedia()
            browser.refreshBackgroundPlayback()
            mediaPlayback.update()
        }
        // The time after which unused tabs go to sleep is the one set under Settings > Tabs.
        browser.sleepAfterMinutes = { vm.prefs.sleepMinutes }

        // Cookie policy, https-only mode, privacy signal and text size go into the Firefox engine now
        // and whenever the user changes them. Cookies can be cleared from the settings.
        browser.extensions.siteData.applySettings(this)
        // Sites with "Forget me when I close the site" are cleared once at the start of a new
        // session, in case the app was killed without its tabs being destroyed first.
        for (site in browser.siteSettings.forgetSites()) {
            browser.extensions.siteData.clearCookiesAndData(site) {}
        }
        vm.prefs.onRuntimeChanged = { browser.extensions.siteData.applySettings(this) }
        vm.prefs.onClearData = { done -> browser.extensions.siteData.clearEverything(done) }
        vm.prefs.onForgetPermissions = { site ->
            browser.extensions.siteData.forgetFirefoxPermissions(site)
        }
        if (savedInstanceState == null && clearOnExitWanted()) {
            // The app was closed before: what it kept is removed now.
            browser.extensions.siteData.clearEverything { }
        }

        browser.prompts.requestAndroid = { permissions, done ->
            androidPermissionDone = done
            androidPermissions.launch(permissions)
        }

        // Every download gets a notification with its progress (and Pause, Resume and Cancel).
        browser.downloads.listener = DownloadNotifications(this, browser.downloads) { permissions, done ->
            val ask = browser.prompts.requestAndroid
            if (ask != null) ask(permissions, done) else done(false)
        }

        // A tap on the incognito notification closes all private tabs.
        if (intent?.action == ACTION_CLOSE_PRIVATE_TABS) {
            privateTabsNotification.update(false)
            browser.closeAllPrivateTabs()
            setIntent(Intent(intent).setAction(Intent.ACTION_MAIN))
        }

        // A widget tap brings the app forward with its action; a link from another app is opened.
        // Otherwise the tabs of the last run are brought back, and only when there are none, the
        // homepage is opened (or the start page is shown).
        val widgetAction = handleWidgetAction(intent)
        if (savedInstanceState == null) {
            val openedLink = widgetAction || openIncoming(intent)
            if (!openedLink && !browser.restoredTabs) {
                val homepage = vm.store.homepage
                if (homepage.isNotBlank()) browser.load(homepage)
            }
            checkForUpdatesAtStartup()
        }

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (browser.canGoBack()) {
                        browser.back()
                    } else {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            },
        )

        setContent {
            val dark = when (vm.themeMode) {
                "light" -> false
                "dark" -> true
                else -> isSystemInDarkTheme()
            }
            val accentKey = vm.accent
            val accentColor = if (accentKey == "custom") {
                Color(vm.prefs.customAccentColor)
            } else {
                Color((ACCENTS.firstOrNull { it.key == accentKey } ?: ACCENTS[0]).argb)
            }
            val pureBlack = vm.prefs.amoledBlack
            val scheme = if (dark) {
                val base = darkColorScheme()
                darkColorScheme(
                    primary = accentColor,
                    onPrimary = Color.White,
                    primaryContainer = accentColor.copy(alpha = 0.30f),
                    onPrimaryContainer = Color.White,
                    background = if (pureBlack) Color.Black else base.background,
                    surface = if (pureBlack) Color.Black else base.surface,
                    surfaceVariant = if (pureBlack) Color(0xFF121212) else base.surfaceVariant,
                    surfaceContainerLowest = if (pureBlack) Color.Black else base.surfaceContainerLowest,
                    surfaceContainerLow = if (pureBlack) Color(0xFF0A0A0A) else base.surfaceContainerLow,
                    surfaceContainer = if (pureBlack) Color(0xFF0D0D0D) else base.surfaceContainer,
                    surfaceContainerHigh = if (pureBlack) Color(0xFF141414) else base.surfaceContainerHigh,
                    surfaceContainerHighest = if (pureBlack) Color(0xFF1A1A1A) else base.surfaceContainerHighest,
                )
            } else {
                lightColorScheme(
                    primary = accentColor,
                    onPrimary = Color.White,
                    primaryContainer = accentColor.copy(alpha = 0.18f),
                    onPrimaryContainer = accentColor,
                )
            }
            MaterialTheme(colorScheme = scheme) {
                AppRoot(
                    vm,
                    browser,
                    vm.prefs,
                    appForeground = appForeground,
                    lockEpoch = privateLockEpoch,
                    onRequestPrivateUnlock = { done -> requestPrivateUnlock(done) },
                )
            }
        }
    }

    /** Opens Android's picture-in-picture window for the video the page prepared. */
    private fun enterPip(width: Int, height: Int): Boolean {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        // Android accepts aspect ratios between 1:2.39 and 2.39:1.
        var rw = w
        var rh = h
        if (rw > rh * 2.39f) rw = (rh * 2.39f).toInt().coerceAtLeast(1)
        else if (rh > rw * 2.39f) rh = (rw * 2.39f).toInt().coerceAtLeast(1)
        return try {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(rw, rh))
                .build()
            enterPictureInPictureMode(params)
        } catch (e: Exception) {
            false
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        if (::browser.isInitialized) {
            browser.setPipMode(isInPictureInPictureMode)
            if (isInPictureInPictureMode) browser.setAppVisible(true)
        }
    }

    // The app is already open and another app sends it a link.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == ACTION_CLOSE_PRIVATE_TABS) {
            privateTabsNotification.update(false)
            browser.closeAllPrivateTabs()
            setIntent(Intent(intent).setAction(Intent.ACTION_MAIN))
            return
        }
        if (handleWidgetAction(intent)) return
        openIncoming(intent)
    }

    override fun onResume() {
        super.onResume()
        appForeground = true
        if (::browser.isInitialized) privateTabsNotification.update(browser.privateTabCount() > 0)
        if (::browser.isInitialized) browser.setAppVisible(true)
        if (::mediaPlayback.isInitialized) mediaPlayback.update()
    }

    override fun onPause() {
        // With background playback off, media pauses when the app leaves the screen. A video in the
        // picture-in-picture window stays playing.
        if (::browser.isInitialized && !isInPictureInPictureMode && !browser.pipActive) {
            browser.setAppVisible(false)
        }
        super.onPause()
    }

    override fun onStop() {
        appForeground = false
        // Sending the app away locks private tabs again. The phone's own screen-lock confirmation is
        // a separate activity we opened, so returning from it does not count as leaving the app.
        if (!privateCredentialInFlight) privateLockEpoch++
        // Remember the open tabs right away in case the system ends the app.
        browser.persistTabs()
        super.onStop()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // The phone is short of memory: tabs that are not in use go to sleep.
        if (::browser.isInitialized && level >= TRIM_MEMORY_RUNNING_LOW) {
            browser.sleepBackgroundTabs()
        }
    }

    override fun onDestroy() {
        privateUnlockCancel?.cancel()
        privateUnlockCancel = null
        privateUnlockResult = null
        privateUnlockInFlight = false
        privateCredentialInFlight = false
        if (isFinishing && clearOnExitWanted()) {
            browser.extensions.siteData.clearEverything { }
        }
        browser.destroy()
        if (::mediaPlayback.isInitialized) mediaPlayback.release()
        super.onDestroy()
    }

    companion object {
        const val ACTION_CLOSE_PRIVATE_TABS = "app.browseragent.CLOSE_PRIVATE_TABS"
        const val ACTION_WIDGET_SEARCH = "app.browseragent.action.WIDGET_SEARCH"
        const val ACTION_WIDGET_AI = "app.browseragent.action.WIDGET_AI"
        const val ACTION_WIDGET_NEW_TAB = "app.browseragent.action.WIDGET_NEW_TAB"
        const val ACTION_WIDGET_PRIVATE_TAB = "app.browseragent.action.WIDGET_PRIVATE_TAB"
        const val ACTION_WIDGET_TABS = "app.browseragent.action.WIDGET_TABS"
        const val ACTION_WIDGET_BOOKMARKS = "app.browseragent.action.WIDGET_BOOKMARKS"
        const val EXTRA_WIDGET_PROMPT = "app.browseragent.extra.WIDGET_PROMPT"
    }
}
