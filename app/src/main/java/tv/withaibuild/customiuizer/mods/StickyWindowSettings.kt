package tv.withaibuild.customiuizer.mods

import android.content.Context
import android.graphics.Rect
import android.provider.Settings
import tv.withaibuild.customiuizer.utils.HookUtils

internal object StickyWindowSettings {
    const val KEY = HookUtils.modulePkg + ".fw.apps"
    const val DISMISS_RECENTS = GlobalActions.ACTION_PREFIX + "dismissRecentsWhenFreeWindowOpen"

    fun isBlocked(packageName: String): Boolean {
        return packageName == "com.miui.securitycenter" ||
            packageName == "com.miui.home" ||
            packageName == "com.android.camera"
    }

    fun contains(context: Context, pkg: String): Boolean {
        if (pkg.isBlank() || isBlocked(pkg)) return false
        val data = Settings.Global.getString(context.contentResolver, KEY)
        forEachWindow(data, pkg) { _, _, _ -> return true }
        return false
    }

    // Existing format: package:scale:bounds|package:scale:-. Ignore only the damaged record.
    inline fun forEachWindow(data: String?, pkg: String? = null, consume: (String, Float, Rect?) -> Unit) {
        if (data.isNullOrEmpty()) return
        val prefix = pkg?.let { "$it:" }
        var offset = 0
        while (offset < data.length) {
            val start = offset
            val end = data.indexOf('|', start).let { if (it == -1) data.length else it }
            offset = end + 1
            if (prefix != null && !data.startsWith(prefix, start)) continue
            val parts = data.substring(start, end).split(':', limit = 3)
            if (parts.size != 3 || parts[0].isBlank()) continue
            val scale = parts[1].toFloatOrNull() ?: continue
            if (!scale.isFinite() || scale < 0f) continue
            val bounds = if (parts[2] == "-") null else try {
                Rect.unflattenFromString(parts[2]) ?: continue
            } catch (_: NumberFormatException) {
                continue
            }
            // Older versions also saved empty bounds during a fullscreen transition.
            consume(parts[0], scale, bounds?.takeUnless { it.isEmpty })
        }
    }
}
