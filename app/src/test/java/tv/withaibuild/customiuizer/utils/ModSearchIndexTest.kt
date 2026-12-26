package tv.withaibuild.customiuizer.utils

import org.junit.Assert.*
import org.junit.Test
import tv.withaibuild.customiuizer.SettingsPages
import tv.withaibuild.customiuizer.settings.searchIndex

class ModSearchIndexTest {
    @Test fun everyGeneratedResultHasAnActualRoute() {
        val index = searchIndex { it.toString() }
        assertTrue(index.isNotEmpty())
        val details = SettingsPages.details.associateBy { it.xml }
        for (mod in index) {
            val category = requireNotNull(SettingsPages.category(mod.category)) { mod.key }
            if (mod.pageResId != 0) {
                assertTrue(mod.key, mod.pageResId in details)
                assertFalse(mod.key, mod.pageTitle.isNullOrBlank())
            } else if (category.directory != 0 && mod.sub == null) assertEquals("pref_key_launcher_mods", mod.key)
        }
    }

    @Test fun exactTitlesComeBeforePathMatchesWithoutReorderingTies() {
        val path = ModData("path", "图标", "系统/桌面", "system", null)
        val exact = ModData("exact", "桌面", "桌面", "launcher", null)
        val partial = ModData("partial", "桌面布局", "桌面", "launcher", null)
        assertEquals(listOf(exact, path, partial), listOf(path, partial, exact).matching(searchTerms("桌面")))
    }

    @Test fun titleAndPathShareTermsWithoutMatchingKeysOrOtherPages() {
        val wifi = ModData("invisible_id", "Wi‑Fi", "系统/锁屏", "system", null)
        val other = ModData("wifi", "Wi-Fi", "网络/共享", "system", null)
        val index = listOf(wifi, other)
        assertEquals(listOf(wifi), index.matching(searchTerms("  WIFI   锁屏  ")))
        assertEquals(index, index.matching(searchTerms("wi-fi")))
        assertEquals(listOf(other), index.matching(searchTerms("共享/网络")))
        for (query in listOf("", "  ", "invisible_id", "共享 锁屏")) {
            assertTrue(query, index.matching(searchTerms(query)).isEmpty())
        }
    }
}
