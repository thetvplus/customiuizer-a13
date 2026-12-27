package tv.withaibuild.customiuizer.mods

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

class MediaHookFailureBoundarySourceTest {

    @Test
    fun galleryScreenshotPathHook_usesFindClassIfExists_andRuntimeFatality() {
        val fn = extractJvmStaticFun("GalleryScreenshotPathHook")

        assertTrue(
            "GalleryScreenshotPathHook must look up MIUIStorageConstants with findClassIfExists",
            fn.contains("findClassIfExists(") &&
                fn.contains("com.miui.gallery.storage.constants.MIUIStorageConstants")
        )
        assertFalse(
            "GalleryScreenshotPathHook must not use throwing findClass() for MIUIStorageConstants",
            fn.contains("findClass(\"com.miui.gallery.storage.constants.MIUIStorageConstants\"")
        )
        assertTrue(
            "GalleryScreenshotPathHook must reuse RuntimeFatality.throwIfFatal",
            fn.contains("RuntimeFatality.throwIfFatal(t)")
        )
        assertFalse(
            "GalleryScreenshotPathHook must not add a local fatal helper",
            fn.contains("fun isFatal") || fn.contains("private fun isFatal")
        )
    }

    private fun extractJvmStaticFun(name: String): String {
        val source = readHooksSource()
        val marker = "fun $name("
        val start = source.indexOf(marker)
        if (start < 0) fail("missing fun $name in SystemAudioAndVisualAndMoreHooks.kt")
        val next = source.indexOf("\n    @JvmStatic", start + marker.length)
        val end = if (next >= 0) next else source.length
        return source.substring(start, end)
    }

    private fun readHooksSource(): String {
        val sourceFile = File(
            "src/main/java/tv/withaibuild/customiuizer/mods/SystemAudioAndVisualAndMoreHooks.kt"
        )
        if (!sourceFile.isFile) fail("missing source file: ${sourceFile.absolutePath}")
        return sourceFile.readText()
    }
}
