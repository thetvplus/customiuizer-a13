package tv.withaibuild.customiuizer.utils

data class AppData(
    val label: String,
    val pkgName: String,
    val actName: String,
    val enabled: Boolean,
    val isSystemApp: Boolean,
    val user: Int = 0,
) {
    val iconKey = if (actName.isEmpty()) pkgName else "$pkgName|$actName"
    val searchLabel = normalizeSearchText(label)
}

internal enum class AppSource { INSTALLED, LAUNCHABLE, SHARE, OPEN_WITH }
