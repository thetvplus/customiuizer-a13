package tv.withaibuild.customiuizer.mods

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.withaibuild.customiuizer.mods.LauncherAnimationHooks.scaleStiffness

class LauncherAnimationScaleTest {
    @Test fun durationUsesInverseSquareAndZeroStillProducesAFiniteSpring() {
        assertEquals(400f, scaleStiffness(100f, 0.5f), 0f)
        assertEquals(100f, scaleStiffness(100f, 1f), 0f)
        assertEquals(25f, scaleStiffness(100f, 2f), 0f)
        assertEquals(1_000_000f, scaleStiffness(100f, 0f), 0f)
    }

    @Test fun invalidOrUnrepresentableScaleKeepsTheHostValue() {
        for (scale in floatArrayOf(-1f, Float.NaN, Float.POSITIVE_INFINITY, Float.MIN_VALUE, Float.MAX_VALUE)) {
            assertEquals(100f, scaleStiffness(100f, scale), 0f)
        }
        assertEquals(-1f, scaleStiffness(-1f, 2f), 0f)
    }
}
