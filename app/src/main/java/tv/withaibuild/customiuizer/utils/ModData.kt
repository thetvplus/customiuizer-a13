package tv.withaibuild.customiuizer.utils

import java.util.Locale

internal class ModData(
    val key: String,
    val title: String,
    val breadcrumbs: String,
    val category: String,
    val sub: String?,
    val pageResId: Int = 0,
    val pageTitle: String? = null,
    keywords: String = "",
) {
    private val titleSearchKey = title.lowercase(Locale.ROOT)
    val searchText = normalizeSearchText(if (keywords.isEmpty()) "$title $breadcrumbs" else "$title $breadcrumbs $keywords")
    private val breadcrumbsSortKey = breadcrumbs.lowercase(Locale.ROOT)

    companion object {
        val displayOrder = compareBy<ModData> { it.breadcrumbsSortKey }.thenBy { it.titleSearchKey }
    }
}

internal fun List<ModData>.matching(terms: List<String>): List<ModData> {
    if (terms.isEmpty()) return emptyList()
    if (terms.singleOrNull() == Helpers.NEW_MODS_SEARCH_QUERY) return filter { it.key in Helpers.newMods }
    return filter { mod -> terms.all { it in mod.searchText } }
}
