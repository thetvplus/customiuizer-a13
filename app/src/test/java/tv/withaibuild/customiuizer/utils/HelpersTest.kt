package tv.withaibuild.customiuizer.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HelpersTest {

    @Test
    fun constrainInt_clampsWithinRange() {
        assertEquals(0, HookUtils.constrain(-5, 0, 10))
        assertEquals(10, HookUtils.constrain(15, 0, 10))
        assertEquals(5, HookUtils.constrain(5, 0, 10))
    }

    @Test
    fun constrainFloat_clampsWithinRange() {
        assertEquals(0.0f, HookUtils.constrain(-1.0f, 0.0f, 1.0f), 0.0001f)
        assertEquals(1.0f, HookUtils.constrain(2.0f, 0.0f, 1.0f), 0.0001f)
        assertEquals(0.5f, HookUtils.constrain(0.5f, 0.0f, 1.0f), 0.0001f)
    }

    @Test
    fun lerpFloat_interpolates() {
        assertEquals(0.0f, HookUtils.lerp(0.0f, 10.0f, 0.0f), 0.0001f)
        assertEquals(10.0f, HookUtils.lerp(0.0f, 10.0f, 1.0f), 0.0001f)
        assertEquals(5.0f, HookUtils.lerp(0.0f, 10.0f, 0.5f), 0.0001f)
    }

    @Test
    fun containsStringPair_matchesFirstSegmentCaseInsensitive() {
        val hayStack = setOf("pkg1|act1", "pkg2|act2")
        assertTrue(HookUtils.containsStringPair(hayStack, "pkg1"))
        assertTrue(HookUtils.containsStringPair(hayStack, "PKG1"))
        assertFalse(HookUtils.containsStringPair(hayStack, "pkg3"))
    }

    @Test
    fun containsStringPair_nullSetOrNeedleReturnsFalse() {
        assertFalse(HookUtils.containsStringPair(null, "pkg1"))
        assertFalse(HookUtils.containsStringPair(emptySet(), "pkg1"))
        assertFalse(HookUtils.containsStringPair(setOf("pkg1|act1"), null))
    }
}
