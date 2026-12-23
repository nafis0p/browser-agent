package app.browseragent.browser

import java.net.URLEncoder

private val URL_WITH_SCHEME = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://.*")
private val URL_PARTS = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*)://([^/?#]*)(.*)$")

/**
 * Turns what was typed in the address bar into an address to open (or a search address).
 *
 * Local addresses (localhost, 127.0.0.1, 0.0.0.0 and the private network ranges) open over http
 * when no scheme was typed, since local servers rarely have a certificate. The unspecified host
 * 0.0.0.0 is changed to 127.0.0.1 because Firefox blocks connections to 0.0.0.0; on a phone (and
 * with adb reverse) it means the phone itself, which is 127.0.0.1.
 */
internal fun normalizeAddress(raw: String, searchTemplate: String): String {
    val t = raw.trim()
    if (t.isEmpty()) return "about:blank"
    if (URL_WITH_SCHEME.matches(t)) return fixLoopbackHost(t)
    if (t.startsWith("about:")) return t
    if (t.contains(' ') || t.contains('\n') || t.contains('\t')) {
        return searchTemplate.replace("%s", URLEncoder.encode(t, "UTF-8"))
    }
    val host = hostOf(t)
    if (host != null) {
        if (isLocalHost(host)) return fixLoopbackHost("http://" + t)
        if (host.startsWith("[")) return fixLoopbackHost("https://" + t)
    }
    if (t.contains('.')) return fixLoopbackHost("https://" + t)
    return searchTemplate.replace("%s", URLEncoder.encode(t, "UTF-8"))
}

/** The host part of address text without a scheme (null when the text is not an address). */
private fun hostOf(text: String): String? {
    val end = text.indexOfFirst { it == '/' || it == '?' || it == '#' }
        .let { if (it < 0) text.length else it }
    val authority = text.substring(0, end)
    if (authority.isEmpty() || authority.contains(' ')) return null
    val hostPort = authority.substringAfterLast('@')
    val parts = splitHostPort(hostPort) ?: return null
    val host = parts.first
    if (host.isEmpty()) return null
    return host
}

/** Splits host and optional port; the port keeps its leading colon, or is null. */
private fun splitHostPort(text: String): Pair<String, String?>? {
    if (text.startsWith("[")) {
        val end = text.indexOf(']')
        if (end < 0) return null
        val host = text.substring(0, end + 1)
        val rest = text.substring(end + 1)
        if (rest.isEmpty()) return host to null
        if (!rest.startsWith(":")) return null
        val port = rest.substring(1)
        if (port.isEmpty() || !port.all { it.isDigit() }) return null
        return host to ":" + port
    }
    val colon = text.lastIndexOf(':')
    if (colon >= 0) {
        val host = text.substring(0, colon)
        val port = text.substring(colon + 1)
        if (host.isEmpty() || port.isEmpty() || !port.all { it.isDigit() }) return null
        return host to ":" + port
    }
    if (text.isEmpty()) return null
    return text to null
}

private fun isLocalHost(rawHost: String): Boolean {
    var h = rawHost.lowercase().trimEnd('.')
    if (h.startsWith("[") && h.endsWith("]")) {
        val ip = h.substring(1, h.length - 1)
        return ip == "::" || ip == "::1" || ip == "0:0:0:0:0:0:0:0" ||
            ip == "0:0:0:0:0:0:0:1" || ip == "::ffff:0.0.0.0" ||
            ip.startsWith("fe80:") || ip.startsWith("fc") || ip.startsWith("fd")
    }
    if (h == "localhost" || h.endsWith(".localhost")) return true
    if (h == "0.0.0.0") return true
    val ip = parseIpv4(h) ?: return false
    val a = ip[0]
    val b = ip[1]
    return a == 127 || a == 10 || (a == 192 && b == 168) ||
        (a == 172 && b in 16..31) || (a == 169 && b == 254)
}

private fun parseIpv4(host: String): IntArray? {
    val parts = host.split('.')
    if (parts.size != 4) return null
    val out = IntArray(4)
    for (i in 0..3) {
        val p = parts[i]
        if (p.isEmpty() || p.length > 3 || !p.all { it.isDigit() }) return null
        val n = p.toIntOrNull() ?: return null
        if (n !in 0..255) return null
        out[i] = n
    }
    return out
}

/** Firefox refuses the unspecified host 0.0.0.0; for a direct visit it means this device. */
private fun fixLoopbackHost(url: String): String {
    val m = URL_PARTS.matchEntire(url) ?: return url
    val scheme = m.groupValues[1]
    if (!scheme.equals("http", true) && !scheme.equals("https", true)) return url
    val authority = m.groupValues[2]
    val rest = m.groupValues[3]
    val at = authority.lastIndexOf('@')
    val userInfo = if (at >= 0) authority.substring(0, at + 1) else ""
    val hostPort = if (at >= 0) authority.substring(at + 1) else authority
    val parts = splitHostPort(hostPort) ?: return url
    val host = parts.first
    val port = parts.second ?: ""
    val lower = host.lowercase()
    val fixed = when {
        lower == "0.0.0.0" -> "127.0.0.1"
        lower == "::" || lower == "0:0:0:0:0:0:0:0" -> "[::1]"
        lower == "[::]" || lower == "[0:0:0:0:0:0:0:0]" -> "[::1]"
        lower == "[::ffff:0.0.0.0]" -> "[::1]"
        else -> return url
    }
    return scheme + "://" + userInfo + fixed + port + rest
}
