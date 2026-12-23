package app.browseragent.ui

import java.net.URLDecoder

/**
 * Finds the search words in the address of a results page. The words are shown in the address
 * bar instead of the long address, so they can be changed and searched again with one tap.
 *
 * Search engines add their own parameters to the address (and can change their path or country
 * host), so the words are taken from the parameter of the engine's template instead of comparing
 * the whole address with the search address.
 */
internal fun searchQueryFor(url: String, templates: List<String>): String? {
    val actual = parseSearchUrl(url) ?: return null
    for (template in templates) {
        if (!template.contains("%s")) continue
        val tpl = parseSearchUrl(template) ?: continue
        if (tpl.host != actual.host) continue
        var found: String? = null
        if (tpl.path.contains("%s")) {
            found = pathValue(actual.path, tpl.path)
            if (found == null && tpl.query.contains("%s")) {
                found = queryValue(actual.query, tpl.query)
            }
        } else {
            if (!samePath(tpl.path, actual.path)) continue
            found = when {
                tpl.query.contains("%s") -> queryValue(actual.query, tpl.query)
                tpl.fragment.contains("%s") -> fragmentValue(actual.fragment, tpl.fragment)
                else -> null
            }
        }
        if (!found.isNullOrBlank()) return found
    }
    return knownSearchQuery(actual)
}

private class SearchUrl(
    val host: String,
    val path: String,
    val query: String,
    val fragment: String,
)

private fun parseSearchUrl(raw: String): SearchUrl? {
    val s = raw.trim()
    val sep = s.indexOf("://")
    if (sep <= 0) return null
    val scheme = s.substring(0, sep).lowercase()
    if (scheme != "http" && scheme != "https") return null
    var rest = s.substring(sep + 3)
    val hash = rest.indexOf('#')
    val fragment = if (hash >= 0) rest.substring(hash + 1) else ""
    if (hash >= 0) rest = rest.substring(0, hash)
    val qmark = rest.indexOf('?')
    val query = if (qmark >= 0) rest.substring(qmark + 1) else ""
    if (qmark >= 0) rest = rest.substring(0, qmark)
    val slash = rest.indexOf('/')
    val authority = if (slash >= 0) rest.substring(0, slash) else rest
    val path = if (slash >= 0) rest.substring(slash) else "/"
    val host = hostKey(authority)
    if (host.isEmpty()) return null
    return SearchUrl(host, path, query, fragment)
}

private fun hostKey(authority: String): String {
    var h = authority.substringAfterLast('@').trim().lowercase().trimEnd('.')
    if (h.startsWith("[")) {
        val end = h.indexOf(']')
        if (end >= 0) h = h.substring(0, end + 1)
    } else {
        val colon = h.lastIndexOf(':')
        if (colon >= 0 && h.substring(colon + 1).all { it.isDigit() }) h = h.substring(0, colon)
    }
    return h.removePrefix("www.").removePrefix("m.")
}

private fun samePath(a: String, b: String): Boolean =
    a == b || a.trimEnd('/') == b.trimEnd('/')

private fun splitPairs(query: String): List<Pair<String, String>> {
    if (query.isEmpty()) return emptyList()
    return query.split('&').map { part ->
        val eq = part.indexOf('=')
        if (eq < 0) part to "" else part.substring(0, eq) to part.substring(eq + 1)
    }
}

private fun decodeQuery(s: String): String = try {
    URLDecoder.decode(s, "UTF-8")
} catch (e: Exception) {
    s
}

private fun decodePath(s: String): String = try {
    URLDecoder.decode(s.replace("+", "%2B"), "UTF-8")
} catch (e: Exception) {
    s.replace("+", "%2B")
}

private fun between(value: String, prefix: String, suffix: String): String? {
    if (value.length < prefix.length + suffix.length) return null
    if (!value.startsWith(prefix) || !value.endsWith(suffix)) return null
    return value.substring(prefix.length, value.length - suffix.length)
}

private fun queryValue(actualQuery: String, templateQuery: String): String? {
    val actualPairs = splitPairs(actualQuery).map { decodeQuery(it.first) to decodeQuery(it.second) }
    for ((rawKey, rawVal) in splitPairs(templateQuery)) {
        if (rawKey.contains("%s") || !rawVal.contains("%s")) continue
        val key = decodeQuery(rawKey)
        val start = rawVal.indexOf("%s")
        val prefix = decodeQuery(rawVal.substring(0, start))
        val suffix = decodeQuery(rawVal.substring(start + 2))
        for ((actualKey, actualValue) in actualPairs) {
            if (!actualKey.equals(key, ignoreCase = true)) continue
            val value = between(actualValue, prefix, suffix) ?: continue
            if (value.isNotBlank()) return value
        }
    }
    return null
}

private fun pathValue(actualPath: String, templatePath: String): String? {
    val start = templatePath.indexOf("%s")
    if (start < 0) return null
    val prefix = templatePath.substring(0, start)
    val suffix = templatePath.substring(start + 2)
    val raw = between(actualPath, prefix, suffix) ?: return null
    val value = decodePath(raw)
    return value.ifBlank { null }
}

private fun fragmentValue(actualFragment: String, templateFragment: String): String? {
    if (templateFragment.contains('=')) {
        return queryValue(actualFragment, templateFragment)
    }
    val start = templateFragment.indexOf("%s")
    if (start < 0) return null
    val prefix = templateFragment.substring(0, start)
    val suffix = templateFragment.substring(start + 2)
    val raw = between(actualFragment, prefix, suffix) ?: return null
    return decodeQuery(raw).ifBlank { null }
}

/** Known engines whose result address can differ from their search template. */
private fun knownSearchQuery(u: SearchUrl): String? {
    val host = u.host
    val path = u.path.lowercase().trimEnd('/')
    fun param(vararg names: String): String? {
        val pairs = splitPairs(u.query).map { decodeQuery(it.first) to decodeQuery(it.second) }
        for (name in names) {
            val hit = pairs.firstOrNull { it.first.equals(name, ignoreCase = true) && it.second.isNotBlank() }
            if (hit != null) return hit.second
        }
        return null
    }
    return when {
        Regex("(^|\\.)google\\.[a-z.]+$").containsMatchIn(host) && path == "/search" ->
            param("q")
        (host == "duckduckgo.com" || host.endsWith(".duckduckgo.com")) &&
            (path.isEmpty() || path == "/html") -> param("q")
        (host == "bing.com" || host.endsWith(".bing.com")) && path == "/search" ->
            param("q")
        host == "search.brave.com" && path == "/search" -> param("q")
        (host == "startpage.com" || host.endsWith(".startpage.com")) && path.contains("search") ->
            param("q", "query")
        (host == "ecosia.org" || host.endsWith(".ecosia.org")) && path == "/search" ->
            param("q")
        else -> null
    }
}
