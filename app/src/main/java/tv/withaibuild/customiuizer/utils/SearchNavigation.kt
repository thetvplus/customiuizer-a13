package tv.withaibuild.customiuizer.utils

import java.util.Locale

// Wi-Fi/WIFI and path separators should not make an otherwise exact word disappear.
internal fun normalizeSearchText(value: String): String = value.lowercase(Locale.ROOT)
    .replace("-", "").replace("‑", "").replace('/', ' ')

private val SEARCH_WHITESPACE = Regex("\\s+")

internal fun searchTerms(query: String): List<String> {
    val normalized = normalizeSearchText(query).trim()
    return if (normalized.isEmpty()) emptyList() else normalized.split(SEARCH_WHITESPACE)
}
