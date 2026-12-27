package tv.withaibuild.customiuizer.utils

import android.content.SharedPreferences
import android.content.SharedPreferences.OnSharedPreferenceChangeListener
import java.util.function.Function
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.RuntimeFatality
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers

/** Register first so a single read also covers changes made during registration. */
class PreferenceBootstrap(
    private val provider: Function<String, SharedPreferences?>,
    private val name: String,
    val snapshot: PrefMap<String, Any>
) {
    enum class State {
        UNINITIALIZED, UNAVAILABLE, SNAPSHOT_PENDING_LISTENER, LOADED, VALID_EMPTY
    }

    private val lock = Any()
    private var remote: SharedPreferences? = null
    // SharedPreferences may only hold a weak reference to this listener.
    private var listener: OnSharedPreferenceChangeListener? = null
    private var current = State.UNINITIALIZED
    private var starts = 0
    private var emptyReads = 0
    private var failureStage: String? = null
    private var failure: Throwable? = null

    val state get() = synchronized(lock) { current }
    val isLoaded get() = synchronized(lock) { ready() }
    val isWatcherRegistered get() = synchronized(lock) { listener != null }
    val remotePreferences get() = synchronized(lock) { remote }
    val attempts get() = synchronized(lock) { starts }
    val emptyConfirmations get() = synchronized(lock) { emptyReads }
    val lastFailureStage get() = synchronized(lock) { failureStage }
    val lastError get() = synchronized(lock) { failure }

    private fun ready(state: State = current) = state == State.LOADED || state == State.VALID_EMPTY

    fun resolveRemote(): SharedPreferences? = synchronized(lock) { resolveLocked() }

    private fun resolveLocked(): SharedPreferences? {
        remote?.let { return it }
        val prefs = try {
            provider.apply(name)
        } catch (t: Throwable) {
            RuntimeFatality.throwIfFatal(t)
            recordFailure("resolve_remote", t)
            return null
        }
        if (prefs == null) recordFailure("resolve_remote_null", null)
        remote = prefs
        return prefs
    }

    fun start(): State = synchronized(lock) {
        if (ready() || starts >= MAX_ATTEMPTS) return current
        starts++
        val prefs = resolveLocked()
        val watching = prefs != null && ensureListenerLocked(prefs)
        val values = prefs?.let { readAll(it, "startup_getAll") }
        if (values == null) {
            current = State.UNAVAILABLE
        } else {
            snapshot.replaceSnapshot(values)
            current = when {
                !watching -> State.SNAPSHOT_PENDING_LISTENER
                snapshot.size != 0 -> State.LOADED
                else -> {
                    emptyReads++
                    State.VALID_EMPTY
                }
            }
        }
        current
    }

    /** Retry transient provider failures before any installer claims the process. */
    fun prepare(): Boolean = ready(start()) || ready(start())

    private fun readAll(prefs: SharedPreferences, stage: String): Map<String?, *>? {
        val values: Map<String?, *>? = try {
            prefs.all
        } catch (t: Throwable) {
            RuntimeFatality.throwIfFatal(t)
            recordFailure(stage, t)
            return null
        }
        if (values == null) recordFailure("${stage}_null", null)
        return values
    }

    private fun ensureListenerLocked(prefs: SharedPreferences): Boolean {
        if (listener != null) return true
        val callback = OnSharedPreferenceChangeListener { source, key ->
            ModuleHelper.guarded("PreferenceBootstrap.onPreferenceChanged") { onPreferenceChanged(source, key) }
        }
        try {
            prefs.registerOnSharedPreferenceChangeListener(callback)
            listener = callback
            return true
        } catch (t: Throwable) {
            rollbackListener(prefs, callback)
            RuntimeFatality.throwIfFatal(t)
            recordFailure("register_listener", t)
            return false
        }
    }

    private fun rollbackListener(prefs: SharedPreferences, callback: OnSharedPreferenceChangeListener) {
        try {
            prefs.unregisterOnSharedPreferenceChangeListener(callback)
        } catch (cleanup: Throwable) {
            RuntimeFatality.throwIfFatal(cleanup)
            XposedHelpers.log("PreferenceBootstrap listener rollback failed", cleanup)
        }
    }

    private fun onPreferenceChanged(prefs: SharedPreferences, key: String?) {
        val previous: Map<String, Any>
        val next: Map<String, Any>
        synchronized(lock) {
            if (!ready()) return
            val values = readAll(prefs, "listener_getAll") ?: return
            previous = snapshot.asMap()
            if (key == null) {
                snapshot.replaceSnapshot(values)
            } else {
                val value = values[key]
                if (value == null) snapshot.remove(key) else snapshot[key] = value
            }
            next = snapshot.asMap()
            if (previous === next) return
            current = if (next.isEmpty()) State.VALID_EMPTY else State.LOADED
        }
        if (key != null) return notifyPreferenceChanged(key)
        // A single clear/restore may remove, modify and add keys. Notify outside the lock.
        for ((name, value) in previous) if (next[name] != value) notifyPreferenceChanged(name)
        for (name in next.keys) if (name !in previous) notifyPreferenceChanged(name)
    }

    private fun notifyPreferenceChanged(key: String) {
        val stored = if (key.startsWith("pref_key_")) key else "pref_key_$key"
        if (stored != "pref_key_systemui_restart_time") ModuleHelper.handlePreferenceChanged(stored)
    }

    private fun recordFailure(stage: String, error: Throwable?) {
        failureStage = stage
        failure = error
        val message = "PreferenceBootstrap failed at $stage"
        if (error == null) XposedHelpers.log(message) else XposedHelpers.log(message, error)
    }

    private companion object {
        const val MAX_ATTEMPTS = 3
    }
}
