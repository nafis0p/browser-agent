package app.browseragent.browser

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import androidx.security.crypto.EncryptedFile
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.security.SecureRandom
import java.util.UUID

/** One saved login: the site it belongs to, the user name and the password. */
@Serializable
data class Login(
    val id: String,
    val origin: String,
    val username: String,
    val password: String,
    val title: String = "",
    val created: Long = 0L,
    val used: Long = 0L,
)

@Serializable
private data class PasswordFile(
    val logins: List<Login> = emptyList(),
    val never: List<String> = emptyList(),
)

/**
 * The password manager. Everything is kept in one file that is encrypted with a key of the Android
 * Keystore (AES-256-GCM), so it can only be read by this app on this phone. Use get() to reach the
 * one shared instance. Changes must be made on the main thread.
 */
class Passwords private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val file = File(appContext.filesDir, "passwords.enc")
    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var saveJob: Job? = null
    private val lock = Any()
    private val masterKey: MasterKey? = try {
        MasterKey.Builder(appContext).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
    } catch (e: Exception) {
        null
    }

    /** Newest first. */
    val items = mutableStateListOf<Login>()

    /** Sites for which the browser must not offer to save a password. */
    val never = mutableStateListOf<String>()

    /** False when the Keystore could not be used (then nothing is saved). */
    val available: Boolean get() = masterKey != null

    init {
        val data = readAll()
        items.addAll(data.logins.sortedByDescending { it.created })
        never.addAll(data.never)
    }

    private fun encrypted(f: File): EncryptedFile? {
        val key = masterKey ?: return null
        return EncryptedFile.Builder(appContext, f, key, EncryptedFile.FileEncryptionScheme.AES256_GCM_HKDF_4KB).build()
    }

    private fun readAll(): PasswordFile {
        if (!file.exists()) return PasswordFile()
        return try {
            val enc = encrypted(file) ?: return PasswordFile()
            enc.openFileInput().use { json.decodeFromString(PasswordFile.serializer(), it.readBytes().decodeToString()) }
        } catch (e: Exception) {
            // The file cannot be read (for example the key is gone). It is kept as a copy.
            runCatching { file.renameTo(File(appContext.filesDir, "passwords.enc.unreadable")) }
            PasswordFile()
        }
    }

    private fun save() {
        val data = PasswordFile(items.toList(), never.toList())
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(250)
            synchronized(lock) {
                runCatching {
                    val enc = encrypted(file) ?: return@runCatching
                    // The name of the file is part of what the encryption protects, so the file is
                    // written under its final name.
                    file.delete()
                    enc.openFileOutput().use { it.write(json.encodeToString(PasswordFile.serializer(), data).toByteArray()) }
                }
            }
        }
    }

    // ---------------------------------------------------------------- addresses

    /** scheme://host (and port when it is not the usual one), in lower case, without www. */
    fun originOf(url: String): String {
        val u = url.trim()
        val scheme = u.substringBefore("://", "https").lowercase()
        var host = u.substringAfter("://", u).substringBefore('/').substringBefore('?').substringBefore('#').lowercase()
        host = host.substringAfterLast('@').removePrefix("www.")
        if ((scheme == "https" && host.endsWith(":443")) || (scheme == "http" && host.endsWith(":80"))) {
            host = host.substringBeforeLast(':')
        }
        return scheme + "://" + host
    }

    /** The logins saved for the site of this address. */
    fun forOrigin(url: String): List<Login> {
        val o = originOf(url)
        return items.filter { originOf(it.origin) == o }
    }

    fun isNever(url: String): Boolean = never.contains(originOf(url))

    // ---------------------------------------------------------------- changes

    fun add(url: String, username: String, password: String, title: String = ""): Login {
        val now = System.currentTimeMillis()
        val login = Login(UUID.randomUUID().toString(), originOf(url), username.trim(), password, title.trim(), now, now)
        items.add(0, login)
        save()
        return login
    }

    fun update(id: String, url: String, username: String, password: String) {
        val i = items.indexOfFirst { it.id == id }
        if (i < 0) return
        items[i] = items[i].copy(origin = originOf(url), username = username.trim(), password = password)
        save()
    }

    /** Saves a login, or changes the password when the same user is already saved for the site. */
    fun addOrUpdate(url: String, username: String, password: String, title: String = "") {
        val same = forOrigin(url).firstOrNull { it.username == username.trim() }
        if (same != null) update(same.id, url, username, password) else add(url, username, password, title)
    }

    fun markUsed(id: String) {
        val i = items.indexOfFirst { it.id == id }
        if (i < 0) return
        items[i] = items[i].copy(used = System.currentTimeMillis())
        save()
    }

    fun remove(id: String) {
        items.removeAll { it.id == id }
        save()
    }

    fun neverFor(url: String) {
        val o = originOf(url)
        if (!never.contains(o)) never.add(o)
        save()
    }

    fun removeNever(origin: String) {
        never.remove(origin)
        save()
    }

    companion object {
        @Volatile
        private var instance: Passwords? = null

        fun get(context: Context): Passwords =
            instance ?: synchronized(this) {
                instance ?: Passwords(context.applicationContext).also { instance = it }
            }

        /** A strong random password with lower and upper case letters, digits and symbols. */
        fun generate(length: Int = 18): String {
            val lower = "abcdefghijkmnopqrstuvwxyz"
            val upper = "ABCDEFGHJKLMNPQRSTUVWXYZ"
            val digits = "23456789"
            val symbols = "!@#\$%^&*-_=+?"
            val all = lower + upper + digits + symbols
            val rnd = SecureRandom()
            val chars = ArrayList<Char>()
            for (set in listOf(lower, upper, digits, symbols)) chars.add(set[rnd.nextInt(set.length)])
            while (chars.size < length.coerceAtLeast(8)) chars.add(all[rnd.nextInt(all.length)])
            chars.shuffle(rnd)
            return chars.joinToString("")
        }
    }
}
