package app.browseragent.data

import android.content.Context
import android.util.Base64
import app.browseragent.browser.Bookmarks
import app.browseragent.browser.Login
import app.browseragent.browser.Passwords
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** A backup that cannot be made or read. The message is meant to be shown to the user. */
class BackupException(message: String) : Exception(message)

@Serializable
private data class BackupAi(
    val providers: List<Provider> = emptyList(),
    val aliases: List<ModelAlias> = emptyList(),
    val mcp: List<McpServer> = emptyList(),
    val vault: Map<String, String> = emptyMap(),
    val systemPrompt: String? = null,
    val activeAlias: String? = null,
    val teamMode: String = "single",
    val maxFixRounds: Int = 1,
    val plannerAlias: String = "",
    val executorAlias: String = "",
    val checkerAlias: String = "",
    val plannerPrompt: String? = null,
    val executorPrompt: String? = null,
    val checkerPrompt: String? = null,
)

@Serializable
private data class BackupBrowser(
    val homepage: String = "",
    val searchEngine: String = "duckduckgo",
    val customSearchUrl: String = "",
    val themeMode: String = "system",
    val accent: String = "orange",
    val shortcuts: List<Shortcut> = emptyList(),
)

@Serializable
private data class BackupFolder(val name: String)

@Serializable
private data class BackupBookmark(val title: String, val url: String, val folder: String = "")

@Serializable
private data class BackupData(
    val version: Int = 1,
    val created: Long = 0L,
    val ai: BackupAi,
    val browser: BackupBrowser,
    val prefs: JsonObject = JsonObject(emptyMap()),
    val bookmarks: List<BackupBookmark> = emptyList(),
    val folders: List<BackupFolder> = emptyList(),
    val passwords: List<Login> = emptyList(),
)

@Serializable
private data class Envelope(
    val app: String = "browser-agent-backup",
    val format: Int = 1,
    val salt: String,
    val iv: String,
    val data: String,
)

/** What a restore put back (for the message to the user). */
class RestoreSummary(
    val providers: Int,
    val models: Int,
    val mcpServers: Int,
    val bookmarks: Int,
    val passwords: Int,
)

/**
 * A backup of everything that would be lost when the app is uninstalled (for example when a test
 * build is replaced by a release that is signed with another key): the AI providers with their keys,
 * the models, MCP servers, personal data, instructions, the browser settings, bookmarks and, if
 * wished, the saved passwords. It is one file, always encrypted with a passphrase of the user
 * (AES-256-GCM, with a key made from the passphrase by PBKDF2 with 200 000 rounds), so it is safe
 * to keep in a cloud drive. Without the passphrase it cannot be opened.
 */
object Backup {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    // Settings that only make sense on the phone and moment they were made on.
    private val skipPrefs = setOf("gecko_perms_reset_1", "dl_notif_asked", "dl_tree", "dl_tree_name")

    private const val ROUNDS = 200_000

    private fun keyFrom(passphrase: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, ROUNDS, 256)
        val factory = SecretKeyFactory.getInstance("PBKDF2withHmacSHA256")
        return SecretKeySpec(factory.generateSecret(spec).encoded, "AES")
    }

    private fun b64(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)

    private fun unb64(text: String): ByteArray = Base64.decode(text, Base64.NO_WRAP)

    /** Makes the backup file (its bytes). This takes a second or two: call it off the main thread. */
    fun create(context: Context, store: Store, includePasswords: Boolean, passphrase: String): ByteArray {
        val sp = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
        val prefs = buildJsonObject {
            for ((k, v) in sp.all) {
                if (k in skipPrefs) continue
                when (v) {
                    is Boolean -> put(k, v)
                    is Int -> put(k, v)
                    is Long -> put(k, v)
                    is Float -> put(k, v)
                    is String -> put(k, v)
                    else -> {}
                }
            }
        }
        val markStore = Bookmarks.get(context)
        val folderNames = markStore.folders.associate { it.id to it.name }
        val marks = markStore.items.map {
            BackupBookmark(it.title, it.url, it.folderId?.let { id -> folderNames[id] } ?: "")
        }
        val folderList = markStore.folders.map { BackupFolder(it.name) }
        val logins = if (includePasswords) Passwords.get(context).items.toList() else emptyList()

        val data = BackupData(
            created = System.currentTimeMillis(),
            ai = BackupAi(
                providers = store.providers,
                aliases = store.aliases,
                mcp = store.mcpServers,
                vault = store.vault,
                systemPrompt = store.systemPrompt,
                activeAlias = store.activeAlias,
                teamMode = store.teamMode,
                maxFixRounds = store.maxFixRounds,
                plannerAlias = store.plannerAlias,
                executorAlias = store.executorAlias,
                checkerAlias = store.checkerAlias,
                plannerPrompt = store.plannerPrompt,
                executorPrompt = store.executorPrompt,
                checkerPrompt = store.checkerPrompt,
            ),
            browser = BackupBrowser(
                homepage = store.homepage,
                searchEngine = store.searchEngine,
                customSearchUrl = store.customSearchUrl,
                themeMode = store.themeMode,
                accent = store.accent,
                shortcuts = store.shortcuts,
            ),
            prefs = prefs,
            bookmarks = marks,
            folders = folderList,
            passwords = logins,
        )

        val random = SecureRandom()
        val salt = ByteArray(16).also { random.nextBytes(it) }
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, keyFrom(passphrase, salt), GCMParameterSpec(128, iv))
        val sealed = cipher.doFinal(json.encodeToString(BackupData.serializer(), data).toByteArray(Charsets.UTF_8))
        val envelope = Envelope(salt = b64(salt), iv = b64(iv), data = b64(sealed))
        return json.encodeToString(Envelope.serializer(), envelope).toByteArray(Charsets.UTF_8)
    }

    /**
     * Reads a backup file and puts everything back: the AI data, the settings and the shortcuts
     * replace the current ones; bookmarks and passwords that are not there yet are added. Call it off
     * the main thread. The app has to be restarted afterwards for the screens to show the new settings.
     */
    fun restore(context: Context, store: Store, bytes: ByteArray, passphrase: String): RestoreSummary {
        val envelope = try {
            json.decodeFromString(Envelope.serializer(), bytes.toString(Charsets.UTF_8))
        } catch (e: Exception) {
            throw BackupException("This is not a Browser Agent backup file.")
        }
        if (envelope.app != "browser-agent-backup") throw BackupException("This is not a Browser Agent backup file.")
        if (envelope.format > 1) throw BackupException("This backup was made by a newer version of the app. Update the app first.")

        val plain = try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                keyFrom(passphrase, unb64(envelope.salt)),
                GCMParameterSpec(128, unb64(envelope.iv)),
            )
            cipher.doFinal(unb64(envelope.data))
        } catch (e: GeneralSecurityException) {
            throw BackupException("Wrong passphrase, or the file is damaged.")
        } catch (e: IllegalArgumentException) {
            throw BackupException("The file is damaged.")
        }
        val data = try {
            json.decodeFromString(BackupData.serializer(), plain.toString(Charsets.UTF_8))
        } catch (e: Exception) {
            throw BackupException("The backup could not be read.")
        }

        // AI data
        store.providers = data.ai.providers
        store.aliases = data.ai.aliases
        store.mcpServers = data.ai.mcp
        store.vault = data.ai.vault
        store.systemPrompt = data.ai.systemPrompt
        store.activeAlias = data.ai.activeAlias
        store.teamMode = data.ai.teamMode
        store.maxFixRounds = data.ai.maxFixRounds
        store.plannerAlias = data.ai.plannerAlias
        store.executorAlias = data.ai.executorAlias
        store.checkerAlias = data.ai.checkerAlias
        store.plannerPrompt = data.ai.plannerPrompt
        store.executorPrompt = data.ai.executorPrompt
        store.checkerPrompt = data.ai.checkerPrompt

        // Browser settings
        store.homepage = data.browser.homepage
        store.searchEngine = data.browser.searchEngine
        store.customSearchUrl = data.browser.customSearchUrl
        store.themeMode = data.browser.themeMode
        store.accent = data.browser.accent
        store.shortcuts = data.browser.shortcuts

        val editor = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE).edit()
        for ((k, el) in data.prefs) {
            if (k in skipPrefs) continue
            val p = el as? JsonPrimitive ?: continue
            when {
                p.isString -> editor.putString(k, p.content)
                p.booleanOrNull != null -> editor.putBoolean(k, p.booleanOrNull!!)
                p.intOrNull != null -> editor.putInt(k, p.intOrNull!!)
                p.longOrNull != null -> editor.putLong(k, p.longOrNull!!)
                p.floatOrNull != null -> editor.putFloat(k, p.floatOrNull!!)
            }
        }
        editor.apply()

        // Bookmarks (with their folders) and passwords are added to what is there.
        val marks = Bookmarks.get(context)
        val foldersByName = marks.folders.associateBy { it.name.lowercase() }.toMutableMap()
        fun folderFor(name: String?): String? {
            val wanted = name?.trim().orEmpty()
            if (wanted.isEmpty()) return null
            val key = wanted.lowercase()
            foldersByName[key]?.let { return it.id }
            val made = marks.addFolder(wanted) ?: return null
            foldersByName[key] = made
            return made.id
        }
        for (f in data.folders) folderFor(f.name)
        var addedMarks = 0
        for (b in data.bookmarks) {
            val folderId = folderFor(b.folder)
            val existing = marks.find(b.url)
            if (existing == null) {
                marks.add(b.title, b.url, folderId)
                addedMarks++
            } else if (existing.folderId == null && folderId != null) {
                marks.move(existing.id, folderId)
            }
        }
        val vault = Passwords.get(context)
        var addedLogins = 0
        if (vault.available) {
            for (l in data.passwords) {
                vault.addOrUpdate(l.origin, l.username, l.password, l.title)
                addedLogins++
            }
        }

        return RestoreSummary(
            providers = data.ai.providers.size,
            models = data.ai.aliases.size,
            mcpServers = data.ai.mcp.size,
            bookmarks = addedMarks,
            passwords = addedLogins,
        )
    }
}
