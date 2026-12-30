package tv.withaibuild.customiuizer.mods

import android.content.Context
import android.os.Handler
import android.view.MotionEvent
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.installers.MediaInstaller
import tv.withaibuild.customiuizer.utils.BackupRestore
import tv.withaibuild.customiuizer.utils.FakeXposedInterface
import tv.withaibuild.customiuizer.utils.PrefMap
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import java.lang.reflect.Proxy

class MediaHookFailureBoundaryTest {
    class MiuiPreview(context: Context?, handler: Handler?) {
        companion object { @JvmField var G0 = 3600 }
        fun a(callback: Runnable) {}
        fun a(event: MotionEvent) = false
    }

    class HyperPreview(context: Context?, handler: Handler?) {
        @JvmField var R = 3600
        fun N0(callback: Runnable) {}
        fun r0(event: MotionEvent) = false
    }

    @Test fun screenshotUsesOnlyMatchingNativeTimeoutFieldsAfterSuccessfulConstruction() {
        val miui = MiuiPreview(null, null)
        val hyper = HyperPreview(null, null)
        val previous = MiuiPreview.G0
        try {
            assertEquals(false, ScreenshotConfig.installTimeout(miui.javaClass, false))
            assertEquals(true, ScreenshotConfig.installTimeout(miui.javaClass, true))
            assertEquals(true, ScreenshotConfig.installTimeout(hyper.javaClass, false))
            MainModule.mPrefs["system_screenshot_floattime"] = 5
            val (first, second) = FakeXposedInterface.recordedHooks
            first.intercept(miui, null, null)
            assertEquals(5000, MiuiPreview.G0)
            hyper.R = 12_000
            second.intercept(hyper, null, null)
            assertEquals(12_000, hyper.R)
            MainModule.mPrefs["system_screenshot_floattime"] = 30
            second.intercept(hyper, null, null)
            assertEquals(30_000, hyper.R)
            assertEquals(5000, MiuiPreview.G0)
            val failed = IllegalArgumentException()
            val chain = FakeChain(first.executable, miui, listOf(null, null), null, failed)
            assertSame(failed, org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
                first.hook.intercept(chain)
            })
            assertEquals(5000, MiuiPreview.G0)
        } finally {
            MiuiPreview.G0 = previous
        }
    }

    private val parentClassLoader: ClassLoader
        get() = javaClass.classLoader!!

    @Before
    fun setUp() {
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = FakeXposedInterface.create()
        MainModule.mPrefs = PrefMap()
        MainModule.mPrefs["system_gallery_screenshots_path"] = 2
    }

    @After
    fun tearDown() {
        FakeXposedInterface.reset()
        XposedHelpers.moduleInst = null
        MainModule.mPrefs = PrefMap()
    }

    @Test
    fun visualizerInstallationRollsBackIfPanelHookFails() {
        FakeXposedInterface.failHook("makeStatusBarView")
        SystemAudioAndVisualAndMoreHooks.AudioVisualizerHook(lpparam(parentClassLoader))
        assertEquals(emptyList<Any>(), FakeXposedInterface.recordedHooks)
    }

    @Test
    fun visualizerDropsIncompleteScreenPairAndKeepsMetadataFallback() {
        FakeXposedInterface.failHook("onScreenTurnedOn")
        SystemAudioAndVisualAndMoreHooks.AudioVisualizerHook(lpparam(parentClassLoader))
        assertEquals(
            listOf("notifyKeyguardState", "setPanelExpanded", "updateMediaMetaData", "makeStatusBarView"),
            FakeXposedInterface.recordedHooks.map { it.executable.name }
        )
    }

    @Test
    fun restoredGalleryFolderOnlyResolvesTheHostForPicturesAndDcim() {
        val resolved = mutableListOf<String>()
        for (choice in listOf("1", "2", "3", "4", "99")) {
            val backup = mapOf("pref_key_system_gallery_screenshots_path" to choice)
            MainModule.mPrefs.replaceSnapshot(BackupRestore.validateAndNormalizeEntries(backup).first)
            val loader = object : ClassLoader(parentClassLoader) {
                override fun loadClass(name: String, resolve: Boolean): Class<*> {
                    if (name == GALLERY_CONSTANTS_CLASS) {
                        resolved.add(choice)
                        throw ClassNotFoundException(name)
                    }
                    return super.loadClass(name, resolve)
                }
            }
            MediaInstaller.install(lpparam(loader), "com.miui.gallery")
        }
        assertEquals(listOf("2", "3"), resolved)
    }

    @Test
    fun galleryClassMissing_doesNotThrowOrdinaryFailure() {
        SystemAudioAndVisualAndMoreHooks.GalleryScreenshotPathHook(
            lpparam(hidingGalleryClassLoader())
        )
    }

    @Test
    fun galleryFieldMissing_doesNotThrowOrdinaryFailure() {
        SystemAudioAndVisualAndMoreHooks.GalleryScreenshotPathHook(
            lpparam(parentClassLoader)
        )
    }

    @Test
    fun galleryOrdinaryLookupFailure_failOpen() {
        SystemAudioAndVisualAndMoreHooks.GalleryScreenshotPathHook(
            lpparam(throwingGalleryClassLoader(IllegalStateException("ordinary lookup")))
        )
    }

    @Test
    fun galleryClassLookupOutOfMemoryError_propagates() {
        val failure = OutOfMemoryError("gallery oom")
        assertSame(
            failure,
            thrownFatal {
                SystemAudioAndVisualAndMoreHooks.GalleryScreenshotPathHook(
                    lpparam(throwingGalleryClassLoader(failure))
                )
            }
        )
    }

    @Test
    fun galleryClassLookupThreadDeath_propagates() {
        val failure = ThreadDeath()
        assertSame(
            failure,
            thrownFatal {
                SystemAudioAndVisualAndMoreHooks.GalleryScreenshotPathHook(
                    lpparam(throwingGalleryClassLoader(failure))
                )
            }
        )
    }

    @Test
    fun galleryClassLookupInternalError_propagates() {
        val failure = InternalError("gallery vm")
        assertSame(
            failure,
            thrownFatal {
                SystemAudioAndVisualAndMoreHooks.GalleryScreenshotPathHook(
                    lpparam(throwingGalleryClassLoader(failure))
                )
            }
        )
    }

    @Test
    fun galleryClassLookupWrappedFatal_propagatesOriginal() {
        val failure = OutOfMemoryError("wrapped gallery oom")
        assertSame(
            failure,
            thrownFatal {
                SystemAudioAndVisualAndMoreHooks.GalleryScreenshotPathHook(
                    lpparam(throwingGalleryClassLoader(RuntimeException(failure)))
                )
            }
        )
    }

    private fun lpparam(classLoader: ClassLoader): PackageReadyParam {
        return Proxy.newProxyInstance(
            parentClassLoader,
            arrayOf(PackageReadyParam::class.java)
        ) { _, method, _ ->
            when (method.name) {
                "getPackageName" -> "com.miui.gallery"
                "getProcessName" -> "com.miui.gallery"
                "getClassLoader" -> classLoader
                else -> null
            }
        } as PackageReadyParam
    }

    private fun hidingGalleryClassLoader(): ClassLoader {
        return object : ClassLoader(parentClassLoader) {
            override fun loadClass(name: String, resolve: Boolean): Class<*> {
                if (name == GALLERY_CONSTANTS_CLASS) {
                    throw ClassNotFoundException(name)
                }
                return super.loadClass(name, resolve)
            }
        }
    }

    private fun throwingGalleryClassLoader(failure: Throwable): ClassLoader {
        return object : ClassLoader(parentClassLoader) {
            override fun loadClass(name: String, resolve: Boolean): Class<*> {
                if (name == GALLERY_CONSTANTS_CLASS) {
                    when (failure) {
                        is Error -> throw failure
                        is RuntimeException -> throw failure
                        is ClassNotFoundException -> throw failure
                        else -> throw RuntimeException(failure)
                    }
                }
                return super.loadClass(name, resolve)
            }
        }
    }

    private inline fun thrownFatal(block: () -> Unit): Throwable {
        try {
            block()
            fail("expected fatal throwable")
            throw AssertionError("unreachable")
        } catch (oom: OutOfMemoryError) {
            return oom
        } catch (td: ThreadDeath) {
            return td
        } catch (vm: VirtualMachineError) {
            return vm
        }
    }

    companion object {
        private const val GALLERY_CONSTANTS_CLASS =
            "com.miui.gallery.storage.constants.MIUIStorageConstants"
    }
}
