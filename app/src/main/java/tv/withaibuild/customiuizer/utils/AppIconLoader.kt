package tv.withaibuild.customiuizer.utils

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Visible settings rows decode bounded icons off the main thread; the existing LRU owns bitmaps. */
internal object AppIconLoader {
    val dispatcher = Dispatchers.IO.limitedParallelism(4)
    private const val TAG = "miuizer.IconLoader"
    private val locks = Array(16) { Mutex() }

    suspend fun loadIcon(ctx: Context, app: AppData): Bitmap? {
        val key = app.iconKey
        if (key.isEmpty()) return null
        return locks[key.hashCode() and locks.lastIndex].withLock {
            Helpers.memoryCache.get(key) ?: decode(ctx, app)
        }
    }

    private fun decode(ctx: Context, ad: AppData): Bitmap? {
        var icon: android.graphics.drawable.Drawable? = null

        try {
            if (ad.pkgName.isEmpty() && ad.actName.isEmpty()) return null

            val pkgMgr = ctx.packageManager
            if (ad.actName.isNotEmpty() && ad.actName != "-") {
                val component = ComponentName(ad.pkgName, ad.actName)
                icon = try {
                    if (pkgMgr.getActivityInfo(component, PackageManager.MATCH_ALL).icon != 0)
                        pkgMgr.getActivityIcon(component) else null
                } catch (_: PackageManager.NameNotFoundException) {
                    null
                }
            }
            if (icon == null) {
                // The String overload queries ApplicationInfo again. Keep its shared-library
                // metadata flag so resource loading receives the same library paths.
                val application = pkgMgr.getApplicationInfo(ad.pkgName,
                    PackageManager.MATCH_DISABLED_COMPONENTS or PackageManager.GET_SHARED_LIBRARY_FILES)
                if (application.icon != 0) icon = pkgMgr.getApplicationIcon(application)
            }
        } catch (_: PackageManager.NameNotFoundException) {
            // Package removed after the list snapshot.
            return null
        } catch (t: RuntimeException) {
            Log.w(TAG, "Unable to load app icon", t)
        }
        if (icon == null) return null

        var bitmap: Bitmap? = null
        try {
            val size = ctx.resources.getDimensionPixelSize(android.R.dimen.app_icon_size).coerceIn(1, 256)
            bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            icon.setBounds(0, 0, size, size)
            icon.draw(Canvas(bitmap))
            Helpers.memoryCache.put(ad.iconKey, bitmap)
            return bitmap
        } catch (error: RuntimeException) {
            bitmap?.recycle()
            Log.w(TAG, "Unable to draw app icon", error)
            return null
        }
    }

}
