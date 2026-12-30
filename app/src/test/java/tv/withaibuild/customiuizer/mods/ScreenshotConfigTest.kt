package tv.withaibuild.customiuizer.mods

import android.app.Application
import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Bitmap.CompressFormat
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import android.view.accessibility.AccessibilityManager
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.MediaHookFailureBoundaryTest.MiuiPreview
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.utils.FakeXposedInterface
import tv.withaibuild.customiuizer.utils.GetPathUtils
import java.io.IOException
import java.io.OutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class ScreenshotConfigTest {
    private val prefs = MainModule.mPrefs
    private val previous = prefs.asMap()

    @After fun restore() = prefs.replaceSnapshot(previous)

    @Test fun miuiDoesNotCarryOverTheAccessibilityDelayToTheNextOrdinaryPreview() {
        val context = RuntimeEnvironment.getApplication()
        val manager = context.getSystemService(AccessibilityManager::class.java)!!
        val accessibility = shadowOf(manager)
        val previousModule = XposedHelpers.moduleInst
        val previousDelay = MiuiPreview.G0
        FakeXposedInterface.reset()
        try {
            XposedHelpers.moduleInst = FakeXposedInterface.create()
            prefs.replaceSnapshot(mapOf("pref_key_system_screenshot_floattime" to 5))
            assertTrue(ScreenshotConfig.installTimeout(MiuiPreview::class.java, true))
            val hook = FakeXposedInterface.recordedHooks.single()
            accessibility.setEnabled(true)
            MiuiPreview.G0 = 12_000
            hook.intercept(MiuiPreview(context, null), context, null)
            assertEquals(12_000, MiuiPreview.G0)
            accessibility.setEnabled(false)
            hook.intercept(MiuiPreview(null, null), null, null)
            assertEquals(12_000, MiuiPreview.G0)
            hook.intercept(MiuiPreview(context, null), context, null)
            assertEquals(5000, MiuiPreview.G0)
        } finally {
            MiuiPreview.G0 = previousDelay
            XposedHelpers.moduleInst = previousModule
            FakeXposedInterface.reset()
        }
    }

    @Test fun metadataFollowsTheSwitchWithoutMutatingTheCallersValues() {
        val insert = ScreenshotConfig.Metadata(true)
        val update = ScreenshotConfig.Metadata(false)
        val name = "Screenshot_report.png_01.JPEG"
        val source = ContentValues().apply { put(MediaColumns.DISPLAY_NAME, name) }
        fun call(uri: Uri) = FakeChain(null, null, listOf(uri, source), null, null)
        val images = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        prefs.replaceSnapshot(mapOf("pref_key_system_screenshot" to true, "pref_key_system_screenshot_format" to "4",
            "pref_key_system_screenshot_path" to "2"))
        val request = call(images)
        insert.intercept(request)
        val values = request.proceedArgs[1] as ContentValues
        assertEquals("Screenshot_report.png_01.webp", values.getAsString(MediaColumns.DISPLAY_NAME))
        assertEquals("image/webp", values.getAsString(MediaColumns.MIME_TYPE))
        assertEquals("Pictures/Screenshots/", values.getAsString(MediaColumns.RELATIVE_PATH))
        assertFalse(values.containsKey(MediaColumns.DATA))
        assertEquals(name, source.getAsString(MediaColumns.DISPLAY_NAME))
        val other = call(DocumentsContract.buildDocumentUri("example", "3"))
        update.intercept(other)
        assertNull(other.proceedArgs)
        prefs.replaceSnapshot(emptyMap())
        for (hook in listOf(insert, update)) {
            val disabled = call(images)
            hook.intercept(disabled)
            assertEquals(1, disabled.proceedCount)
            assertNull(disabled.proceedArgs)
        }
    }

    @Test fun qualityAppliesOnlyToTheSavedBitmapAndIsClearedOnFailure() {
        val image = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        val other = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        val output = OutputStream.nullOutputStream()
        fun compress(target: Bitmap, format: CompressFormat = CompressFormat.WEBP_LOSSY, stream: OutputStream = output): Any? {
            val call = FakeChain(null, target, listOf(format, 100, stream), true, null)
            assertEquals(true, ScreenshotConfig.Compress.intercept(call))
            return call.proceedArgs?.get(1)
        }
        prefs.replaceSnapshot(mapOf("pref_key_system_screenshot" to true,
            "pref_key_system_screenshot_quality" to 72, "pref_key_system_screenshot_format" to "4"))
        val failure = IOException()
        val save = object : FakeChain(null, null, listOf(null, image, null, output, CompressFormat.JPEG), null, null) {
            override fun callHost(receiver: Any?, actual: List<Any?>): Any {
                assertEquals(CompressFormat.WEBP_LOSSY, actual[4])
                assertNull(compress(other))
                assertNull(compress(image, CompressFormat.JPEG))
                assertNull(compress(image, stream = OutputStream.nullOutputStream()))
                assertEquals(72, compress(image))
                throw failure
            }
        }
        assertSame(failure, assertThrows(IOException::class.java) { ScreenshotConfig.Save.intercept(save) })
        assertNull(compress(image))

        prefs.replaceSnapshot(mapOf("pref_key_system_screenshot" to true, "pref_key_system_screenshot_quality" to 85))
        val jpeg = object : FakeChain(null, null, save.args, true, null) {
            override fun callHost(receiver: Any?, actual: List<Any?>): Any {
                val wrapped = java.io.BufferedOutputStream(output)
                assertEquals(85, compress(image, CompressFormat.JPEG, wrapped))
                assertNull(compress(image, CompressFormat.JPEG, java.io.ByteArrayOutputStream()))
                return true
            }
        }
        assertEquals(true, ScreenshotConfig.Save.intercept(jpeg))
        prefs.replaceSnapshot(emptyMap())
        val disabled = FakeChain(null, null, save.args, true, null)
        assertEquals(true, ScreenshotConfig.Save.intercept(disabled))
        assertNull(disabled.proceedArgs)
    }

    @Test fun directoryMustBelongToAnImageCollectionOnTheDevice() {
        val app = RuntimeEnvironment.getApplication()
        val root = Environment.getExternalStorageDirectory()
        fun location(path: String) = GetPathUtils.imageLocation(app, "$root/$path")
        assertEquals("DCIM/Album/", location("DCIM/Album")?.second)
        assertNull(location("Pictures/../DCIM"))
        assertNull(location("PicturesOther/Album"))
        assertNull(GetPathUtils.getDirectoryPathFromUri(app, DocumentsContract.buildTreeDocumentUri("cloud", "primary:Pictures")))
    }
}
