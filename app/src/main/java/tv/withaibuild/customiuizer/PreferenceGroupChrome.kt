package tv.withaibuild.customiuizer

import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceScreen
import tv.withaibuild.customiuizer.prefs.PreferenceCategoryEx

/**
 * Settings-app chrome only. Maps the visible Preference adapter order onto
 * Telegram-style grouped inset cards: top-level category titles sit outside the
 * card, nested categories stay inside as inner headers.
 */
internal object PreferenceGroupChrome {

    enum class Kind {
        SECTION_HEADER,
        HIDDEN_HEADER,
        INNER_HEADER,
        CARD,
    }

    data class InputRow(
        val isCategory: Boolean,
        val isTopLevel: Boolean,
        val titleVisible: Boolean,
        val supportingText: Boolean = false,
        val flatHeading: Boolean = false,
    )

    data class Chrome(
        val kind: Kind,
        val cardStart: Boolean = false,
        val cardEnd: Boolean = false,
        val dividerBelow: Boolean = false,
    )

    private val section = Chrome(Kind.SECTION_HEADER)
    private val hidden = Chrome(Kind.HIDDEN_HEADER)

    fun layout(rows: List<InputRow>, previous: List<Chrome> = emptyList()): List<Chrome> {
        if (rows.isEmpty()) return emptyList()
        val result = ArrayList<Chrome>(rows.size)
        var start = 0
        while (start < rows.size) {
            val header = rows[start].takeIf { it.isTopLevel && it.isCategory }
            if (header != null) start++
            // Empty XML headings label following siblings. A real container ends at its last child.
            val siblings = header == null || header.flatHeading
            var end = start
            while (end < rows.size) {
                val row = rows[end]
                if (row.isTopLevel && (row.isCategory || !siblings)) break
                end++
            }
            if (header != null) result.add(if (header.titleVisible && start < end) section else hidden)
            var hasOwner = false
            for (i in start until end) {
                val row = rows[i]
                if (row.isCategory) hasOwner = false
                else if (!row.supportingText) hasOwner = true
                val first = i == start
                val last = i == end - 1
                val kind = if (row.isCategory) Kind.INNER_HEADER else Kind.CARD
                val divider = !last && hasOwner && !rows[i + 1].isCategory && !rows[i + 1].supportingText
                val old = previous.getOrNull(i)
                result.add(if (old != null && old.kind == kind && old.cardStart == first &&
                    old.cardEnd == last && old.dividerBelow == divider) old
                    else Chrome(kind, first, last, divider))
            }
            start = end
        }
        return result
    }
}

internal fun preferenceGroupInputRow(
    pref: Preference,
    previous: PreferenceGroupChrome.InputRow? = null,
): PreferenceGroupChrome.InputRow {
    val category = pref is PreferenceCategory
    val topLevel = pref.parent is PreferenceScreen ||
        (pref.parent as? PreferenceCategoryEx)?.isPageContainer() == true
    val titleVisible = !category || !pref.title.isNullOrBlank() && (pref as? PreferenceCategoryEx)?.isTitleVisible() != false
    val supporting = isSupportingPreference(pref)
    val flat = pref is PreferenceCategory && pref.preferenceCount == 0
    if (previous != null && previous.isCategory == category && previous.isTopLevel == topLevel &&
        previous.titleVisible == titleVisible && previous.supportingText == supporting && previous.flatHeading == flat) return previous
    return PreferenceGroupChrome.InputRow(
        isCategory = category,
        isTopLevel = topLevel,
        titleVisible = titleVisible,
        supportingText = supporting,
        flatHeading = flat,
    )
}

internal fun isSupportingPreference(pref: Preference): Boolean =
    pref !is PreferenceCategory && !pref.isSelectable && pref.title.isNullOrEmpty() && !pref.summary.isNullOrEmpty()
