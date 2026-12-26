package tv.withaibuild.customiuizer.mods

import android.app.Application
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class PinScrambleBoundaryTest {
    private class Keypad {
        val rows = Array<ViewGroup>(4) { LinearLayout(RuntimeEnvironment.getApplication()) }
        val slots = Array(5) { arrayOfNulls<View>(3) }

        init {
            for ((index, row) in rows.withIndex()) {
                for (column in 0..2) {
                    val key = View(row.context)
                    row.addView(key)
                    slots[index + 1][column] = key
                }
            }
        }

        fun children() = rows.flatMap { row -> List(row.childCount, row::getChildAt) }
    }

    @Test fun shufflePreservesDigitsFixedControlsAndNativeSlots() {
        val pin = Keypad()
        val before = pin.children()
        val clicked = mutableSetOf<View>()
        before.forEach { key -> key.setOnClickListener { clicked.add(it) } }
        var detached = 0
        pin.rows[0].setOnHierarchyChangeListener(object : ViewGroup.OnHierarchyChangeListener {
            override fun onChildViewAdded(parent: View, child: View) {}
            override fun onChildViewRemoved(parent: View, child: View) { detached++ }
        })
        SystemLockScreenHooks.shufflePinKeys(pin.rows, pin.slots)
        assertEquals(3, detached)
        assertEquals(before.toSet(), pin.children().toSet())
        assertSame(before[9], pin.rows[3].getChildAt(0))
        assertSame(before[11], pin.rows[3].getChildAt(2))
        for ((index, row) in pin.rows.withIndex()) {
            for (column in 0..2) {
                val key = row.getChildAt(column)
                assertSame(key, pin.slots[index + 1][column])
                if (index != 3 || column == 1) key.performClick()
            }
        }
        assertEquals(10, clicked.size)
    }

    @Test fun unknownLayoutsStayIntact() {
        fun verify(change: Keypad.() -> Unit) {
            val pin = Keypad().apply(change)
            val before = pin.children()
            val slots = pin.slots.map { it.toList() }
            SystemLockScreenHooks.shufflePinKeys(pin.rows, pin.slots)
            assertEquals(before, pin.children())
            assertEquals(slots, pin.slots.map { it.toList() })
        }
        verify { slots[2][2] = null }
        verify { slots[4][1] = slots[1][1] }
        verify { slots[3] = arrayOfNulls(2) }
        verify { rows[2].addView(View(rows[2].context)) }
        verify { rows[3].removeViewAt(1) }
    }
}
