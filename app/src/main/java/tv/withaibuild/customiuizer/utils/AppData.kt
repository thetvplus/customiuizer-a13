package tv.withaibuild.customiuizer.utils

import java.util.Locale

data class AppData(
    val label: String,
    val pkgName: String,
    val actName: String,
    val enabled: Boolean,
    val isSystemApp: Boolean,
    val user: Int = 0,
) {
    val iconKey = if (actName.isEmpty()) pkgName else "$pkgName|$actName"
    val labelLower = label.lowercase(Locale.ROOT)
}

internal enum class AppSource { INSTALLED, LAUNCHABLE, SHARE, OPEN_WITH }
