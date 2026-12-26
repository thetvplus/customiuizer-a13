package tv.withaibuild.customiuizer.mods

import android.app.Application
import android.view.Surface
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.R
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.utils.PrefMap

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class NavigationButtonsTest {
    private val context = RuntimeEnvironment.getApplication()
    private val bar = FrameLayout(context)
    private val prefs = PrefMap<String, Any>()

    @Before fun setUp() {
        MainModule.mPrefs = prefs
        ModuleHelper.mModuleContext = context
        prefs["controls_navbarleft_action"] = 2
        prefs["controls_navbarrightlong_action"] = 3
    }

    @After fun tearDown() {
        MainModule.mPrefs = PrefMap()
        ModuleHelper.mModuleContext = null
    }

    private fun bind(vertical: Boolean, rotation: Int) {
        Controls.bindNavBarButtons(bar, vertical, rotation, 11, context, R.drawable.ic_sysbar_dot_bottomleft, null)
        val exact = View.MeasureSpec.EXACTLY
        bar.measure(View.MeasureSpec.makeMeasureSpec(400, exact), View.MeasureSpec.makeMeasureSpec(320, exact))
        bar.layout(0, 0, 400, 320)
    }

    @Test fun upsideDownBarKeepsBothActionsAndRepeatedDarkFramesReuseTheDrawables() {
        bind(false, Surface.ROTATION_180)
        val left = bar.getChildAt(0) as ImageView
        val right = bar.getChildAt(1) as ImageView
        assertEquals(11, left.left)
        assertEquals(389, right.right)
        assertTrue(left.isClickable && right.isLongClickable)
        assertEquals(context.getString(R.string.controls_navbarleft_title), left.contentDescription)
        val light = left.drawable
        Controls.updateNavBarIcons(bar, true)
        val dark = left.drawable
        assertNotSame(light, dark)
        assertNotSame(dark, right.drawable)
        Controls.updateNavBarIcons(bar, true)
        assertSame(dark, left.drawable)
        Controls.updateNavBarIcons(bar, false)
        assertNotSame(dark, left.drawable)
    }

    @Test fun verticalButtonsSwapEdgesWithoutAccumulatingViewsOrMargins() {
        bind(true, Surface.ROTATION_90)
        val left = bar.getChildAt(1)
        val right = bar.getChildAt(0)
        assertEquals(309, left.bottom)
        assertEquals(11, right.top)
        bind(true, Surface.ROTATION_270)
        bind(true, Surface.ROTATION_270)
        assertEquals(2, bar.childCount)
        assertEquals(11, left.top)
        assertEquals(309, right.bottom)
        prefs["controls_navbarleft_action"] = 1
        bind(true, Surface.ROTATION_270)
        assertEquals(1, bar.childCount)
        assertSame(right, bar.getChildAt(0))
    }
}
