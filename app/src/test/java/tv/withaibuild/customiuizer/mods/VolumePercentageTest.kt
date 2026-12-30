package tv.withaibuild.customiuizer.mods

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.app.Application
import android.view.View
import android.widget.FrameLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import com.android.systemui.miui.volume.MiuiVolumeDialogImpl
import com.android.systemui.miui.volume.MiuiVolumeDialogImpl.VolumeColumn
import com.android.systemui.plugins.VolumeDialogController.State
import com.android.systemui.plugins.VolumeDialogController.StreamState
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.utils.FakeXposedInterface
import tv.withaibuild.customiuizer.utils.PrefMap

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class VolumePercentageTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val loader get() = javaClass.classLoader!!

    @Before fun setup() {
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = FakeXposedInterface.create()
        MainModule.mPrefs = PrefMap()
        SystemUIControlCenterHooks.ShowVolumePctHook(loader)
    }

    @After fun cleanup() {
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = null
        MainModule.mPrefs = PrefMap()
    }

    private fun dialog() = MiuiVolumeDialogImpl(null).apply {
        val parent = FrameLayout(app)
        mDialogView = View(app).also { parent.addView(it) }
        mColumns += VolumeColumn(3, SeekBar(app).apply { max = 15000 }, StreamState(5, 15))
        mColumns += VolumeColumn(0, SeekBar(app).apply { max = 5000 }, StreamState(2, 5, 1))
        mColumns += VolumeColumn(10, SeekBar(app), StreamState(4, 7))
    }

    private val MiuiVolumeDialogImpl.window get() = mDialogView!!.parent as FrameLayout
    private val MiuiVolumeDialogImpl.label get() = window.getChildAt(1) as TextView
    private fun MiuiVolumeDialogImpl.show() = invokeRecordedRomHook(this, "showVolumeDialogH", listOf(1))
    private fun MiuiVolumeDialogImpl.state(stream: Int) = invokeRecordedRomHook(this, "onStateChangedH", listOf(State(stream)))
    private fun MiuiVolumeDialogImpl.progress(column: VolumeColumn, value: Int, user: Boolean = true) =
        invokeRecordedRomHook(VolumeSeekBarChangeListener(column), "onProgressChanged", listOf(column.slider, value, user))

    @Test fun showsWithoutMotionAndFollowsNativeStateWithoutRewritingUnchangedLabels() {
        val dialog = dialog()
        dialog.show()
        val label = dialog.label
        assertEquals("33%", label.text.toString())
        assertEquals(View.VISIBLE, label.visibility)
        assertEquals(Math.round(26 * app.resources.displayMetrics.density),
            (label.layoutParams as FrameLayout.LayoutParams).topMargin)
        var changes = 0
        label.doAfterTextChanged { changes++ }
        dialog.show()
        dialog.state(3)
        assertSame(label, dialog.label)
        assertEquals(0, changes)
        dialog.mColumns[1].ss!!.level = 4
        dialog.state(0)
        assertEquals("80%", label.text.toString())
        assertEquals(1, changes)
        dialog.state(10)
        assertEquals(View.GONE, label.visibility)
        dialog.state(0)
        assertEquals(View.VISIBLE, label.visibility)
        dialog.state(99)
        assertEquals(View.GONE, label.visibility)
        dialog.mColumns[1].ss = null
        dialog.state(0)
        assertEquals(View.GONE, label.visibility)
        dialog.mColumns[0].ss!!.levelMax = 0
        dialog.state(3)
        dialog.progress(dialog.mColumns.first(), 7500)
        assertEquals(View.GONE, label.visibility)
    }

    @Test fun dragWinsOverOtherStreamsAndStopsAtTheNativeMinimum() {
        val dialog = dialog()
        dialog.show()
        val media = dialog.mColumns[0]
        val call = dialog.mColumns[1]
        call.tracking = true
        dialog.progress(call, 0)
        assertEquals("20%", dialog.label.text.toString())
        dialog.state(3)
        dialog.progress(media, 12000, false)
        assertEquals("20%", dialog.label.text.toString())
        dialog.progress(call, 5000)
        assertEquals("100%", dialog.label.text.toString())
        call.tracking = false
        dialog.state(3)
        assertEquals("33%", dialog.label.text.toString())
        dialog.progress(media, 0)
        assertEquals("0%", dialog.label.text.toString())
    }

    @Test fun onlyTheActiveAnimationTargetCanChangeTheLabel() {
        val dialog = dialog()
        dialog.show()
        val media = dialog.mColumns[0]
        val call = dialog.mColumns[1]
        val anim = ObjectAnimator().apply {
            setTarget(media.slider)
            setValues(PropertyValuesHolder.ofInt("progress", 0, 9000))
            duration = 5000
        }
        media.anim = anim
        media.animTargetProgress = 9000
        call.anim = anim
        call.animTargetProgress = 5000
        anim.start()
        try {
            assertTrue(anim.isRunning)
            dialog.progress(media, 1250, false)
            dialog.progress(call, 250, false)
            assertEquals("60%", dialog.label.text.toString())
        } finally {
            anim.cancel()
        }
    }

    @Test fun lateCallbacksAndIgnoredDismissalsCannotReplaceOrRemoveTheCurrentValue() {
        val old = dialog()
        val current = dialog()
        old.show()
        current.show()
        assertEquals(1, old.window.childCount)
        current.progress(current.mColumns.first(), 15000)
        old.progress(old.mColumns.first(), 0)
        old.state(0)
        invokeRecordedRomHook(old, "dismissH", listOf(1))
        invokeRecordedRomHook(current, "dismissH", listOf(1)) { null }
        assertEquals("100%", current.label.text.toString())
        invokeRecordedRomHook(current, "dismissH", listOf(1))
        assertEquals(1, current.window.childCount)
        current.show()
        assertEquals("33%", current.label.text.toString())
        invokeRecordedRomHook(current, "destroy", emptyList())
        assertEquals(1, current.window.childCount)
    }

    @Test fun nativeFailureCannotAttachOrDismissThePercentage() {
        val dialog = dialog()
        val failure = IllegalStateException("native failure")
        for (method in listOf("showVolumeDialogH", "dismissH")) {
            if (method == "dismissH") dialog.show()
            val before = dialog.window.childCount
            assertSame(failure, assertThrows(IllegalStateException::class.java) {
                invokeRecordedRomHook(dialog, method, listOf(1)) { throw failure }
            })
            assertEquals(before, dialog.window.childCount)
        }
    }

    @Test fun installationRollsBackIfTheShowHookFails() {
        FakeXposedInterface.reset()
        FakeXposedInterface.failHook("showVolumeDialogH")
        SystemUIControlCenterHooks.ShowVolumePctHook(loader)
        assertTrue(FakeXposedInterface.recordedHooks.isEmpty())
    }
}
