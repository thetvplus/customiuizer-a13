package tv.withaibuild.customiuizer.prefs

import android.content.SharedPreferences
import android.view.KeyEvent
import tv.withaibuild.customiuizer.mods.utils.ProcessScopes
import tv.withaibuild.customiuizer.mods.utils.RuntimeFatality
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.utils.PrefMap
import tv.withaibuild.customiuizer.utils.preferenceInt

internal val volumeMediaKeys = KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE..KeyEvent.KEYCODE_MEDIA_PREVIOUS

internal fun hasVolumeMediaAction(prefs: PrefMap<String, Any>): Boolean =
    prefs.getStringAsInt("controls_volumemedia_up", 0) in volumeMediaKeys ||
        prefs.getStringAsInt("controls_volumemedia_down", 0) in volumeMediaKeys

/**
 * A single, reusable predicate for the preference-load decision.
 *
 * Each predicate is stateless and reads only the provided [SharedPreferences].
 * No Android owner, no lifecycle side effects, no coroutines.
 */
fun interface PreferenceLoadPredicate {
    fun shouldLoad(
        prefs: SharedPreferences,
        packageName: String
    ): Boolean
}

/**
 * A named rule carrying the preference keys it depends on and the predicate
 * that decides whether the rule is active for a given package.
 */
internal data class PreferenceLoadRule(
    val id: String,
    val preferenceKeys: Set<String>,
    val predicate: PreferenceLoadPredicate
)

/**
 * Central registry for the legacy "do we need to load prefs for this package?"
 * decision that used to live in [tv.withaibuild.customiuizer.MainModule].
 *
 * Known packages always load. Otherwise each rule is tested; if any rule says
 * the package is selected and its master switch is on, prefs are loaded.
 *
 * This object intentionally does **not** integrate with [FeatureCatalog] or
 * [PreferenceSchema]; those four legacy features do not yet own real
 * [tv.withaibuild.customiuizer.mods.catalog.FeatureSpec] entries and will be
 * migrated in a separate phase.
 */
object PreferenceLoadRegistry {

    /**
     * Stable, ordered list of all legacy preference-load rules.
     * Initialized once and reused; no runtime allocation per call.
     */
    internal val rules: List<PreferenceLoadRule> = listOf(
        PreferenceLoadRule(
            id = "various_alarmcompat",
            preferenceKeys = setOf(
                "pref_key_various_alarmcompat",
                "pref_key_various_alarmcompat_apps"
            ),
            predicate = PreferenceLoadPredicate { prefs, packageName ->
                prefs.getBoolean("pref_key_various_alarmcompat", false)
                    && prefs.getStringSet("pref_key_various_alarmcompat_apps", null)
                        ?.contains(packageName) == true
            }
        ),
        PreferenceLoadRule(
            id = "system_statusbarcolor",
            preferenceKeys = setOf(
                "pref_key_system_statusbarcolor",
                "pref_key_system_statusbarcolor_apps"
            ),
            predicate = PreferenceLoadPredicate { prefs, packageName ->
                prefs.getBoolean("pref_key_system_statusbarcolor", false)
                    && prefs.getStringSet("pref_key_system_statusbarcolor_apps", null)
                        ?.contains(packageName) == true
            }
        ),
        PreferenceLoadRule(
            id = "system_nooverscroll",
            preferenceKeys = setOf(
                "pref_key_system_nooverscroll",
                "pref_key_system_nooverscroll_apps"
            ),
            predicate = PreferenceLoadPredicate { prefs, packageName ->
                prefs.getBoolean("pref_key_system_nooverscroll", false)
                    && prefs.getStringSet("pref_key_system_nooverscroll_apps", null)
                        ?.contains(packageName) == true
            }
        ),
        PreferenceLoadRule(
            id = "controls_volumemedia",
            preferenceKeys = setOf(
                "pref_key_controls_volumemedia_up",
                "pref_key_controls_volumemedia_down",
                "pref_key_controls_mediaplayer_apps"
            ),
            predicate = PreferenceLoadPredicate { prefs, packageName ->
                prefs.getStringSet("pref_key_controls_mediaplayer_apps", null)?.contains(packageName) == true &&
                    (mediaAction(prefs, "pref_key_controls_volumemedia_up") ||
                        mediaAction(prefs, "pref_key_controls_volumemedia_down"))
            }
        )
    )

    /**
     * Returns true when `packageName` is a known module target or when any
     * legacy feature has selected it and enabled its master switch.
     */
    @JvmStatic
    fun shouldLoad(
        prefs: SharedPreferences,
        packageName: String
    ): Boolean {
        if (ProcessScopes.isKnownPackage(packageName)) return true
        return rules.any { rule ->
            try {
                rule.predicate.shouldLoad(prefs, packageName)
            } catch (t: Throwable) {
                RuntimeFatality.throwIfFatal(t)
                XposedHelpers.log("PreferenceLoadRegistry: ${rule.id}", t)
                false
            }
        }
    }

    /** Settings-side scope requests use the same keys and gates as process loading. */
    @JvmStatic
    fun selectedScopePackages(prefs: SharedPreferences): Set<String> {
        val packages = LinkedHashSet<String>()
        for (rule in rules) {
            for (key in rule.preferenceKeys) {
                if (!key.endsWith("_apps")) continue
                for (pkg in prefs.getStringSet(key, emptySet()).orEmpty()) {
                    if (pkg.isNotBlank() && rule.predicate.shouldLoad(prefs, pkg)) packages.add(pkg)
                }
            }
        }
        return packages
    }

    // A restored numeric value may not be stored as the ListPreference string.
    private fun mediaAction(prefs: SharedPreferences, key: String): Boolean {
        val code = try {
            prefs.getString(key, null)?.let { it.toIntOrNull() ?: 0 } ?: prefs.getInt(key, 0)
        } catch (_: ClassCastException) {
            preferenceInt(prefs.all[key], 0)
        }
        return code in volumeMediaKeys
    }
}
