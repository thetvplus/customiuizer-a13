package tv.withaibuild.customiuizer

import org.junit.Assert.*
import org.junit.Test
import tv.withaibuild.customiuizer.utils.AppData
import tv.withaibuild.customiuizer.utils.searchTerms

class SubFragmentWithSearchFilterTest {
    private fun row(label: String, activity: String = "", pkg: String = "example") = AppSelectionRow(
        AppData(label, pkg, activity, true, pkg == "org.reader.News")
    )

    @Test fun emptyQueryReusesTheSnapshotAndSearchUsesPreparedRootLocaleKeys() {
        val rows = listOf(row("IMEI"), row("蓝牙"), row("Other"))
        assertSame(rows, filterAppSelectionRows(rows, searchTerms(""), false))
        assertEquals(listOf(rows[0]), filterAppSelectionRows(rows, searchTerms("imei"), false))
        assertEquals(listOf(rows[1]), filterAppSelectionRows(rows, searchTerms("蓝"), false))
        assertTrue(filterAppSelectionRows(rows, searchTerms("absent"), false).isEmpty())
        assertEquals(3, rows.size)
    }

    @Test fun localizedTermsMustMatchOneAppOrOneActivity() {
        val rows = listOf(
            row("Wi‑Fi 12", "demo.QuickScan", "org.reader.News"),
            row("Wi-Fi 12", "demo.Settings", "org.other"),
            row("إِعدادات ٣", "demo.Other", "org.reader.News"),
        )
        assertEquals(rows.take(1), filterAppSelectionRows(rows, searchTerms("READER wifi ١٢"), false))
        assertEquals(rows.take(1), filterAppSelectionRows(rows, searchTerms("Wi-Fi/scan ۱۲"), true))
        assertEquals(rows.takeLast(1), filterAppSelectionRows(rows, searchTerms("3 اعدادات"), false))
        assertTrue(filterAppSelectionRows(rows, searchTerms("wifi ٣"), false).isEmpty())
    }

    @Test fun packageSearchDisambiguatesLabelsAndRespectsAppType() {
        val rows = listOf(row("News", pkg = "org.reader.News"), row("News", pkg = "com.example.news"))
        assertEquals(rows.take(1), filterAppSelectionRows(rows, searchTerms("reader.news"), false, AppTypeFilter.SYSTEM))
        assertTrue(filterAppSelectionRows(rows, searchTerms("reader.news"), false, AppTypeFilter.THIRD_PARTY).isEmpty())
        assertEquals(rows, filterAppSelectionRows(rows, searchTerms("news"), false))
    }
    @Test fun activitySearchAlsoMatchesClassAndSyntheticDefaultSurvivesEveryQuery() {
        val rows = listOf(row("Default", pkg = ""), row("App", "example.Scanner"), row("Else"))
        assertEquals(listOf(rows[0]), filterAppSelectionRows(rows, searchTerms("scanner"), false))
        assertEquals(rows.take(2), filterAppSelectionRows(rows, searchTerms("scanner"), true))
        assertEquals(listOf(rows[0]), filterAppSelectionRows(rows, searchTerms("missing"), true))
    }
}
