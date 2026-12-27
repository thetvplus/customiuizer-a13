package tv.withaibuild.customiuizer.utils

import android.content.SharedPreferences
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PreferenceBootstrapTest {

    private val snapshot = PrefMap<String, Any>()
    private val fake = FakeSharedPreferences()

    private fun bootstrap(): PreferenceBootstrap {
        return PreferenceBootstrap({ fake }, "test_remote", snapshot)
    }

    @Test
    fun initialStateIsUninitialized() {
        val bootstrap = bootstrap()
        assertEquals(PreferenceBootstrap.State.UNINITIALIZED, bootstrap.state)
        assertNull(bootstrap.remotePreferences)
        assertFalse(bootstrap.isLoaded)
    }

    @Test
    fun nullRemoteGoesUnavailable() {
        val bootstrap = PreferenceBootstrap({ null }, "test", snapshot)
        assertEquals(PreferenceBootstrap.State.UNAVAILABLE, bootstrap.start())
        assertEquals("resolve_remote_null", bootstrap.lastFailureStage)
        assertEquals(PreferenceBootstrap.State.UNAVAILABLE, bootstrap.state)
    }

    @Test
    fun throwingProviderGoesUnavailable() {
        val error = RuntimeException("provider")
        val bootstrap = PreferenceBootstrap({ throw error }, "test", snapshot)
        assertEquals(PreferenceBootstrap.State.UNAVAILABLE, bootstrap.start())
        assertEquals("resolve_remote", bootstrap.lastFailureStage)
        assertSame(error, bootstrap.lastError)
    }

    @Test
    fun firstGetAllThrowsGoesUnavailable() {
        fake.setGetAllException(RuntimeException("getAll"))
        val bootstrap = bootstrap()
        assertEquals(PreferenceBootstrap.State.UNAVAILABLE, bootstrap.start())
        assertEquals("startup_getAll", bootstrap.lastFailureStage)
    }

    @Test
    fun listenerRegistrationFailureWithNonEmptyStaysSnapshotPendingListener() {
        fake.set(mapOf("pref_key_foo" to true, "pref_key_bar" to 42))
        fake.setRegisterException(RuntimeException("register"))
        val bootstrap = bootstrap()
        assertEquals(PreferenceBootstrap.State.SNAPSHOT_PENDING_LISTENER, bootstrap.start())
        assertFalse(bootstrap.isLoaded)
        assertFalse(bootstrap.isWatcherRegistered)
        assertEquals("register_listener", bootstrap.lastFailureStage)
        assertTrue(snapshot.getBoolean("foo"))
        assertEquals(42, snapshot.getInt("bar", 0))
    }

    @Test
    fun listenerRegistrationFailureWithEmptyStaysSnapshotPendingListener() {
        fake.setRegisterException(RuntimeException("register"))
        val bootstrap = bootstrap()
        assertEquals(PreferenceBootstrap.State.SNAPSHOT_PENDING_LISTENER, bootstrap.start())
        assertFalse(bootstrap.isLoaded)
        assertEquals(0, snapshot.size)
        assertEquals(0, fake.activeListenerCount)
    }

    @Test
    fun listenerRegisteredAtMostOnce() {
        fake.set(mapOf("k1" to true))
        val bootstrap = bootstrap()
        assertEquals(PreferenceBootstrap.State.LOADED, bootstrap.start())
        assertTrue(bootstrap.isWatcherRegistered)

        assertEquals(PreferenceBootstrap.State.LOADED, bootstrap.start())
        assertEquals(1, fake.registerAttemptCount)
        assertEquals(1, fake.activeListenerCount)
        assertEquals(0, fake.unregisterCount)
    }

    @Test
    fun emptySnapshotWithActiveListenerIsValid() {
        val bootstrap = bootstrap()
        assertEquals(PreferenceBootstrap.State.VALID_EMPTY, bootstrap.start())
        assertTrue(bootstrap.isLoaded)
        assertTrue(bootstrap.isWatcherRegistered)
        assertEquals(1, bootstrap.emptyConfirmations)
    }

    @Test
    fun nonEmptyWatchedSnapshotIsLoaded() {
        fake.set(mapOf("pref_key_foo" to true, "pref_key_bar" to 42))
        val bootstrap = bootstrap()
        assertEquals(PreferenceBootstrap.State.LOADED, bootstrap.start())
        assertTrue(bootstrap.snapshot.getBoolean("foo", false))
        assertEquals(42, bootstrap.snapshot.getInt("bar", 0))
    }

    @Test
    fun registrationChangeIsCapturedWithOneRead() {
        val key = "pref_key_foo"
        fake.put(key, "old")
        val reads = mutableListOf<Any?>()
        val remote = object : SharedPreferences by fake {
            override fun getAll() = fake.all.also { reads.add(it[key]) }
        }
        fake.beforeRegister = { fake.put(key, "new") }
        val bootstrap = PreferenceBootstrap({ remote }, "test", snapshot)

        assertEquals(PreferenceBootstrap.State.LOADED, bootstrap.start())
        assertEquals(listOf("new"), reads)
        assertEquals("new", snapshot.getString("foo", ""))
    }

    @Test
    fun readFailureDoesNotPublishAndRetryReusesListener() {
        fake.put("foo", "old")
        val error = IllegalStateException("startup read")
        fake.beforeRegister = { fake.setGetAllException(error) }
        val bootstrap = bootstrap()
        assertEquals(PreferenceBootstrap.State.UNAVAILABLE, bootstrap.start())
        assertSame(error, bootstrap.lastError)
        assertEquals("startup_getAll", bootstrap.lastFailureStage)
        assertEquals(0, snapshot.size)
        assertEquals(1, fake.activeListenerCount)

        fake.setGetAllException(null)
        assertEquals(PreferenceBootstrap.State.LOADED, bootstrap.start())
        assertEquals("old", snapshot.getString("foo", ""))
        assertEquals(1, fake.registerAttemptCount)
    }

    @Test
    fun concurrentStartIsIdempotent() {
        fake.set(mapOf("pref_key_foo" to true))
        val bootstrap = bootstrap()
        runConcurrently(4) {
            assertEquals(PreferenceBootstrap.State.LOADED, bootstrap.start())
        }
        assertTrue(bootstrap.isWatcherRegistered)
        assertEquals(1, bootstrap.attempts)
        assertEquals(1, fake.registerAttemptCount)
        assertEquals(1, fake.activeListenerCount)
    }

    @Test
    fun listenerGetAllExceptionDoesNotPropagate() {
        fake.set(mapOf("pref_key_foo" to true))
        val bootstrap = bootstrap()
        bootstrap.start()

        fake.setGetAllException(RuntimeException("listener_getAll"))
        fake.put("pref_key_foo", false)

        // Snapshot must not have been corrupted or updated with a stale value.
        assertTrue(snapshot.getBoolean("foo", false))
    }

    @Test
    fun preferenceRemovalUpdatesSnapshot() {
        fake.set(mapOf("pref_key_foo" to true, "pref_key_bar" to 1))
        val bootstrap = bootstrap()
        bootstrap.start()

        fake.remove("pref_key_foo")

        assertFalse(snapshot.containsKey("foo"))
        assertEquals("bar should remain; keys=${snapshot.keys}", 1, snapshot.getInt("bar", 0))
    }

    @Test
    fun removingLastKeyTransitionsToValidEmpty() {
        fake.set(mapOf("pref_key_foo" to true))
        val bootstrap = bootstrap()
        bootstrap.start()

        fake.remove("pref_key_foo")

        assertEquals(PreferenceBootstrap.State.VALID_EMPTY, bootstrap.state)
    }

    @Test
    fun addingFirstKeyTransitionsToLoaded() {
        val bootstrap = bootstrap()
        bootstrap.start()
        assertEquals(PreferenceBootstrap.State.VALID_EMPTY, bootstrap.state)

        fake.put("pref_key_foo", true)

        assertEquals(PreferenceBootstrap.State.LOADED, bootstrap.state)
    }

    @Test
    fun attemptsAreCapped() {
        fake.setGetAllException(RuntimeException("broken"))
        val bootstrap = bootstrap()
        repeat(4) { assertEquals(PreferenceBootstrap.State.UNAVAILABLE, bootstrap.start()) }
        assertEquals(3, bootstrap.attempts)
    }

    @Test
    fun startRetriesPendingListener() {
        fake.setRegisterException(RuntimeException("register"))
        val bootstrap = bootstrap()
        assertEquals(PreferenceBootstrap.State.SNAPSHOT_PENDING_LISTENER, bootstrap.start())
        assertFalse(bootstrap.isWatcherRegistered)

        fake.setRegisterException(null)
        assertEquals(PreferenceBootstrap.State.VALID_EMPTY, bootstrap.start())
        assertTrue(bootstrap.isWatcherRegistered)
    }

    @Test
    fun typeChangeFromIntToStringIsSafe() {
        fake.set(mapOf("pref_key_foo" to 42))
        val bootstrap = bootstrap()
        bootstrap.start()
        assertEquals(42, snapshot.getInt("foo", 0))

        fake.put("pref_key_foo", "string")

        assertEquals("string", snapshot.getString("foo", ""))
    }

    @Test
    fun typeChangeFromStringToBooleanIsSafe() {
        fake.set(mapOf("pref_key_foo" to "yes"))
        val bootstrap = bootstrap()
        bootstrap.start()
        assertEquals("yes", snapshot.getString("foo", ""))

        fake.put("pref_key_foo", true)

        assertTrue(snapshot.getBoolean("foo", false))
    }

    @Test
    fun providerOutOfMemoryErrorEscapes() {
        val error = OutOfMemoryError("provider oom")
        val bootstrap = PreferenceBootstrap({ throw error }, "test", snapshot)
        assertSame(error, assertThrows(OutOfMemoryError::class.java) { bootstrap.start() })
        assertEquals(PreferenceBootstrap.State.UNINITIALIZED, bootstrap.state)
    }

    @Test
    fun firstGetAllThreadDeathEscapes() {
        val error = ThreadDeath()
        fake.setGetAllException(error)
        assertSame(error, assertThrows(ThreadDeath::class.java) { bootstrap().start() })
    }

    @Test
    fun listenerRegistrationVirtualMachineErrorEscapes() {
        fake.put("pref_key_foo", true)
        val error = InternalError("registration vm error")
        fake.setRegisterException(error)
        assertSame(error, assertThrows(InternalError::class.java) { bootstrap().start() })
    }

    @Test
    fun wrappedFatalCauseEscapes() {
        val root = OutOfMemoryError("root oom")
        val bootstrap = PreferenceBootstrap({ throw RuntimeException("wrapper", root) }, "test", snapshot)
        assertSame(root, assertThrows(OutOfMemoryError::class.java) { bootstrap.start() })
    }

    @Test
    fun watcherRecoversSnapshotReadWithoutRegisteringTwice() {
        fake.put("feature", true)
        val bootstrap = bootstrap()
        fake.setRegisterException(RuntimeException("register failed"))
        assertEquals(PreferenceBootstrap.State.SNAPSHOT_PENDING_LISTENER, bootstrap.start())
        fake.setRegisterException(null)
        fake.setGetAllException(RuntimeException("startup read failed"))
        bootstrap.start()
        assertEquals(1, fake.registerCount)
        fake.setGetAllException(null)
        assertEquals(PreferenceBootstrap.State.LOADED, bootstrap.start())
        assertEquals(1, fake.registerCount)
    }

    @Test
    fun nullKeyNotificationReplacesWholeSnapshot() {
        fake.put("pref_key_old", true)
        val bootstrap = bootstrap()
        bootstrap.start()
        fake.replaceAndNotifyAll(mapOf("pref_key_new" to 42))
        assertFalse(snapshot.containsKey("old"))
        assertEquals(42, snapshot.getInt("new", 0))
        fake.replaceAndNotifyAll(emptyMap())
        assertEquals(0, snapshot.size)
        assertEquals(PreferenceBootstrap.State.VALID_EMPTY, bootstrap.state)
    }

    @Test
    fun notificationsOnlyIncludeChangedValuesAndRemovedKeys() {
        val initial = mapOf("pref_key_keep" to 1, "pref_key_remove" to 2, "pref_key_edit" to 3)
        fake.set(initial)
        assertTrue(bootstrap().prepare())
        val changed = mutableListOf<String?>()
        ModuleHelper.observePreferenceChange("test.delta") { changed.add(it) }
        try {
            val first = snapshot.asMap()
            fake.put("pref_key_keep", 1)
            fake.remove("pref_key_missing")
            fake.replaceAndNotifyAll(initial)
            assertSame(first, snapshot.asMap())
            assertTrue(changed.isEmpty())
            fake.replaceAndNotifyAll(mapOf("pref_key_keep" to 1, "pref_key_add" to 4, "pref_key_edit" to 5))
            assertEquals(listOf("pref_key_add", "pref_key_edit", "pref_key_remove"), changed.filterNotNull().sorted())
        } finally {
            ModuleHelper.observePreferenceChange("test.delta", null)
        }
    }

    @Test
    fun partiallyRegisteredListenerIsRolledBackBeforeRetry() {
        fake.put("pref_key_feature", true)
        fake.registerFailureAfterSideEffect = RuntimeException("registered then failed")
        val bootstrap = bootstrap()
        assertEquals(PreferenceBootstrap.State.SNAPSHOT_PENDING_LISTENER, bootstrap.start())
        assertEquals(0, fake.activeListenerCount)
        fake.registerFailureAfterSideEffect = null
        assertEquals(PreferenceBootstrap.State.LOADED, bootstrap.start())
        assertEquals(1, fake.activeListenerCount)
    }
}
