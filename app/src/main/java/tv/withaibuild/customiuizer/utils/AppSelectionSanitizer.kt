package tv.withaibuild.customiuizer.utils

import android.content.pm.PackageManager

/**
 * Removes package selections that cannot exist on the current device.
 *
 * Multi-app selectors use `*_apps` / `*_apps_black` string sets. Single-app and
 * activity selectors use `*_app` / `*_activity` strings containing either a package
 * or `package|component`.
 */
object AppSelectionSanitizer {

    @JvmStatic
    internal fun isMultiAppSelectionKey(key: String): Boolean =
        key.endsWith("_apps") || key.endsWith("_apps_black")

    @JvmStatic
    internal fun isSingleAppSelectionKey(key: String): Boolean =
        key.endsWith("_app") || key.endsWith("_activity")

    @JvmStatic
    internal fun sanitizeSelection(
        selected: Set<String>,
        installedPackages: Set<String>,
    ): LinkedHashSet<String> {
        val sanitized = LinkedHashSet<String>(selected.size)
        for (identifier in selected) {
            val packageName = identifier.substringBefore('|')
            if (packageName in installedPackages) sanitized.add(identifier)
        }
        return sanitized
    }

    data class SanitizeResult(
        val entries: Map<String, Any?>,
        val changedPrimaryCount: Int,
    )

    @JvmStatic
    internal fun sanitizeRestoredEntries(
        entries: Map<String, Any?>,
        installedPackages: Set<String>,
    ): SanitizeResult {
        if (installedPackages.isEmpty()) return SanitizeResult(entries, 0)

        val sanitized = LinkedHashMap(entries)
        var changedPrimaryCount = 0
        for ((key, value) in entries) {
            when {
                isMultiAppSelectionKey(key) && value is Set<*> -> {
                    val selected = LinkedHashSet<String>()
                    for (item in value) if (item is String) selected.add(item)
                    val result = sanitizeSelection(selected, installedPackages)
                    sanitized[key] = result
                    if (result != selected || result.size != selected.size) {
                        changedPrimaryCount++
                    }
                }
                isSingleAppSelectionKey(key) && value is String -> {
                    val packageName = value.substringBefore('|')
                    if (packageName.isEmpty() || packageName !in installedPackages) {
                        sanitized.remove(key)
                        sanitized.remove(key + "_user")
                        changedPrimaryCount++
                    }
                }
            }
        }
        return SanitizeResult(sanitized, changedPrimaryCount)
    }

    @JvmStatic
    fun queryInstalledPackageNames(packageManager: PackageManager): Set<String> {
        val applications = packageManager.getInstalledApplications(
            PackageManager.MATCH_DISABLED_COMPONENTS,
        )
        val packages = HashSet<String>(applications.size * 4 / 3 + 1)
        for (application in applications) packages.add(application.packageName)
        return packages
    }
}
