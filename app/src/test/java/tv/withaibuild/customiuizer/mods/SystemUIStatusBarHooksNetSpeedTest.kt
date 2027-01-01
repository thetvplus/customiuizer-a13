package tv.withaibuild.customiuizer.mods

import org.junit.Assert.assertEquals
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertSame
import org.junit.Test

class SystemUIStatusBarHooksNetSpeedTest {

    private fun counters(tx: Long, rx: Long, seconds: Long, network: Long = 1L, interfaces: Set<String>? = setOf("wlan0")) =
        NetworkSpeedSampler.Counters(network, interfaces, tx, rx, seconds * 1_000_000_000L)

    @Test fun firstSampleIsOnlyABaselineAndEachControllerKeepsItsOwnRates() {
        val sampler = NetworkSpeedSampler()
        val other = NetworkSpeedSampler()
        val idle = NetworkSpeedSampler.Rates(0, 0)
        assertEquals(idle, sampler.rates)
        sampler.update(counters(50, 10, 0))
        assertEquals(idle, sampler.rates)
        sampler.update(counters(2518, 11366, 2))
        assertEquals(NetworkSpeedSampler.Rates(1234, 5678), sampler.rates)
        assertEquals(idle, other.rates)
    }

    @Test fun disconnectUnsupportedCountersAndChangesOfSourceDiscardOldDeltas() {
        val sampler = NetworkSpeedSampler()
        val idle = NetworkSpeedSampler.Rates(0, 0)
        sampler.update(counters(10, 20, 1))
        sampler.update(counters(40, 60, 2))
        assertEquals(NetworkSpeedSampler.Rates(30, 40), sampler.rates)
        sampler.update(null)
        assertEquals(idle, sampler.rates)
        for (next in listOf(
            counters(500, 600, 3), counters(800, 900, 4, network = 2),
            counters(1000, 1200, 5, 2, setOf("rmnet0")), counters(1500, 1600, 6, 2, null),
            counters(-1, 1800, 7, 2, null), counters(2000, 2200, 8, 2, null)
        )) {
            sampler.update(next)
            assertEquals(idle, sampler.rates)
        }
        sampler.update(counters(2100, 2500, 9, 2, null))
        assertEquals(NetworkSpeedSampler.Rates(100, 300), sampler.rates)
    }

    @Test fun backwardsCounterDoesNotAffectTheOtherDirectionAndInvalidTimeNeverSpikes() {
        val sampler = NetworkSpeedSampler()
        sampler.update(counters(200, 150, 1))
        sampler.update(counters(100, 175, 2))
        assertEquals(NetworkSpeedSampler.Rates(0, 25), sampler.rates)
        sampler.update(counters(120, 50, 3))
        assertEquals(NetworkSpeedSampler.Rates(20, 0), sampler.rates)
        sampler.update(counters(180, 90, 3))
        assertEquals(NetworkSpeedSampler.Rates(0, 0), sampler.rates)
    }

    @Test fun combinedValuesKeepTheHostsNumberAcrossLocalesAndSplitOnlyAtTheUnit() {
        fun split(value: String, short: Boolean = true) = NetworkSpeedText.format(value, false, short, true)
        assertEquals("12.5\nKB/s", split("12.5 KB/s", false))
        assertEquals("12.5\nK", split("12.5K/s"))
        assertEquals("1,2\nМ", split("1,2 МБ/с"))
        assertEquals("١٢٫٣\nك", split("١٢٫٣ ك.ب/ث"))
        assertEquals("15\nM", split("15MB/秒"))
        assertEquals("12\nK", split("12Ko/s"))
        assertEquals("12\nK", split("12 KB/сек"))
        assertEquals("", NetworkSpeedText.format("12K/s", true, true, true))
        assertEquals("12 K", NetworkSpeedText.format("12 KB/s", false, true, false))
        assertEquals("", split(""))
        assertEquals("123", split("123"))
    }

    @Test fun splitValuesKeepTheHostArrayAndEmptySentinelIntact() {
        val input = arrayOf("1.2", "KB/s")
        val cleared = arrayOf("", "")
        val malformed = arrayOf("1")
        val missing = arrayOf("1", null)
        for (unchanged in listOf(cleared, malformed, missing)) {
            assertSame(unchanged, NetworkSpeedText.format(unchanged, false, true, true))
        }
        assertSame(input, NetworkSpeedText.format(input, false, false, false))
        assertArrayEquals(arrayOf("1.2", "K"), NetworkSpeedText.format(input, false, true, false) as Array<*>)
        assertArrayEquals(arrayOf("1.2\nKB/s", ""), NetworkSpeedText.format(input, false, false, true) as Array<*>)
        assertArrayEquals(arrayOf("1.2\nK", ""), NetworkSpeedText.format(input, false, true, true) as Array<*>)
        assertArrayEquals(cleared, NetworkSpeedText.format(input, true, false, true) as Array<*>)
        assertArrayEquals(arrayOf("1.2", "KB/s"), input)
    }

    @Test
    fun stripNetSpeedSuffixMatchesLegacyPatterns() {
        assertEquals("12K", NetworkSpeedText.stripNetSpeedSuffix("12KB/s"))
        assertEquals("12K", NetworkSpeedText.stripNetSpeedSuffix("12K/s"))
        assertEquals("12K", NetworkSpeedText.stripNetSpeedSuffix("12KB's"))
        assertEquals("12K", NetworkSpeedText.stripNetSpeedSuffix("12K's"))
        assertEquals(" B/s", NetworkSpeedText.stripNetSpeedSuffix("B/s B/s"))
    }

    @Test
    fun stripNetSpeedSuffixReturnsSameStringWhenNoPatternExists() {
        val value = "12 KBps"
        assertSame(value, NetworkSpeedText.stripNetSpeedSuffix(value))
    }
}
