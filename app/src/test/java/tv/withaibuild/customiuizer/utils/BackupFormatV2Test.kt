package tv.withaibuild.customiuizer.utils

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.ObjectOutputStream
import java.util.HashMap
import java.util.HashSet
import java.util.LinkedHashSet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import tv.withaibuild.customiuizer.BuildConfig

class BackupFormatV2Test {

    @Test fun backupDoesNotTruncateOnEncodingFailureOrSwallowCloseFailure() {
        val source = FakeSharedPreferences()
        source.put("unsupported", Any())
        try {
            BackupRestore.performBackup(source) { fail("Document opened before encoding"); null }
            fail("Invalid data accepted")
        } catch (_: BackupFormatV2.BackupFormatException) { }
        try {
            BackupRestore.performBackup(FakeSharedPreferences()) {
                object : ByteArrayOutputStream() {
                    override fun close() { throw java.io.IOException("provider close failed") }
                }
            }
            fail("Close failure ignored")
        } catch (e: java.io.IOException) {
            assertEquals("provider close failed", e.message)
        }
    }

    @Test fun retiredAmplitudeAndMovedLauncherValuesSurviveExportAndRestore() {
        val values = linkedMapOf<String, Any>(
            "pref_key_system_vibration_amp" to true,
            "pref_key_system_vibration_amp_ringer" to 37,
            "pref_key_launcher_iconscale" to 135,
            "pref_key_launcher_dock_height" to 82,
            "pref_key_launcher_nounlockanim" to true,
        )
        val source = FakeSharedPreferences()
        values.forEach { (key, value) -> source.put(key, value) }
        val output = ByteArrayOutputStream()
        BackupRestore.performBackup(source) { mode ->
            assertEquals("wt", mode)
            output
        }
        val decoded = BackupRestore.decodeBackup(output.toByteArray())
        values.forEach { (key, value) -> assertEquals(value, decoded[key]) }
        val target = FakeSharedPreferences()
        assertEquals(BackupRestore.Status.SUCCESS, BackupRestore.performRestore(
            ByteArrayInputStream(output.toByteArray()), target, emptySet(), null).status)
        values.forEach { (key, value) -> assertEquals(value, target.all[key]) }
    }

    @Test
    fun encodeDecodeRoundTripAllSupportedTypes() {
        val entries = linkedMapOf(
            "pref_key_bool" to true,
            "pref_key_int" to 42,
            "pref_key_long" to 1234567890123L,
            "pref_key_float" to 3.14f,
            "pref_key_string" to "hello world",
            "pref_key_set" to LinkedHashSet(listOf("com.a", "com.b")),
        )
        val decoded = BackupFormatV2.decode(BackupFormatV2.encode(entries))
        assertEquals(true, decoded["pref_key_bool"])
        assertEquals(42, decoded["pref_key_int"])
        assertEquals(1234567890123L, decoded["pref_key_long"])
        assertEquals(3.14f, decoded["pref_key_float"])
        assertEquals("hello world", decoded["pref_key_string"])
        @Suppress("UNCHECKED_CAST")
        assertEquals(setOf("com.a", "com.b"), decoded["pref_key_set"] as Set<String>)
    }

    @Test
    fun decodeRejectsCrcMutation() {
        val encoded = BackupFormatV2.encode(linkedMapOf("pref_key_test" to "value")).copyOf()
        encoded[8] = (encoded[8].toInt() xor 0x01).toByte()
        try {
            BackupFormatV2.decode(encoded)
            fail("CRC mismatch must be rejected")
        } catch (e: BackupFormatV2.BackupFormatException) {
            assertTrue(e.message?.contains("CRC") == true)
        }
    }

    @Test
    fun headerUsesCui2MagicAndCurrentVersionCode() {
        val encoded = BackupFormatV2.encode(linkedMapOf("pref_key_bool" to true))
        val magic = ((encoded[0].toInt() and 0xFF) shl 24) or
            ((encoded[1].toInt() and 0xFF) shl 16) or
            ((encoded[2].toInt() and 0xFF) shl 8) or
            (encoded[3].toInt() and 0xFF)
        assertEquals(BackupFormatV2.MAGIC, magic)
        val revision = ((encoded[8].toInt() and 0xFF) shl 24) or
            ((encoded[9].toInt() and 0xFF) shl 16) or
            ((encoded[10].toInt() and 0xFF) shl 8) or
            (encoded[11].toInt() and 0xFF)
        assertEquals(BuildConfig.VERSION_CODE, revision)
    }

    @Test
    fun encodeDecodeRoundTripsKeyLongerThanLegacyLimit() {
        val key = "k".repeat(142)
        val decoded = BackupFormatV2.decode(BackupFormatV2.encode(linkedMapOf(key to true)))
        assertEquals(true, decoded[key])
    }

    @Test
    fun encodeRejectsKeyAboveLimit() {
        val key = "k".repeat(BackupFormatV2.MAX_KEY_BYTES + 1)
        try {
            BackupFormatV2.encode(linkedMapOf(key to true))
            fail("Expected BackupFormatException")
        } catch (e: BackupFormatV2.BackupFormatException) {
            assertTrue(e.message?.contains("Key too long") == true)
        }
    }
}

class BackupRestoreTest {

    @Test fun invalidOrTruncatedBackupsNeverClearExistingValues() {
        val valid = BackupFormatV2.encode(linkedMapOf("pref_key_new" to true))
        val corrupt = valid.copyOf().apply { this[lastIndex] = (this[lastIndex].toInt() xor 1).toByte() }
        for (bytes in listOf(byteArrayOf(), valid.copyOf(8), corrupt, "not a backup".toByteArray())) {
            val prefs = FakeSharedPreferences().apply {
                put("pref_key_keep", "existing")
                put("pref_key_retired", 42)
            }
            val before = prefs.all
            val result = BackupRestore.performRestore(ByteArrayInputStream(bytes), prefs, emptySet())
            assertEquals(BackupRestore.Status.FAILURE, result.status)
            assertFalse(result.commitSucceeded)
            assertEquals(before, prefs.all)
        }
    }

    @Test fun mismatchedSettingTypesRejectTheEntireBackupBeforeCommit() {
        for ((key, wrongValue) in mapOf(
            "pref_key_miuizer_locale" to 1,
            "pref_key_system_ignorecalls_apps" to "com.example",
            "pref_key_miuizer_launchericon" to "true",
            "pref_key_system_volume_ios_classic_offset" to "10",
            "pref_key_system_volume_ios_style" to false,
        )) {
            val prefs = FakeSharedPreferences().apply { put("pref_key_keep", 7) }
            val data = BackupFormatV2.encode(mapOf(key to wrongValue, "pref_key_other" to true))
            val result = BackupRestore.performRestore(data.inputStream(), prefs, emptySet()) {
                error("Rejected backup must not change components")
            }
            assertEquals(key, BackupRestore.Status.FAILURE, result.status)
            assertEquals(key, mapOf("pref_key_keep" to 7), prefs.all)
        }
    }

    @Test fun damagedVpnRulesRejectBothBackupFormatsBeforeReplacement() {
        val key = VpnAutoSwitchSettings.STORAGE
        val enabled = mapOf(key + "enabled" to true, key + "client" to "com.vpn", key + "apps" to hashSetOf("com.app"))
        val networks = key + "exclude_networks"
        for ((field, invalid) in listOf(
            networks to hashSetOf("|Home", "invalid"),
            networks to (0..VpnAutoSwitchSettings.MAX_NETWORKS).mapTo(HashSet()) { "|Wifi$it" },
            key + "network_mode" to "unknown",
            networks to hashSetOf("|Home", null),
            networks to null,
        )) {
            val source = HashMap<String, Any?>(enabled).apply { put(field, invalid) }
            val backups = buildList {
                add(serialize(source))
                if (invalid != null && !(invalid is Set<*> && null in invalid)) add(BackupFormatV2.encode(source))
            }
            for (bytes in backups) {
                val prefs = FakeSharedPreferences().apply { put(networks, setOf("|Keep")) }
                val result = BackupRestore.performRestore(bytes.inputStream(), prefs, setOf("com.app", "com.vpn")) {
                    error("Damaged network rules must not reach component reconciliation")
                }
                assertEquals(BackupRestore.Status.FAILURE, result.status)
                assertEquals(0, result.restored)
                assertEquals(mapOf(networks to setOf("|Keep")), prefs.all)
            }
        }
    }

    @Test fun restoredVpnUsesTheSameNetworkKeysForSettingsAndRuntime() {
        val key = VpnAutoSwitchSettings.STORAGE
        val short = VpnAutoSwitchSettings.PREFIX
        val entries = listOf(
            key + "exclude_networks" to setOf("|Home"),
            short + "exclude_networks" to setOf("|Old"),
            short + "network_mode" to "include",
        )
        for (ordered in listOf(entries, entries.reversed())) {
            val (normalized, counts) = BackupRestore.validateAndNormalizeEntries(ordered.toMap())
            assertEquals(1, counts.migrated)
            assertEquals(1, counts.deprecatedIgnored)
            assertEquals(mapOf(key + "exclude_networks" to setOf("|Home"), key + "network_mode" to "include"), normalized)
        }
    }

    @Test fun restoredVpnKeepsMeshAccessPointAndBinaryRulesAcrossAppCleanup() {
        val key = VpnAutoSwitchSettings.STORAGE
        val networks = setOf("|Home|Mesh", "aa:bb:cc:dd:ee:ff|Office", "#|fffe")
        val bytes = BackupFormatV2.encode(mapOf(key + "enabled" to true, key + "client" to "com.vpn",
            key + "apps" to setOf("com.app", "com.gone"), key + "network_mode" to "include",
            key + "exclude_mobile" to true, key + "exclude_networks" to networks))
        val prefs = FakeSharedPreferences()
        val result = BackupRestore.performRestore(bytes.inputStream(), prefs, setOf("com.app", "com.vpn"))
        assertEquals(BackupRestore.Status.SUCCESS, result.status)
        val published = PrefMap<String, Any>().apply { replaceSnapshot(prefs.all) }
        val options = VpnAutoSwitchSettings.Options.read(published)
        assertTrue(options.configured)
        assertEquals(setOf("com.app"), options.apps)
        assertTrue(options.networkRules.onlySelected && options.networkRules.mobile)
        assertEquals(networks, options.networkRules.wifi.mapTo(HashSet(), VpnAutoSwitchSettings.NetworkRules::encode))
    }

    @Test fun committedPreferencesAreKeptWhenTheDeviceRejectsAComponentChange() {
        val prefs = FakeSharedPreferences()
        val bytes = BackupFormatV2.encode(mapOf("pref_key_miuizer_launchericon" to false))
        val result = BackupRestore.performRestore(bytes.inputStream(), prefs, emptySet()) { false }
        assertEquals(BackupRestore.Status.PARTIAL_FAILURE, result.status)
        assertTrue(result.commitSucceeded)
        assertFalse(result.deviceReconciled)
        assertFalse(prefs.getBoolean("pref_key_miuizer_launchericon", true))
    }

    @Test fun failedResetRestoresThePreviousSettingsAndLocaleMarker() {
        val prefs = FakeSharedPreferences().apply {
            put(AppLocaleController.LOCALE_PREF_KEY, "ar")
            put(AppLocaleController.APPLIED_LOCALE_PREF_KEY, "ar")
            failNextDiskWrite = true
        }
        val before = prefs.all
        val result = BackupRestore.reset(prefs) { error("No component changes before commit") }
        assertTrue(result.rollbackAttempted)
        assertTrue(result.rollbackSucceeded)
        assertEquals(before, prefs.all)
    }

    @Test fun providerCloseFailureLeavesPreferencesUntouched() {
        val data = BackupFormatV2.encode(mapOf("pref_key_new" to true))
        val stream = object : ByteArrayInputStream(data) {
            override fun close() = throw java.io.IOException("provider close failed")
        }
        val prefs = FakeSharedPreferences().apply { put("pref_key_keep", 7) }
        val result = BackupRestore.performRestore(stream, prefs, emptySet())
        assertEquals(BackupRestore.Status.FAILURE, result.status)
        assertEquals(mapOf("pref_key_keep" to 7), prefs.all)
    }

    @Test fun currentSettingWinsOverHistoricalAliasRegardlessOfOrder() {
        val entries = listOf("pref_key_system_defaultusb" to "mtp", "pref_key_system_usb_default_function" to "charging")
        for (ordered in listOf(entries, entries.reversed())) {
            val normalized = BackupRestore.validateAndNormalizeEntries(ordered.toMap()).first
            assertEquals(mapOf("pref_key_system_defaultusb" to "mtp"), normalized)
            val prefs = FakeSharedPreferences()
            val encoded = BackupFormatV2.encode(ordered.toMap())
            val result = BackupRestore.performRestore(encoded.inputStream(), prefs, emptySet())
            assertTrue(result.isSuccess)
            assertEquals("mtp", prefs.getString("pref_key_system_defaultusb", null))
            assertFalse(prefs.contains("pref_key_system_usb_default_function"))
        }
    }

    @Test
    fun generateBackupFilenameHasR13Prefix() {
        val filename = BackupRestore.generateBackupFilename()
        assertTrue(filename.startsWith("r13bak_"))
        assertEquals("r13bak_".length + 10, filename.length)
    }

    @Test
    fun decodeLegacyBackupAcceptsHashMap() {
        val map = HashMap<String, Any?>()
        map["pref_key_enabled"] = true
        map["pref_key_count"] = 7
        val decoded = BackupRestore.decodeLegacyBackup(serialize(map))
        assertEquals(true, decoded["pref_key_enabled"])
        assertEquals(7, decoded["pref_key_count"])
    }

    @Test
    fun restoreV2MigratesUsbAliasAndRollsBackOnCommitFailure() {
        val source = FakeSharedPreferences()
        source.put("pref_key_system_usb_default_function", "mtp")
        source.put("pref_key_system_netspeed_boldfont", true)
        val encoded = ByteArrayOutputStream()
        BackupRestore.performBackup(source) { encoded }

        val dest = FakeSharedPreferences()
        dest.put("pref_key_keep", "old")
        dest.failNextDiskWrite = true
        val result = BackupRestore.performRestore(
            ByteArrayInputStream(encoded.toByteArray()),
            dest,
            emptySet(),
            null,
        )
        assertEquals(BackupRestore.Status.FAILURE, result.status)
        assertTrue(result.rollbackAttempted)
        assertTrue(result.rollbackSucceeded)
        assertEquals("old", dest.getString("pref_key_keep", null))
    }

    @Test
    fun restoreV2WritesMigratedKeysAndSanitizesApps() {
        val source = FakeSharedPreferences()
        source.put("pref_key_system_usb_default_function", "charging")
        source.put("pref_key_demo_apps", HashSet(listOf("com.installed", "com.missing")))
        val encoded = ByteArrayOutputStream()
        BackupRestore.performBackup(source) { encoded }

        val dest = FakeSharedPreferences()
        dest.put("pref_key_keep", "gone")
        val result = BackupRestore.performRestore(
            ByteArrayInputStream(encoded.toByteArray()),
            dest,
            setOf("com.installed"),
            { true },
        )
        assertEquals(BackupRestore.Status.SUCCESS, result.status)
        assertEquals("charging", dest.getString("pref_key_system_defaultusb", null))
        assertFalse(dest.contains("pref_key_keep"))
        assertEquals(setOf("com.installed"), dest.getStringSet("pref_key_demo_apps", emptySet()))
        assertTrue(result.migrated >= 1)
        assertTrue(result.appSelectionsSanitized >= 1)
    }

    @Test
    fun restoreLegacyObjectOutputStreamBackup() {
        val map = HashMap<String, Any?>()
        map["pref_key_foo"] = true
        map["pref_key_name"] = "a13"
        val dest = FakeSharedPreferences()
        dest.put("pref_key_old", 1)
        val result = BackupRestore.performRestore(
            ByteArrayInputStream(serialize(map)),
            dest,
            emptySet(),
            { true },
        )
        assertEquals(BackupRestore.Status.SUCCESS, result.status)
        assertEquals(true, dest.getBoolean("pref_key_foo", false))
        assertEquals("a13", dest.getString("pref_key_name", null))
        assertFalse(dest.contains("pref_key_old"))
    }

    @Test
    fun filterBackupEntriesOmitsRuntimeMarkers() {
        val prefs = FakeSharedPreferences()
        prefs.put("pref_key_foo", true)
        prefs.put("pref_key_miuizer_locale_applied", "en")
        prefs.put("pref_key_miuizer_synced_from_lsposed", true)
        val filtered = BackupRestore.filterBackupEntries(prefs)
        assertTrue(filtered.containsKey("pref_key_foo"))
        assertFalse(filtered.containsKey("pref_key_miuizer_locale_applied"))
        assertFalse(filtered.containsKey("pref_key_miuizer_synced_from_lsposed"))
    }

    private fun serialize(value: Any): ByteArray {
        val output = ByteArrayOutputStream()
        ObjectOutputStream(output).use { it.writeObject(value) }
        return output.toByteArray()
    }
}

class AppSelectionSanitizerTest {

    @Test
    fun sanitizeRestoredEntriesDropsMissingPackages() {
        val entries = mapOf<String, Any?>(
            "pref_key_demo_apps" to setOf("com.keep", "com.gone"),
            "pref_key_demo_app" to "com.gone|Main",
        )
        val result = AppSelectionSanitizer.sanitizeRestoredEntries(entries, setOf("com.keep"))
        assertEquals(setOf("com.keep"), result.entries["pref_key_demo_apps"])
        assertFalse(result.entries.containsKey("pref_key_demo_app"))
        assertTrue(result.changedPrimaryCount >= 1)
    }
}
