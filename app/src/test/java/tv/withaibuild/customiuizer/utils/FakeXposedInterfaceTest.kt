package tv.withaibuild.customiuizer.utils

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.MethodHook

class FakeXposedInterfaceTest {
    @Before @After fun reset() = FakeXposedInterface.reset()

    @Test fun interleavedBuildersKeepTheirOwnTargetAndUnhookIndependently() {
        val api = FakeXposedInterface.create()
        val length = String::class.java.getMethod("length")
        val empty = String::class.java.getMethod("isEmpty")
        val first = api.hook(length)
        val second = api.hook(empty)
        val lengthHook = MethodHook()
        val emptyHook = MethodHook()
        val a = first.intercept(lengthHook)
        val b = second.intercept(emptyHook)
        assertSame(length, a.executable)
        assertSame(empty, b.executable)
        assertSame(lengthHook, FakeXposedInterface.findHook("java.lang.String", "length")?.hook)
        a.unhook()
        assertEquals(listOf(FakeXposedInterface.RecordedHook(empty, emptyHook)), FakeXposedInterface.recordedHooks)
        b.unhook()
        assertTrue(FakeXposedInterface.recordedHooks.isEmpty())
    }
}
