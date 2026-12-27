package tv.withaibuild.customiuizer.mods

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.withaibuild.customiuizer.mods.SystemUIControlCenterHooks.BrightnessDrag

class BrightnessDragTest {
    private class Controller {
        val mDisplayManager = Display()
        val mDisplayId = 7
        val mMinimumBacklight = 0f
        val mMaximumBacklight = 1f
    }

    private class Display {
        val previews = mutableListOf<Float>()
        val commits = mutableListOf<Float>()
        fun getBrightness(id: Int): Float {
            assertEquals(7, id)
            return .5f
        }
        fun setTemporaryBrightness(id: Int, value: Float) {
            assertEquals(7, id)
            previews.add(value)
        }
        fun setBrightness(id: Int, value: Float) {
            assertEquals(7, id)
            commits.add(value)
        }
    }

    @Test fun onlyTheLastPreviewIsCommittedOnTheControllersDisplay() {
        val owner = Controller()
        val drag = BrightnessDrag(owner)
        drag.preview(.25f)
        drag.preview(.75f)
        drag.preview(.9f)
        assertEquals(listOf(.75f, 1f), owner.mDisplayManager.previews)
        assertTrue(owner.mDisplayManager.commits.isEmpty())
        drag.finish(true)
        assertEquals(listOf(1f), owner.mDisplayManager.commits)
    }

    @Test fun cancelledAndRevertedDragsClearOnlyTheirOwnPreview() {
        val owner = Controller()
        BrightnessDrag(owner).finish(false)
        assertTrue(owner.mDisplayManager.previews.isEmpty())
        BrightnessDrag(owner).apply {
            preview(-.75f)
            finish(false)
        }
        BrightnessDrag(owner).apply {
            preview(.25f)
            preview(0f)
            finish(true)
        }
        assertEquals(listOf(0f, Float.NaN, .75f, .5f, Float.NaN), owner.mDisplayManager.previews)
        assertTrue(owner.mDisplayManager.commits.isEmpty())
    }
}
