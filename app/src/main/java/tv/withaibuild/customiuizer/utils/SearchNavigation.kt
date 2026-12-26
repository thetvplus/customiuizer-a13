package tv.withaibuild.customiuizer.utils

import java.util.Locale

// Treat Wi-Fi, WIFI and localized digits alike. Arabic vowel marks and tatweel are optional.
internal fun normalizeSearchText(value: String): String {
    val lower = value.lowercase(Locale.ROOT)
    val first = lower.indexOfFirst { it == '-' || it == '‑' || it == '/' || it in '\u0600'..'\u06ff' }
    if (first < 0) return lower
    return buildString(lower.length) {
        append(lower, 0, first)
        for (i in first until lower.length) {
            when (val char = lower[i]) {
                '-', '‑', 'ـ', in '\u064b'..'\u0652', '\u0670' -> continue
                '/' -> append(' ')
                'أ', 'إ', 'آ', 'ٱ' -> append('ا')
                in '٠'..'٩' -> append('0' + (char - '٠'))
                in '۰'..'۹' -> append('0' + (char - '۰'))
                else -> append(char)
            }
        }
    }
}

private val SEARCH_WHITESPACE = Regex("\\s+")

internal fun searchTerms(query: String): List<String> {
    val normalized = normalizeSearchText(query).trim()
    return if (normalized.isEmpty()) emptyList() else normalized.split(SEARCH_WHITESPACE)
}
