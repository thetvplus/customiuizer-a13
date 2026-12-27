package tv.withaibuild.customiuizer.utils

import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

@Suppress("UNCHECKED_CAST")
class PrefMap<K : Any, V : Any> {

    private data class CachedInt(val raw: String, val value: Int?)

    private val parsedIntCache = ConcurrentHashMap<K, CachedInt>()
    private val state = AtomicReference<Map<K, V>>(emptyMap())

    /** Immutable process-local snapshot. Storage prefixes are stripped at publication. */
    fun asMap(): Map<K, V> = state.get()

    val size: Int
        get() = state.get().size

    val keys: Set<K>
        get() = state.get().keys

    /** Atomically replace the entire snapshot. Readers see only the old or the new map. */
    fun replaceSnapshot(map: Map<out K?, V?>) {
        if (map.isEmpty()) return clear()
        val old = state.get()
        if (map == old) return
        // A remote clear/restore can report a full, unchanged set of storage keys.
        // Require a uniform prefix so two aliases cannot hide a missing entry.
        if (old.size == map.size && map.all { (key, value) ->
                key is String && key.startsWith("pref_key_") && value != null && old[normalizedKey(key)] == value
            }) return
        val next = HashMap<K, V>(map.size * 4 / 3 + 1)
        for ((key, value) in map) {
            if (key != null && value != null) next[normalizedKey(key)] = freeze(value)
        }
        if (next != old) {
            state.set(Collections.unmodifiableMap(next))
            parsedIntCache.clear()
        }
    }

    // SharedPreferences sets may belong to the provider. Never expose a mutable alias.
    private fun freeze(value: V): V {
        if (value !is Set<*>) return value
        val strings = value.filterIsInstanceTo(LinkedHashSet<String>(value.size))
        return Collections.unmodifiableSet(strings) as V
    }

    private fun normalizedKey(key: K): K = if (key is String) normalizeKey(key) as K else key

    fun getObject(key: String, defValue: Any?): Any? {
        val normalized = normalizeKey(key) as K
        return state.get()[normalized] ?: defValue
    }

    fun getInt(key: String, defValue: Int): Int = preferenceInt(getObject(key, null), defValue)

    fun getLong(key: String, defValue: Long): Long {
        val snap = state.get()
        val normalized = normalizeKey(key) as K
        return when (val value = snap[normalized]) {
            null -> defValue
            is Long -> value
            is Number -> value.toLong()
            is String -> value.toLongOrNull() ?: defValue
            else -> defValue
        }
    }

    fun getString(key: String, defValue: String): String {
        val snap = state.get()
        val normalized = normalizeKey(key) as K
        return when (val value = snap[normalized]) {
            null -> defValue
            is String -> value
            else -> defValue
        }
    }

    fun getStringAsInt(key: String, defValue: Int): Int {
        val snap = state.get()
        val normalized = normalizeKey(key) as K
        val value = snap[normalized] ?: return defValue
        if (value is Number) return value.toInt()
        if (value !is String) return defValue

        val cached = parsedIntCache[normalized]
        if (cached != null && cached.raw == value) return cached.value ?: defValue

        val parsed = value.toIntOrNull()
        parsedIntCache[normalized] = CachedInt(value, parsed)
        return parsed ?: defValue
    }

    fun getStringSet(key: String): Set<String> =
        getObject(key, null) as? Set<String> ?: emptySet()

    fun getBoolean(key: String): Boolean {
        return getBoolean(key, false)
    }

    fun getBoolean(key: String, defValue: Boolean): Boolean {
        val snap = state.get()
        val normalized = normalizeKey(key) as K
        return when (val value = snap[normalized]) {
            null -> defValue
            is Boolean -> value
            "true", "1" -> true
            "false", "0" -> false
            else -> defValue
        }
    }

    /** Both storage and short keys address the same entry. */
    operator fun get(key: K): V? = state.get()[normalizedKey(key)]

    /** Map-style write. */
    operator fun set(key: K, value: V) {
        put(key, value)
    }

    fun put(key: K, value: V): V? = update(normalizedKey(key), value)

    fun remove(key: K): V? = update(normalizedKey(key), null)

    private fun update(key: K, value: V?): V? {
        if (value is Set<*>) {
            val previous = state.get()[key]
            if (previous == value) return previous
        }
        val frozen = value?.let(::freeze)
        while (true) {
            val old = state.get()
            val previous = old[key]
            if (previous == frozen) return previous
            val next = HashMap(old)
            if (frozen == null) next.remove(key) else next[key] = frozen
            if (state.compareAndSet(old, Collections.unmodifiableMap(next))) {
                parsedIntCache.remove(key)
                return previous
            }
        }
    }

    fun putAll(from: Map<out K, V>) {
        if (from.isEmpty()) return
        val changes = HashMap<K, V>(from.size)
        for ((key, value) in from) changes[normalizedKey(key)] = freeze(value)
        while (true) {
            val old = state.get()
            if (changes.all { (key, value) -> old[key] == value }) return
            val next = HashMap(old)
            next.putAll(changes)
            if (state.compareAndSet(old, Collections.unmodifiableMap(next))) {
                for (key in changes.keys) parsedIntCache.remove(key)
                return
            }
        }
    }

    fun clear() {
        state.set(emptyMap())
        parsedIntCache.clear()
    }

    fun containsKey(key: K): Boolean = state.get().containsKey(normalizedKey(key))

    /** Kotlin `in` operator. Normalizes string keys. */
    operator fun contains(key: K): Boolean = containsKey(key)

    private fun normalizeKey(key: String): String = key.removePrefix("pref_key_")
}

internal fun preferenceInt(value: Any?, default: Int): Int = when (value) {
    is Number -> value.toInt()
    is String -> value.toIntOrNull() ?: default
    else -> default
}
