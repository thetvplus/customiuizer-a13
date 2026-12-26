package tv.withaibuild.customiuizer.subs

import org.junit.Assert.*
import org.junit.Test
import tv.withaibuild.customiuizer.utils.AppData
import tv.withaibuild.customiuizer.utils.selectedAppsFirst

class AppSelectorTest {
    private val primary = AppData("App", "pkg", "-", true, false)
    private val dual = primary.copy(user = 999)

    @Test fun removingLegacyPrimarySelectionLeavesTheDualInstallationAlone() {
        val selected = mutableSetOf("pkg", "pkg|0", "pkg|999")
        assertFalse(primary.changeChoice(selected, null, true))
        assertEquals(setOf("pkg|999"), selected)
        assertTrue(primary.changeChoice(selected, null, true))
        assertEquals(setOf("pkg|0", "pkg|999"), selected)
        assertTrue(dual.isChosen(selected))
        assertFalse(dual.isChosen(setOf("pkg")))
    }

    @Test fun allowAndBlockAreMutuallyExclusiveAndCanBeCleared() {
        val selected = mutableSetOf<String>()
        val blocked = mutableSetOf<String>()
        primary.changeChoice(selected, blocked, false)
        assertEquals(setOf("pkg"), selected)
        primary.changeChoice(selected, blocked, false)
        assertTrue(selected.isEmpty())
        assertEquals(setOf("pkg"), blocked)
        primary.changeChoice(selected, blocked, false)
        assertTrue(selected.isEmpty() && blocked.isEmpty())
    }

    @Test fun selectedFirstReadsOnceAndKeepsSourceOrderWithinEachGroup() {
        val rows = arrayListOf(1, 2, 3, 4)
        var calls = 0
        assertEquals(listOf(2, 4, 1, 3), selectedAppsFirst(rows) { calls++; it % 2 == 0 })
        assertEquals(4, calls)
        assertEquals(listOf(1, 2, 3, 4), rows)
        assertSame(rows, selectedAppsFirst(rows) { false })
    }

    @Test fun privacyAndLockUseTheirRespectiveUserArgumentOrderAndReadBack() {
        val service = Service()
        val privacy = SecuritySelection(service, true)
        val lock = SecuritySelection(service, false)
        assertEquals(true, privacy.toggle(dual))
        assertEquals(false, privacy.checked(primary))
        assertEquals(false, lock.checked(dual))
        assertEquals(true, lock.toggle(primary))
        assertEquals(false, lock.toggle(primary))
        assertEquals(true, privacy.checked(dual))
    }

    @Test fun unavailableReadDoesNotInvertOrOverwriteAProtectedSetting() {
        val service = Service()
        val privacy = SecuritySelection(service, true)
        service.readFailure = IllegalStateException("unavailable")
        assertNull(privacy.toggle(primary))
        service.readFailure = null
        assertEquals(false, privacy.checked(primary))
        service.readFailure = OutOfMemoryError("fatal")
        assertThrows(OutOfMemoryError::class.java) { privacy.checked(primary) }
    }

    class Service {
        var readFailure: Throwable? = null
        private val hidden = mutableMapOf<Pair<String, Int>, Boolean>()
        private val locked = mutableMapOf<Pair<String, Int>, Boolean>()
        fun isPrivacyApp(pkg: String, user: Int): Boolean {
            readFailure?.let { throw it }
            return hidden[pkg to user] == true
        }
        fun setPrivacyApp(pkg: String, user: Int, enabled: Boolean) { hidden[pkg to user] = enabled }
        fun getApplicationAccessControlEnabledAsUser(pkg: String, user: Int) = locked[pkg to user] == true
        fun setApplicationAccessControlEnabledForUser(pkg: String, enabled: Boolean, user: Int) { locked[pkg to user] = enabled }
    }
}
