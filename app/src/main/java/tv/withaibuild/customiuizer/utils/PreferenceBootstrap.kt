package tv.withaibuild.customiuizer.utils

import android.content.SharedPreferences
import android.content.SharedPreferences.OnSharedPreferenceChangeListener
import java.util.function.Function
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.RuntimeFatality
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers

/** A stable remote snapshot requires a second read after registering the listener. */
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

    private fun ready() = current == State.LOADED || current == State.VALID_EMPTY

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
        val first = prefs?.let { readAll(it, "first_getAll") }
        if (first == null) {
            current = State.UNAVAILABLE
        } else if (!ensureListenerLocked(prefs)) {
            publish(first)
            current = State.SNAPSHOT_PENDING_LISTENER
        } else {
            val second = readAll(prefs, "second_getAll")
            if (second == null) {
                current = State.UNAVAILABLE
            } else {
                publish(second)
                current = if (second.isEmpty()) State.VALID_EMPTY else State.LOADED
                if (second.isEmpty()) emptyReads++
            }
        }
        current
    }

    fun ensureWatcher(): State = synchronized(lock) {
        if (listener != null && ready()) return current
        val prefs = remote ?: return start()
        if (!ensureListenerLocked(prefs)) return current
        val values = readAll(prefs, "ensureWatcher_getAll") ?: return current
        publish(values)
        current = if (values.isEmpty()) State.VALID_EMPTY else State.LOADED
        current
    }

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
        val changed = synchronized(lock) {
            if (!ready() && current != State.SNAPSHOT_PENDING_LISTENER) return
            val values = readAll(prefs, "listener_getAll") ?: return
            val keys = if (key == null) {
                // clear() can remove old keys and restore new ones in one transaction.
                val previous = HashSet(snapshot.keys)
                publish(values)
                previous.addAll(snapshot.keys)
                previous
            } else {
                val value = values[key]
                if (value == null) snapshot.remove(key) else snapshot[key] = value
                null
            }
            if (listener != null) current = if (snapshot.size == 0) State.VALID_EMPTY else State.LOADED
            keys
        }
        if (changed != null) changed.forEach(::notifyPreferenceChanged)
        else if (key != null) notifyPreferenceChanged(key)
    }

    private fun notifyPreferenceChanged(key: String) {
        if (key != "pref_key_systemui_restart_time") ModuleHelper.handlePreferenceChanged(key)
    }

    private fun publish(source: Map<String?, *>) {
        if (source.isEmpty()) return snapshot.clear()
        val values = HashMap<String, Any>(source.size)
        for ((key, value) in source) {
            if (key == null || value == null) continue
            values[if (key.startsWith("pref_key_")) key else "pref_key_$key"] = value
        }
        snapshot.replaceSnapshot(values)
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
