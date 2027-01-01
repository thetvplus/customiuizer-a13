package tv.withaibuild.customiuizer.mods

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Bitmap.CompressFormat
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.view.MotionEvent
import android.view.accessibility.AccessibilityManager
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import io.github.libxposed.api.XposedInterface.Chain
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.AfterHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.MethodHook
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers.findClassIfExists
import tv.withaibuild.customiuizer.mods.utils.installHookGroup
import tv.withaibuild.customiuizer.utils.GetPathUtils
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.lang.reflect.Modifier

internal object ScreenshotConfig {
    // Both the initial preview and touch/drag resets read the same timeout. The
    // long screenshot guide has a separate Runnable with its own fixed delay.
    fun installTimeout(loader: ClassLoader): Boolean {
        val miui = findClassIfExists("com.miui.screenshot.h0", loader)
        val hyper = findClassIfExists("com.miui.screenshot.i", loader)
        return (miui != null && installTimeout(miui, true)) || (hyper != null && installTimeout(hyper, false))
    }

    internal fun installTimeout(host: Class<*>, miui: Boolean): Boolean {
        val show = XposedHelpers.findMethodExactIfExists(host, if (miui) "a" else "N0", Runnable::class.java)
        val touch = XposedHelpers.findMethodExactIfExists(host, if (miui) "a" else "r0", MotionEvent::class.java)
        if (show?.returnType != Void.TYPE || touch?.returnType != Boolean::class.javaPrimitiveType) return false
        val delay = XposedHelpers.findFieldIfExists(host, if (miui) "G0" else "R") ?: return false
        if (delay.type != Int::class.javaPrimitiveType || Modifier.isStatic(delay.modifiers) != miui ||
            Modifier.isFinal(delay.modifiers)) return false
        return ModuleHelper.findAndHookConstructor(host.name, host.classLoader, Context::class.java, Handler::class.java, object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.isSkipped || param.throwable != null) return
                val seconds = MainModule.mPrefs.getInt("system_screenshot_floattime", 0)
                if (seconds !in 1..60) return
                val current = delay.getInt(param.thisObject)
                val requested = seconds * 1000
                if (current == requested) return
                if (current == 12_000 && requested < current) {
                    // MIUI reuses the last static delay after accessibility is turned off.
                    // HyperOS initializes its own delay for each preview.
                    if (!miui) return
                    val context = param.getArg(0) as? Context ?: return
                    if (context.getSystemService(AccessibilityManager::class.java)?.isEnabled != false) return
                }
                delay.setInt(param.thisObject, requested)
            }
        }) != null
    }
    @JvmStatic
    fun install(loader: ClassLoader) {
        ModuleHelper.guarded("screenshot.install") {
            // Resolve before touching framework methods. An unknown saver must keep
            // its own filenames, MIME type, output format and quality together.
            val save = listOf("com.miui.screenshot.x0.e\$a" to "a", "com.miui.screenshot.u0.f\$a" to "a",
                "n5.d\$a" to "e").flatMap { (owner, name) ->
                findClassIfExists(owner, loader)?.declaredMethods.orEmpty().filter { method ->
                    method.name == name && method.returnType == Boolean::class.javaPrimitiveType &&
                        method.parameterTypes.let { p ->
                            p.size in 7..8 && p[0] == Context::class.java && p[1] == Bitmap::class.java &&
                                p[2] == Uri::class.java && p[3] == OutputStream::class.java &&
                                p[4] == CompressFormat::class.java && !p[5].isPrimitive &&
                                p[6] == java.lang.Boolean.TYPE && (p.size == 7 || p[7] == java.lang.Boolean.TYPE)
                        }
                }
            }.singleOrNull() ?: return@guarded
            val resolver = ContentResolver::class.java
            val insert = resolver.getDeclaredMethod("insert", Uri::class.java, ContentValues::class.java)
            val update = resolver.getDeclaredMethod("update", Uri::class.java, ContentValues::class.java,
                String::class.java, Array<String>::class.java)
            val compress = Bitmap::class.java.getDeclaredMethod("compress", CompressFormat::class.java,
                Int::class.javaPrimitiveType, OutputStream::class.java)
            installHookGroup(listOf(compress to Compress, save to Save, update to Metadata(false), insert to Metadata(true)))
        }
    }

    private enum class Image(val suffix: String, val mime: String) {
        JPEG(".jpg", "image/jpeg"), PNG(".png", "image/png"), WEBP(".webp", "image/webp")
    }

    private fun image() = when (MainModule.mPrefs.getStringAsInt("system_screenshot_format", 2)) {
        3 -> Image.PNG
        4 -> Image.WEBP
        else -> Image.JPEG
    }

    internal class Metadata(private val insert: Boolean) : MethodHook() {
        override fun intercept(chain: Chain): Any? {
            if (!MainModule.mPrefs.getBoolean("system_screenshot")) return chain.proceed()
            val args = ModuleHelper.guarded<Array<Any?>?>("screenshot.metadata", null) {
                val uri = chain.getArg(0) as? Uri ?: return@guarded null
                if (insert) {
                    if (uri != MediaStore.Images.Media.EXTERNAL_CONTENT_URI) return@guarded null
                } else {
                    if (uri.authority != MediaStore.AUTHORITY) return@guarded null
                    val path = uri.pathSegments
                    if (path.size < 3 || path[1] != "images" || path[2] != "media") return@guarded null
                }
                val source = chain.getArg(1) as? ContentValues ?: return@guarded null
                val name = source.getAsString(MediaColumns.DISPLAY_NAME) ?: return@guarded null
                if (!name.contains("Screenshot")) return@guarded null
                val base = when (name.substringAfterLast('.', "").lowercase()) {
                    "jpg", "jpeg", "png", "webp" -> name.substringBeforeLast('.')
                    else -> name
                }
                val image = image()
                val displayName = base + image.suffix
                val values = ContentValues(source)
                values.put(MediaColumns.DISPLAY_NAME, displayName)
                values.put(MediaColumns.MIME_TYPE, image.mime)
                chain.args.toTypedArray().also { args ->
                    args[1] = values
                    if (insert) args[0] = destination(values, displayName) ?: uri
                }
            }
            return if (args == null) chain.proceed() else chain.proceed(args)
        }

        private fun destination(values: ContentValues, name: String): Uri? {
            val path = MainModule.mPrefs.getStringAsInt("system_screenshot_path", 1)
            val folder = when (path) {
                2 -> "Pictures/Screenshots/"
                3 -> "DCIM/Screenshots/"
                4 -> {
                    val directory = MainModule.mPrefs.getString("system_screenshot_mypath", "")
                    val context = ModuleHelper.findContext() ?: return null
                    val (uri, relative) = GetPathUtils.imageLocation(context, directory) ?: return null
                    values.put(MediaColumns.RELATIVE_PATH, relative)
                    if (values.containsKey(MediaColumns.DATA)) values.put(MediaColumns.DATA, File(directory, name).path)
                    return uri
                }
                else -> return null
            }
            values.put(MediaColumns.RELATIVE_PATH, folder)
            if (values.containsKey(MediaColumns.DATA)) {
                values.put(MediaColumns.DATA, File(Environment.getExternalStorageDirectory(), folder + name).path)
            }
            return MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
    }

    // JPEG wraps its stream for EXIF. Other encoders use the supplied stream or open the URI.
    private class Encoding(val bitmap: Bitmap, val format: CompressFormat, val quality: Int, val output: OutputStream?)
    private val active = ThreadLocal<Encoding>()

    internal object Save : MethodHook() {
        override fun intercept(chain: Chain): Any? {
            val prefs = MainModule.mPrefs
            if (!prefs.getBoolean("system_screenshot")) return chain.proceed()
            val bitmap = chain.getArg(1) as? Bitmap ?: return chain.proceed()
            val image = image()
            val quality = if (image == Image.PNG) 100 else prefs.getInt("system_screenshot_quality", 100).coerceIn(0, 100)
            val format = when (image) {
                Image.JPEG -> CompressFormat.JPEG
                Image.PNG -> CompressFormat.PNG
                Image.WEBP -> if (quality == 100) CompressFormat.WEBP_LOSSLESS else CompressFormat.WEBP_LOSSY
            }
            val args = if (chain.getArg(4) == format) null else chain.args.toTypedArray().also { it[4] = format }
            val previous = active.get()
            if (quality != 100) {
                val output = if (format == CompressFormat.JPEG) null else chain.getArg(3) as? OutputStream
                active.set(Encoding(bitmap, format, quality, output))
            } else if (previous != null) active.remove()
            try {
                return if (args == null) chain.proceed() else chain.proceed(args)
            } finally {
                if (previous != null) active.set(previous) else if (quality != 100) active.remove()
            }
        }
    }

    internal object Compress : MethodHook() {
        override fun intercept(chain: Chain): Any? {
            val save = active.get() ?: return chain.proceed()
            if (chain.thisObject !== save.bitmap || chain.getArg(0) !== save.format || chain.getArg(1) != 100) {
                return chain.proceed()
            }
            val output = chain.getArg(2)
            if (output is ByteArrayOutputStream || save.output != null && output !== save.output) return chain.proceed()
            return chain.proceed(arrayOf(save.format, save.quality, output))
        }
    }
}
