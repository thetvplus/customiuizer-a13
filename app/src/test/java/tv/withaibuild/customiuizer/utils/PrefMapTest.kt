package tv.withaibuild.customiuizer.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PrefMapTest {

    private lateinit var map: PrefMap<String, Any>

    @Before
    fun setUp() {
        map = PrefMap()
    }

    @Test
    fun getBooleanReturnsTrueAndFalse() {
        map["pref_key_true"] = true
        map["pref_key_false"] = false
        assertTrue(map.getBoolean("true"))
        assertFalse(map.getBoolean("false"))
    }

    @Test
    fun getBooleanParsesStringTrueFalse() {
        map["pref_key_t"] = "true"
        map["pref_key_one"] = "1"
        map["pref_key_f"] = "false"
        map["pref_key_zero"] = "0"
        assertTrue(map.getBoolean("t"))
        assertTrue(map.getBoolean("one"))
        assertFalse(map.getBoolean("f"))
        assertFalse(map.getBoolean("zero"))
    }

    @Test
    fun getBooleanUnknownValueReturnsDefault() {
        map["pref_key_unknown"] = "notABoolean"
        map["pref_key_number"] = 42
        assertFalse(map.getBoolean("unknown"))
        assertFalse(map.getBoolean("number"))
        assertTrue(map.getBoolean("unknown", true))
        assertTrue(map.getBoolean("number", true))
    }

    @Test
    fun getBooleanMissingKeyReturnsDefault() {
        assertFalse(map.getBoolean("missing"))
        assertTrue(map.getBoolean("missing", true))
    }

    @Test
    fun getStringAsIntParsesNumericString() {
        map["pref_key_foo"] = "123"
        assertEquals(123, map.getStringAsInt("foo", 0))
        assertEquals(123, map.getStringAsInt("pref_key_foo", 0))
    }

    @Test
    fun getStringAsIntReturnsDefaultForDamagedString() {
        map["pref_key_foo"] = "not-a-number"
        assertEquals(7, map.getStringAsInt("foo", 7))
    }

    @Test
    fun getStringAsIntReturnsNumberAsInt() {
        map["pref_key_foo"] = 42
        assertEquals(42, map.getStringAsInt("foo", 0))
    }

    @Test
    fun getStringAsIntReturnsDefaultForUnknownType() {
        map["pref_key_foo"] = listOf("x")
        assertEquals(5, map.getStringAsInt("foo", 5))
    }

    @Test
    fun getStringAsIntCachesParseResult() {
        map["pref_key_foo"] = "123"
        val first = map.getStringAsInt("foo", 0)
        val second = map.getStringAsInt("foo", 0)
        assertEquals(first, second)
        // Key is still cached after the first successful parse.
        assertEquals(123, map.getStringAsInt("foo", 0))
    }

    @Test
    fun putInvalidatesCache() {
        map["pref_key_foo"] = "123"
        map.getStringAsInt("foo", 0)
        map["pref_key_foo"] = "456"
        assertEquals(456, map.getStringAsInt("foo", 0))
    }

    @Test
    fun removeInvalidatesCache() {
        map["pref_key_foo"] = "123"
        map.getStringAsInt("foo", 0)
        map.remove("pref_key_foo")
        assertEquals(9, map.getStringAsInt("foo", 9))
    }

    @Test
    fun clearInvalidatesCache() {
        map["pref_key_foo"] = "123"
        map.getStringAsInt("foo", 0)
        map.clear()
        assertEquals(9, map.getStringAsInt("foo", 9))
    }

    @Test
    fun putAllInvalidatesCache() {
        map["pref_key_foo"] = "123"
        map.getStringAsInt("foo", 0)
        map.putAll(mapOf("pref_key_foo" to "456"))
        assertEquals(456, map.getStringAsInt("foo", 0))
    }

    @Test
    fun getIntSafelyDowngradesNonIntegerValues() {
        map["pref_key_long"] = 42L
        map["pref_key_str"] = "7"
        map["pref_key_bool"] = true
        assertEquals(42, map.getInt("long", 0))
        assertEquals(7, map.getInt("str", 0))
        assertEquals(0, map.getInt("bool", 0))
    }

    @Test
    fun getLongSafelyDowngradesNonLongValues() {
        map["pref_key_int"] = 42
        map["pref_key_str"] = "123456789012"
        map["pref_key_bool"] = true
        assertEquals(42L, map.getLong("int", 0L))
        assertEquals(123456789012L, map.getLong("str", 0L))
        assertEquals(0L, map.getLong("bool", 0L))
    }

    @Test
    fun getStringSetFiltersNonStringEntries() {
        map["pref_key_set"] = setOf("a", 1, "b")
        val result = map.getStringSet("set")
        assertEquals(setOf("a", "b"), result)
    }

    @Test
    fun setsAreCopiedOnlyOnPublicationAndCannotMutateTheSnapshot() {
        val apps = linkedSetOf("one", "two")
        map.replaceSnapshot(mapOf("apps" to apps))
        map.putAll(mapOf("batch" to apps))
        map["single"] = apps
        apps.clear()
        for (key in listOf("apps", "batch", "single")) {
            val result = map.getStringSet(key)
            assertEquals(setOf("one", "two"), result)
            assertSame(result, map.getStringSet("pref_key_$key"))
            assertThrows(UnsupportedOperationException::class.java) { (result as MutableSet).clear() }
        }
        val snapshot = map.asMap()
        map.putAll(mapOf("apps" to setOf("one", "two")))
        assertSame(snapshot, map.asMap())
        map["apps"] = apps
        assertTrue(map.getStringSet("apps").isEmpty())
        assertEquals(setOf("one", "two"), snapshot["apps"])
    }

    @Test
    fun getObjectNormalizesBothShortAndFullKey() {
        map["pref_key_foo"] = "full"
        assertEquals("full", map.getObject("foo", null))
        assertEquals("full", map.getObject("pref_key_foo", null))
    }

    @Test
    fun getStringAsIntInvalidatesCacheOnRemove() {
        map["pref_key_foo"] = "123"
        map.getStringAsInt("foo", 0)
        map.remove("foo")
        assertEquals(9, map.getStringAsInt("foo", 9))
    }

    @Test
    fun concurrentReadsSeeOnlyValuesWrittenForTheSameKeyOrTheDefault() {
        runConcurrently(8) { worker ->
            repeat(1_000) { round ->
                val index = round % 50
                val key = "pref_key_$index"
                when (worker % 4) {
                    0 -> map[key] = round.toString()
                    1 -> map.remove(key)
                    2 -> {
                        val value = map.getStringAsInt(key, -1)
                        assertTrue(value == -1 || value % 50 == index)
                    }
                    else -> {
                        val value = map.getString(key, "")
                        assertTrue(value.isEmpty() || value.toInt() % 50 == index)
                    }
                }
            }
        }
    }

    @Test
    fun concurrentPutAllAndClearPublishOnlyCompleteSnapshots() {
        fun publish(value: Int) = map.putAll(mapOf("a" to value, "pref_key_b" to value + 1))
        publish(0)
        val first = map.asMap()
        runConcurrently(4) { worker ->
            repeat(500) { round ->
                if (worker % 2 == 0) publish(round) else map.clear()
                val snapshot = map.asMap()
                if (snapshot.isNotEmpty()) {
                    assertEquals(2, snapshot.size)
                    assertEquals((snapshot.getValue("a") as Int) + 1, snapshot["b"])
                }
            }
        }
        assertEquals(mapOf("a" to 0, "b" to 1), first)
        publish(42)
        assertEquals(42, map.getInt("a", 0))
    }

    @Test
    fun clearDiscardsParsedValuesAndAllowsFreshWrites() {
        for (i in 0 until 100) {
            map["pref_key_$i"] = "$i"
            assertEquals(i, map.getStringAsInt("$i", -1))
        }
        map.clear()
        assertEquals(0, map.size)
        assertEquals(-1, map.getStringAsInt("0", -1))
        map["0"] = "77"
        assertEquals(77, map.getStringAsInt("0", -1))
    }

    @Test
    fun mapStyleGetAndContainsNormalizeKeys() {
        map["pref_key_foo"] = "bar"
        assertEquals("bar", map["foo"])
        assertEquals("bar", map["pref_key_foo"])
        assertTrue("foo" in map)
        assertTrue("pref_key_foo" in map)
        assertFalse("bar" in map)
    }
}
