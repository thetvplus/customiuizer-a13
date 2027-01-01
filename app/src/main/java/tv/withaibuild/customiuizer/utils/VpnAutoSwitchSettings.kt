package tv.withaibuild.customiuizer.utils

import java.util.Locale

/** Shared wire/data contract. Safe to load in the settings process without the Hook API. */
internal object VpnAutoSwitchSettings {
    const val PREFIX = "system_vpnauto_"
    const val OPTIONS = Helpers.modulePkg + ".action.VPN_AUTO_OPTIONS"
    const val STORAGE = "pref_key_" + PREFIX
    const val MAX_NETWORKS = 32
    const val MAX_PROFILES = 128
    const val LEGACY = "[Legacy VPN]"
    const val DEFAULT_CLOSE_DELAY_SECONDS = 3
    const val MAX_CLOSE_DELAY_SECONDS = 30
    const val START_TIMEOUT = 20_000L
    const val MAX_APPS = 256
    const val MAX_TASKS = 128

    data class Target(val kind: String, val id: String) {
        val valid: Boolean get() = id.isNotBlank() && id.length <= 256 && (kind == "app" || kind == "system")

        fun isClient(pkg: String) = kind == "app" && id == pkg

        companion object {
            fun read(values: Map<String, Any>): Target {
                val kind = values["${PREFIX}kind"] as? String ?: "app"
                val key = if (kind == "system") "${PREFIX}profile" else "${PREFIX}client"
                return Target(kind, values[key] as? String ?: "")
            }
        }
    }

    data class NetworkRules(
        val wifi: Set<WifiIdentity> = emptySet(),
        val allWifi: Boolean = false,
        val mobile: Boolean = false,
        val onlySelected: Boolean = false,
    ) {
        val hasSelection get() = allWifi || mobile || wifi.isNotEmpty()
        val needsIdentity get() = !allWifi && wifi.isNotEmpty()

        companion object {
            // A corrupt restore must not silently drop the only exclusion.
            fun read(values: Map<String, *>, prefix: String = PREFIX): NetworkRules? {
                val mode = values[prefix + "network_mode"] ?: "exclude"
                val allWifi = values[prefix + "exclude_wifi"] ?: false
                val mobile = values[prefix + "exclude_mobile"] ?: false
                if ((mode != "exclude" && mode != "include") || allWifi !is Boolean || mobile !is Boolean) return null
                val encoded = values[prefix + "exclude_networks"]
                val wifi = decode(encoded as? Set<*>)
                if (encoded != null && (encoded !is Set<*> || wifi.size != encoded.size)) return null
                return NetworkRules(wifi, allWifi, mobile, onlySelected = mode == "include")
            }

            // Store BSSID first so an SSID can contain spaces, quotes or the separator itself.
            // A leading '#' marks a binary SSID and is outside the BSSID alphabet.
            fun encode(identity: WifiIdentity) = (if (identity.binary) "#" else "") +
                identity.bssid.orEmpty() + PrefPair.DELIMITER + identity.ssid

            fun decode(entries: Set<*>?): Set<WifiIdentity> {
                if (entries.isNullOrEmpty() || entries.size > MAX_NETWORKS) return emptySet()
                return buildSet {
                    for (entry in entries) {
                        if (entry !is String || entry.length > 83 || PrefPair.DELIMITER !in entry) continue
                        val ssid = entry.substringAfter(PrefPair.DELIMITER)
                        val binary = entry.startsWith('#')
                        val bssid = PrefPair.first(entry).removePrefix("#").lowercase(Locale.ROOT).ifEmpty { null }
                        if (bssid != null && !WifiIdentity.validBssid(bssid)) continue
                        val valid = if (binary) WifiIdentity.validHex(ssid) else WifiIdentity.validSsid(ssid)
                        if (valid) add(WifiIdentity(ssid, bssid, binary))
                    }
                }
            }
        }
    }

    data class Options(val enabled: Boolean, val target: Target, val apps: Set<String>, val autoClose: Boolean,
        val closeDelaySeconds: Int = DEFAULT_CLOSE_DELAY_SECONDS, val networkRules: NetworkRules = NetworkRules()) {
        val configured: Boolean = enabled && target.valid && apps.isNotEmpty() && apps.size <= MAX_APPS
        val closeDelayMs: Long = closeDelaySeconds.coerceIn(0, MAX_CLOSE_DELAY_SECONDS) * 1_000L

        fun acceptsResumeFrom(observed: Options, pkg: String): Boolean =
            configured && target == observed.target && pkg in apps
        companion object {
            fun read(prefs: PrefMap<String, Any>): Options {
                val values = prefs.asMap()
                val target = Target.read(values)
                val apps = values["${PREFIX}apps"] as? Set<*>
                val selected = if (apps == null || apps.size > MAX_APPS) emptySet() else buildSet {
                    for (pkg in apps) if (pkg is String && pkg.isNotBlank() && !target.isClient(pkg)) add(pkg)
                }
                val rules = NetworkRules.read(values)
                return Options(rules != null && values[PREFIX + "enabled"] == true,
                    target, selected,
                    values["${PREFIX}close"] as? Boolean ?: true,
                    (values["${PREFIX}delay"] as? Int ?: DEFAULT_CLOSE_DELAY_SECONDS).coerceIn(0, MAX_CLOSE_DELAY_SECONDS),
                    rules ?: NetworkRules())
            }
        }
    }
}
