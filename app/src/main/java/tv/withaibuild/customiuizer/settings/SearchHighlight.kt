package tv.withaibuild.customiuizer.settings

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import tv.withaibuild.customiuizer.utils.normalizeSearchText

/** Most matches use the original indices. Lowercase İ can expand even if a dash cancels the change in length. */
internal fun highlightSearchText(text: String, terms: List<String>, color: Color): AnnotatedString {
    val normalized = normalizeSearchText(text)
    val offsets = if (text.length == normalized.length && 'İ' !in text) null else {
        var cursor = 0
        IntArray(normalized.length).also { map ->
            text.forEachIndexed { index, char ->
                repeat(normalizeSearchText(char.toString()).length) { map[cursor++] = index }
            }
        }
    }
    val style = SpanStyle(color = color, fontWeight = FontWeight.SemiBold)
    return buildAnnotatedString {
        append(text)
        for (term in terms) {
            if (term.isEmpty()) continue
            var start = normalized.indexOf(term)
            while (start >= 0) {
                val last = start + term.length - 1
                addStyle(style, offsets?.get(start) ?: start, (offsets?.get(last) ?: last) + 1)
                start = normalized.indexOf(term, start + 1)
            }
        }
    }
}
