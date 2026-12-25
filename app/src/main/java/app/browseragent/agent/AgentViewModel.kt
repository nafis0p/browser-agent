package app.browseragent.agent

import android.app.Application
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.browseragent.browser.BrowserController
import app.browseragent.data.AppPrefs
import app.browseragent.data.Chat
import app.browseragent.data.ChatEntry
import app.browseragent.data.ChatStore
import app.browseragent.data.HistoryStore
import app.browseragent.data.ModelAlias
import app.browseragent.data.Provider
import app.browseragent.data.Shortcut
import app.browseragent.data.Store
import app.browseragent.llm.LlmRouter
import app.browseragent.llm.Thinking
import app.browseragent.mcp.McpHub
import app.browseragent.mcp.McpTool
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.UUID
import java.util.concurrent.TimeUnit

class AgentViewModel(app: Application) : AndroidViewModel(app), AgentUi {
    val store = Store(app)
    val history = HistoryStore(app)
    val chats = ChatStore(app)

    /** Interface and privacy preferences (one shared instance for the whole app). */
    val prefs = AppPrefs(app)

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .build()
    private val router = LlmRouter(store, http)
    private val hub = McpHub(http)

    private var browser: BrowserController? = null
    private var agent: Agent? = null
    private var orchestrator: Orchestrator? = null
    private var job: Job? = null
    private var pending: CompletableDeferred<Boolean>? = null

    // The last thing the executor said (the team's checker reads it).
    private var lastAssistant = ""

    // The chat that is currently open (saved automatically, unless it is a private-tab chat).
    private var chatId = UUID.randomUUID().toString()
    private var chatCreated = System.currentTimeMillis()
    private var pendingContext: String? = null
    private var chatPrivate = false

    // Identifies the current run/chat so a stopped run cannot add entries to a newly opened chat.
    private var runGen = 0

    val entries = mutableStateListOf<LogEntry>()

    var running by mutableStateOf(false)
        private set

    /** The reply that is currently arriving from the provider (not yet saved to entries). */
    var streaming by mutableStateOf(false)
        private set

    var streamingText by mutableStateOf("")
        private set

    var streamingReasoning by mutableStateOf("")
        private set

    private val mainHandler = Handler(Looper.getMainLooper())

    /** True while the agent is paused between two steps. */
    var paused by mutableStateOf(false)
        private set

    var pendingConfirm by mutableStateOf<String?>(null)
        private set

    /** Saved AI providers, observable so the AI screens update right after Save. */
    var providers by mutableStateOf(store.providers)
        private set

    var aliases by mutableStateOf(store.aliases)
        private set

    var activeAlias by mutableStateOf(store.activeAlias)
        private set

    /** True when at least one route of the active model can think. */
    val deepThinkSupported: Boolean
        get() = Thinking.supportsAlias(providers, aliases, activeAlias)

    /** True when DeepThink is switched on and the active model supports it. */
    val deepThinkOn: Boolean
        get() = prefs.deepThink && deepThinkSupported

    /** True once a provider with a key and a matching model route have been saved. */
    val aiConfigured: Boolean
        get() {
            val usable = providers.filter {
                it.name.isNotBlank() && it.baseUrl.isNotBlank() && it.apiKey.isNotBlank()
            }
            if (usable.isEmpty() || aliases.isEmpty()) return false
            return aliases.any { a ->
                a.routes.any { r ->
                    usable.any { p -> p.name.equals(r.provider, ignoreCase = true) }
                }
            }
        }

    var mcpStatus by mutableStateOf("")
        private set

    /** Tools discovered by the last connection test, per server id. */
    var mcpTools by mutableStateOf<Map<String, List<McpTool>>>(emptyMap())
        private set

    // Appearance and browser settings (observable so the UI updates at once).
    // The functions that change them are named with the prefixes choose or save on purpose: a
    // function called setAccent would clash with the generated setter of the property.
    var themeMode by mutableStateOf(store.themeMode)
        private set

    var accent by mutableStateOf(store.accent)
        private set

    var searchEngine by mutableStateOf(store.searchEngine)
        private set

    var shortcuts by mutableStateOf(store.shortcuts)
        private set

    fun attach(b: BrowserController) {
        if (browser !== b) {
            browser = b
            b.searchTemplate = store.searchTemplate()
            b.onPageLoaded = { url, title -> history.record(url, title) }
            val a = Agent(router, b, hub, store, this, prefs)
            agent = a
            orchestrator = Orchestrator(
                router,
                b,
                store,
                this,
                { lastAssistant },
                { lastAssistant = "" },
                prefs,
                pauseGate = { a.awaitPauseGate() },
            )
        }
    }

    override fun log(kind: Kind, text: String) {
        if (kind == Kind.ASSISTANT) lastAssistant = text
        entries.add(LogEntry(kind, text))
    }

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else mainHandler.post { block() }
    }

    override fun streamStart() = onMain {
        mainHandler.removeCallbacksAndMessages(null)
        streaming = true
        streamingText = ""
        streamingReasoning = ""
    }

    override fun streamDelta(kind: Kind, text: String) {
        if (text.isEmpty()) return
        onMain {
            if (!streaming) return@onMain
            if (kind == Kind.REASONING) {
                streamingReasoning += text
            } else {
                streamingText += text
            }
        }
    }

    override fun streamEnd() = onMain {
        mainHandler.removeCallbacksAndMessages(null)
        streaming = false
        streamingText = ""
        streamingReasoning = ""
    }

    override suspend fun confirm(message: String): Boolean {
        val d = CompletableDeferred<Boolean>()
        pending = d
        pendingConfirm = message
        val answer = d.await()
        pendingConfirm = null
        return answer
    }

    fun answerConfirm(ok: Boolean) {
        pending?.complete(ok)
    }

    // ---------------------------------------------------------------- chats

    private fun inPrivateTab(): Boolean = browser?.current?.isPrivate == true

    private fun persistChat() {
        if (chatPrivate) return
        val first = entries.firstOrNull { it.kind == Kind.USER } ?: return
        chats.upsert(
            Chat(
                id = chatId,
                title = first.text.trim().take(48),
                created = chatCreated,
                updated = System.currentTimeMillis(),
                entries = entries.takeLast(400).map { ChatEntry(it.kind.name, it.text) },
            ),
        )
    }

    /** A short transcript so a continued chat keeps some memory of what was said. */
    private fun transcriptOf(list: List<LogEntry>): String =
        list
            .filter { it.kind == Kind.USER || it.kind == Kind.ASSISTANT }
            .takeLast(12)
            .joinToString("\n") {
                (if (it.kind == Kind.USER) "User: " else "Assistant: ") + it.text.take(500)
            }

    private fun startFreshChat(privateTab: Boolean = inPrivateTab()) {
        runGen++
        agent?.reset()
        entries.clear()
        streaming = false
        streamingText = ""
        streamingReasoning = ""
        VideoHub.clear()
        PdfHub.clear()
        chatId = UUID.randomUUID().toString()
        chatCreated = System.currentTimeMillis()
        pendingContext = null
        chatPrivate = privateTab
    }

    /**
     * Keeps the chat of a private tab separate from normal chats: switching between a private
     * and a normal tab starts a fresh chat in the right mode. A private chat is kept in memory
     * only and is never written to the saved chat history.
     */
    fun syncChatContext(privateTab: Boolean) {
        if (privateTab == chatPrivate || running) return
        if (!chatPrivate) persistChat()
        startFreshChat(privateTab)
    }

    /**
     * Sends a message to the AI. hiddenNote is added for the AI only (it is not shown in the chat).
     */
    fun send(goal: String, hiddenNote: String? = null) {
        val a = agent ?: return
        if (running) return
        if (!prefs.agentEnabled) {
            entries.add(LogEntry(Kind.INFO, "The AI assistant is turned off (Settings > AI settings > Behaviour & privacy)."))
            return
        }
        val privateTab = inPrivateTab()
        if (privateTab && !prefs.aiInPrivate) {
            entries.add(LogEntry(Kind.INFO, "The AI is turned off in private tabs (Settings > AI settings > Behaviour & privacy)."))
            return
        }
        if (privateTab != chatPrivate) {
            if (!chatPrivate) persistChat()
            startFreshChat(privateTab)
        }
        val gen = ++runGen
        running = true
        entries.add(LogEntry(Kind.USER, goal))
        persistChat()
        val ctx = pendingContext
        pendingContext = null
        val note = if (hiddenNote == null) "" else "\n\n" + hiddenNote
        val full = if (ctx == null) {
            goal + note
        } else {
            "[Earlier in this conversation]\n" + ctx + "\n\n[New message]\n" + goal + note
        }
        val team = orchestrator
        job = viewModelScope.launch {
            try {
                if (store.teamMode == "team" && team != null) team.run(a, full) else a.run(full)
            } catch (e: CancellationException) {
                if (gen == runGen) entries.add(LogEntry(Kind.INFO, "Stopped."))
                throw e
            } catch (e: Exception) {
                if (gen == runGen) entries.add(LogEntry(Kind.ERROR, e.message ?: e.toString()))
            } finally {
                running = false
                streaming = false
                streamingText = ""
                streamingReasoning = ""
                paused = false
                a.pauseRun(false)
                pending?.complete(false)
                pendingConfirm = null
                store.aliasOverride = null
                if (gen == runGen) {
                    persistChat()
                    // If the user switched between a normal and a private tab while the AI ran, move
                    // to a fresh chat of that kind (a private chat is never saved).
                    val nowPrivate = inPrivateTab()
                    if (nowPrivate != chatPrivate) syncChatContext(nowPrivate)
                }
            }
        }
    }

    fun stop() {
        // Hide the live reply at once; the cancelled request also gets its OkHttp call cancelled
        // in LlmRouter so it cannot keep streaming in the background.
        mainHandler.removeCallbacksAndMessages(null)
        streaming = false
        streamingText = ""
        streamingReasoning = ""
        job?.cancel()
    }

    fun pause() {
        paused = true
        agent?.pauseRun(true)
    }

    fun resume() {
        paused = false
        agent?.pauseRun(false)
    }

    // ---------------------------------------------------------------- retry and edit

    /**
     * Forgets everything from the message at this position on. The AI keeps a short memory of
     * what came before it.
     */
    private fun rewindTo(index: Int) {
        val before = entries.take(index)
        pendingContext = transcriptOf(before).ifBlank { null }
        agent?.reset()
        while (entries.size > index) entries.removeAt(entries.size - 1)
    }

    /** Throws away the last answer and asks the AI again with the same message. */
    fun retryLast() {
        if (running) return
        val u = entries.indexOfLast { it.kind == Kind.USER }
        if (u < 0) return
        val goal = entries[u].text
        rewindTo(u)
        send(
            goal,
            "[Retry] Your previous answer to this request was discarded. The page may already show part " +
                "of what you did: check it first, then give a better answer.",
        )
    }

    /** Replaces one of your messages and asks again; everything after it is discarded. */
    fun editAndResend(index: Int, text: String) {
        if (running || text.isBlank()) return
        if (index !in entries.indices || entries[index].kind != Kind.USER) return
        rewindTo(index)
        send(text.trim())
    }

    /** Replaces the text of a message without asking again (used for the AI's own replies). */
    fun editText(index: Int, text: String) {
        if (running || index !in entries.indices) return
        entries[index] = LogEntry(entries[index].kind, text)
        pendingContext = transcriptOf(entries.toList()).ifBlank { null }
        agent?.reset()
        persistChat()
    }

    fun newChat() {
        stop()
        persistChat()
        startFreshChat(inPrivateTab())
    }

    fun openChat(c: Chat) {
        stop()
        runGen++
        persistChat()
        streaming = false
        streamingText = ""
        streamingReasoning = ""
        entries.clear()
        for (e in c.entries) {
            val k = runCatching { Kind.valueOf(e.kind) }.getOrNull() ?: continue
            entries.add(LogEntry(k, e.text))
        }
        chatId = c.id
        chatCreated = c.created
        chatPrivate = inPrivateTab()
        agent?.reset()
        VideoHub.clear()
        PdfHub.clear()
        pendingContext = transcriptOf(entries.toList()).ifBlank { null }
    }

    fun deleteChat(id: String) {
        chats.delete(id)
        if (id == chatId) {
            stop()
            startFreshChat(inPrivateTab())
        }
    }

    // ---------------------------------------------------------------- settings

    fun setActive(name: String?) {
        activeAlias = name
        store.activeAlias = name
    }

    fun toggleDeepThink() {
        if (!deepThinkSupported) return
        prefs.chooseDeepThink(!prefs.deepThink)
    }

    fun saveSettings(providers: List<Provider>, newAliases: List<ModelAlias>) {
        store.providers = providers
        store.aliases = newAliases
        this.providers = providers
        aliases = newAliases
        if (newAliases.none { it.name == activeAlias }) setActive(newAliases.firstOrNull()?.name)
    }

    fun chooseTheme(mode: String) {
        themeMode = mode
        store.themeMode = mode
    }

    fun chooseAccent(key: String) {
        accent = key
        store.accent = key
    }

    fun chooseSearch(key: String, customUrl: String) {
        searchEngine = key
        store.searchEngine = key
        store.customSearchUrl = customUrl
        browser?.searchTemplate = store.searchTemplate()
    }

    fun saveShortcuts(list: List<Shortcut>) {
        shortcuts = list
        store.shortcuts = list
    }

    fun testMcp() {
        viewModelScope.launch {
            mcpStatus = "Connecting..."
            val lines = ArrayList<String>()
            val servers = store.mcpServers.filter { it.enabled }
            val entries = hub.load(servers, verbose = true) { lines.add(it) }
            val byServer = entries.groupBy { it.serverId }
            mcpTools = servers.associate { s -> s.id to (byServer[s.id]?.map { it.tool } ?: emptyList()) }
            mcpStatus = if (lines.isEmpty()) "No enabled servers." else lines.joinToString("\n")
        }
    }
}
