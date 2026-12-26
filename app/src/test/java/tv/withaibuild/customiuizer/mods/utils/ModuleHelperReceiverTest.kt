package tv.withaibuild.customiuizer.mods.utils

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.withaibuild.customiuizer.utils.runConcurrently

class ModuleHelperReceiverTest {

    @org.junit.After
    fun clearRegistries() {
        clearCollection("ownedReceivers")
        clearCollection("staleOwnedReceivers")
        clearCollection("moduleReceivers")
        clearCollection("staleModuleReceivers")
    }

    private fun clearCollection(fieldName: String) {
        val field = ModuleHelper::class.java.getDeclaredField(fieldName)
        field.isAccessible = true
        when (val value = field.get(null)) {
            is MutableMap<*, *> -> value.clear()
            is MutableCollection<*> -> value.clear()
            else -> error("Unsupported registry: $fieldName")
        }
    }

    private class TrackableContext : Application() {
        val registeredReceivers = ArrayList<BroadcastReceiver>()
        val unregisteredReceivers = ArrayList<BroadcastReceiver>()

        var failAfterRegister = false
        var afterRegister: (() -> Unit)? = null
        val activeReceivers = HashSet<BroadcastReceiver>()
        var failNextRegister = false
        var failNextUnregister = false
        var oomNextRegister = false

        override fun getApplicationContext(): Context = this

        override fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter?): Intent? {
            return registerReceiver(receiver, filter, null, null, Context.RECEIVER_NOT_EXPORTED)
        }

        override fun registerReceiver(
            receiver: BroadcastReceiver?,
            filter: IntentFilter?,
            flags: Int
        ): Intent? {
            if (oomNextRegister) {
                oomNextRegister = false
                throw OutOfMemoryError("simulated register OOM")
            }
            if (failNextRegister) {
                failNextRegister = false
                throw IllegalStateException("simulated register failure")
            }
            if (receiver != null) {
                registeredReceivers.add(receiver)
                activeReceivers.add(receiver)
            }
            if (failAfterRegister) {
                failAfterRegister = false
                throw IllegalStateException("registered then failed")
            }
            afterRegister?.invoke()
            return Intent("stub")
        }

        override fun unregisterReceiver(receiver: BroadcastReceiver?) {
            if (failNextUnregister) {
                failNextUnregister = false
                throw IllegalStateException("simulated unregister failure")
            }
            if (receiver != null) {
                if (!activeReceivers.remove(receiver)) throw IllegalArgumentException("not registered")
                unregisteredReceivers.add(receiver)
            }
        }
    }

    private class StubReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {}
    }

    private fun intentFilter(action: String) = IntentFilter(action).apply { addAction(action) }

    @Test
    fun moduleReceiver_singleThreadRegistersAndUnregisters() {
        val context = TrackableContext()
        val receiver = StubReceiver()

        val ok = ModuleHelper.registerModuleReceiver(
            context,
            "testKey",
            receiver,
            intentFilter("action"),
            Context.RECEIVER_NOT_EXPORTED
        )

        assertTrue(ok)
        assertEquals(1, context.registeredReceivers.size)

        ModuleHelper.unregisterModuleReceiver("testKey")
        assertEquals(1, context.unregisteredReceivers.size)
        assertTrue(context.unregisteredReceivers.contains(receiver))
    }

    @Test
    fun moduleReceiver_registrationFailureDoesNotLeak() {
        val context = TrackableContext()
        context.failNextRegister = true
        val receiver = StubReceiver()

        val ok = ModuleHelper.registerModuleReceiver(
            context,
            "testKey",
            receiver,
            intentFilter("action"),
            Context.RECEIVER_NOT_EXPORTED
        )

        assertFalse(ok)
        assertEquals(0, context.registeredReceivers.size)
    }

    @Test
    fun moduleReceiver_failedReplacementKeepsPreviousRegistration() {
        val context = TrackableContext()
        val first = StubReceiver()

        assertTrue(
            ModuleHelper.registerModuleReceiver(
                context,
                "testKey",
                first,
                intentFilter("action"),
                Context.RECEIVER_NOT_EXPORTED
            )
        )
        context.failNextRegister = true

        assertFalse(
            ModuleHelper.registerModuleReceiver(
                context,
                "testKey",
                StubReceiver(),
                intentFilter("action"),
                Context.RECEIVER_NOT_EXPORTED
            )
        )
        assertFalse(context.unregisteredReceivers.contains(first))

        ModuleHelper.unregisterModuleReceiver("testKey")
        assertTrue(context.unregisteredReceivers.contains(first))
    }

    @Test
    fun moduleReceiver_registrationRethrowsOutOfMemoryError() {
        val context = TrackableContext().apply { oomNextRegister = true }
        var thrown = false

        try {
            ModuleHelper.registerModuleReceiver(
                context,
                "testKey",
                StubReceiver(),
                intentFilter("action"),
                Context.RECEIVER_NOT_EXPORTED
            )
        } catch (_: OutOfMemoryError) {
            thrown = true
        }

        assertTrue(thrown)
        assertEquals(0, context.registeredReceivers.size)
    }

    @Test
    fun moduleReceiver_replaceOldReceiverOnSameKey() {
        val context = TrackableContext()
        val first = StubReceiver()
        val second = StubReceiver()

        ModuleHelper.registerModuleReceiver(
            context,
            "testKey",
            first,
            intentFilter("action"),
            Context.RECEIVER_NOT_EXPORTED
        )
        ModuleHelper.registerModuleReceiver(
            context,
            "testKey",
            second,
            intentFilter("action"),
            Context.RECEIVER_NOT_EXPORTED
        )

        assertEquals(2, context.registeredReceivers.size)
        assertTrue(context.unregisteredReceivers.contains(first))
        assertFalse(context.unregisteredReceivers.contains(second))

        ModuleHelper.unregisterModuleReceiver("testKey")
        assertTrue(context.unregisteredReceivers.contains(second))
    }

    @Test
    fun moduleReceiver_concurrentSameKeyReplacesLoser() {
        val context = TrackableContext()
        val receivers = List(2) { StubReceiver() }
        runConcurrently(2) { index ->
            assertTrue(ModuleHelper.registerModuleReceiver(
                context, "raceKey", receivers[index], intentFilter("action"), Context.RECEIVER_NOT_EXPORTED
            ))
        }
        val order = context.registeredReceivers
        assertEquals(2, order.size)
        assertEquals(receivers.toSet(), order.toSet())
        assertEquals(listOf(order.first()), context.unregisteredReceivers)
        assertEquals(setOf(order.last()), context.activeReceivers)

        ModuleHelper.unregisterModuleReceiver("raceKey")
        assertEquals(order, context.unregisteredReceivers)
        assertTrue(context.activeReceivers.isEmpty())
    }

    @Test
    fun ownedReceiver_sameOwnerReplacesOldReceiver() {
        val context = TrackableContext()
        val owner = Any()
        val first = StubReceiver()
        val second = StubReceiver()

        ModuleHelper.registerOwnedReceiver(
            context,
            owner,
            "testKey",
            first,
            intentFilter("action"),
            Context.RECEIVER_NOT_EXPORTED
        )
        ModuleHelper.registerOwnedReceiver(
            context,
            owner,
            "testKey",
            second,
            intentFilter("action"),
            Context.RECEIVER_NOT_EXPORTED
        )

        assertEquals(2, context.registeredReceivers.size)
        assertTrue(context.unregisteredReceivers.contains(first))
        assertFalse(context.unregisteredReceivers.contains(second))
    }

    @Test
    fun ownedReceiver_differentOwnersCoexistForSameKey() {
        val context = TrackableContext()
        val owner1 = Any()
        val owner2 = Any()
        val first = StubReceiver()
        val second = StubReceiver()

        ModuleHelper.registerOwnedReceiver(
            context,
            owner1,
            "testKey",
            first,
            intentFilter("action"),
            Context.RECEIVER_NOT_EXPORTED
        )
        ModuleHelper.registerOwnedReceiver(
            context,
            owner2,
            "testKey",
            second,
            intentFilter("action"),
            Context.RECEIVER_NOT_EXPORTED
        )

        assertEquals(2, context.registeredReceivers.size)
        assertEquals(0, context.unregisteredReceivers.size)

        ModuleHelper.unregisterOwnedReceiver("testKey", owner1)
        assertEquals(1, context.unregisteredReceivers.size)
        assertTrue(context.unregisteredReceivers.contains(first))
    }

    @Test
    fun ownedReceiver_registrationFailureDoesNotLeak() {
        val context = TrackableContext()
        context.failNextRegister = true
        val owner = Any()
        val receiver = StubReceiver()

        val ok = ModuleHelper.registerOwnedReceiver(
            context,
            owner,
            "testKey",
            receiver,
            intentFilter("action"),
            Context.RECEIVER_NOT_EXPORTED
        )

        assertFalse(ok)
        assertEquals(0, context.registeredReceivers.size)
    }

    @Test
    fun ownedReceiver_failedReplacementKeepsPreviousRegistration() {
        val context = TrackableContext()
        val owner = Any()
        val first = StubReceiver()

        assertTrue(
            ModuleHelper.registerOwnedReceiver(
                context,
                owner,
                "testKey",
                first,
                intentFilter("action"),
                Context.RECEIVER_NOT_EXPORTED
            )
        )
        context.failNextRegister = true

        assertFalse(
            ModuleHelper.registerOwnedReceiver(
                context,
                owner,
                "testKey",
                StubReceiver(),
                intentFilter("action"),
                Context.RECEIVER_NOT_EXPORTED
            )
        )
        assertFalse(context.unregisteredReceivers.contains(first))

        ModuleHelper.unregisterOwnedReceiver("testKey", owner)
        assertTrue(context.unregisteredReceivers.contains(first))
    }

    @Test
    fun ownedReceiver_unregisterRemovesEmptyBucket() {
        val context = TrackableContext()
        val owner = Any()

        ModuleHelper.registerOwnedReceiver(
            context,
            owner,
            "detachKey",
            StubReceiver(),
            intentFilter("action"),
            Context.RECEIVER_NOT_EXPORTED
        )
        ModuleHelper.unregisterOwnedReceiver("detachKey", owner)

        assertTrue(emptyOwnedBucket("detachKey"))
        assertEquals(1, context.unregisteredReceivers.size)
    }

    @Test
    fun ownedReceiver_concurrentRegisterAndUnregisterIsSafe() {
        val context = TrackableContext()
        val owner = Any()
        val receiver = StubReceiver()
        runConcurrently(
            {
                assertTrue(ModuleHelper.registerOwnedReceiver(
                    context, owner, "raceKey", receiver, intentFilter("action"), Context.RECEIVER_NOT_EXPORTED
                ))
            },
            { ModuleHelper.unregisterOwnedReceiver("raceKey", owner) }
        )
        // When unregister ran first, the registration is still live. Either order must release it once.
        ModuleHelper.unregisterOwnedReceiver("raceKey", owner)
        assertEquals(listOf(receiver), context.registeredReceivers)
        assertEquals(listOf(receiver), context.unregisteredReceivers)
        assertTrue(context.activeReceivers.isEmpty())
        assertTrue(emptyOwnedBucket("raceKey"))
    }

    @Test
    fun staleModuleReceiver_failedUnregisterIsDrainedByNextRegister() {
        val context = TrackableContext()
        val receiver = StubReceiver()

        ModuleHelper.registerModuleReceiver(
            context,
            "staleKey",
            receiver,
            intentFilter("action"),
            Context.RECEIVER_NOT_EXPORTED
        )

        context.failNextUnregister = true
        ModuleHelper.unregisterModuleReceiver("staleKey")

        context.failNextUnregister = false
        ModuleHelper.registerModuleReceiver(
            context,
            "staleKey",
            StubReceiver(),
            intentFilter("action"),
            Context.RECEIVER_NOT_EXPORTED
        )

        assertEquals(1, context.unregisteredReceivers.size)
        assertEquals(2, context.registeredReceivers.size)
    }

    private fun emptyOwnedBucket(key: String): Boolean {
        val field = ModuleHelper::class.java.getDeclaredField("ownedReceivers")
        field.isAccessible = true
        val map = field.get(null) as MutableMap<*, *>
        return !map.containsKey(key)
    }

    private fun staleMapContains(fieldName: String, key: String): Boolean {
        val field = ModuleHelper::class.java.getDeclaredField(fieldName)
        field.isAccessible = true
        val map = field.get(null) as MutableMap<*, *>
        if (!map.containsKey(key)) return false
        val deque = map[key] as? Collection<*> ?: return false
        return !deque.isEmpty()
    }

    @Test
    fun moduleReceiver_partialRegistrationIsRolledBackAndOldReceiverSurvives() {
        val context = TrackableContext()
        val old = StubReceiver()
        val replacement = StubReceiver()
        assertTrue(ModuleHelper.registerModuleReceiver(context, "partial", old, intentFilter("a"), Context.RECEIVER_NOT_EXPORTED))
        context.failAfterRegister = true
        assertFalse(ModuleHelper.registerModuleReceiver(context, "partial", replacement, intentFilter("a"), Context.RECEIVER_NOT_EXPORTED))
        assertEquals(setOf(old), context.activeReceivers)
        assertTrue(context.unregisteredReceivers.contains(replacement))
        ModuleHelper.unregisterModuleReceiver("partial")
        assertTrue(context.activeReceivers.isEmpty())
    }

    @Test
    fun ownedReceiver_partialRegistrationIsRolledBack() {
        val context = TrackableContext()
        context.failAfterRegister = true
        assertFalse(ModuleHelper.registerOwnedReceiver(context, Any(), "partial-owned", StubReceiver(), intentFilter("a"), Context.RECEIVER_NOT_EXPORTED))
        assertTrue(context.activeReceivers.isEmpty())
    }

    @Test
    fun ownedReceiver_reentrantUnregisterCannotLeaveAnUntrackedReceiver() {
        val context = TrackableContext()
        val owner = Any()
        val key = "reentrant"
        assertTrue(ModuleHelper.registerOwnedReceiver(context, owner, key, StubReceiver(), intentFilter("a"), Context.RECEIVER_NOT_EXPORTED))
        context.afterRegister = { ModuleHelper.unregisterOwnedReceiver(key, owner) }
        assertFalse(ModuleHelper.registerOwnedReceiver(context, owner, key, StubReceiver(), intentFilter("a"), Context.RECEIVER_NOT_EXPORTED))
        assertTrue(context.activeReceivers.isEmpty())
    }
}
