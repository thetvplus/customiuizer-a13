package tv.withaibuild.customiuizer.mods.utils

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.drawable.Drawable
import android.os.UserHandle
import android.provider.Settings
import android.text.format.DateFormat
import androidx.core.net.toUri
import io.github.libxposed.api.XposedModuleInterface
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.R
import tv.withaibuild.customiuizer.mods.GlobalActions
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.CustomMethodUnhooker
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.MethodHook
import tv.withaibuild.customiuizer.mods.utils.RuntimeFatality.throwIfFatal
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers.log
import tv.withaibuild.customiuizer.utils.HookUtils
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedDeque
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CopyOnWriteArraySet

// Only the device-protected package context lives for the process. Never cache a host Activity or configuration.
@SuppressLint("StaticFieldLeak")
internal var modulePackageContext: Context? = null // BRUTAL_ALLOW:STATIC_STRONG_ANDROID_OWNER

object ModuleHelper {
    const val NOT_EXIST_SYMBOL = "ObjectFieldNotExist"
    const val prefsName = "customiuizer_prefs"

    @JvmStatic
    fun hookMethod(method: Method, callback: MethodHook): CustomMethodUnhooker? = try {
        XposedHelpers.doHookMethod(method, callback)
    } catch (t: Throwable) {
        throwIfFatal(t)
        log("Failed to hook ${method.name} method: $t")
        null
    }

    @JvmStatic
    fun findAndHookMethod(className: String, classLoader: ClassLoader?, methodName: String, vararg args: Any?) =
        hookExact(className, classLoader, null, methodName, null, args)

    @JvmStatic
    fun findAndHookMethod(clazz: Class<*>?, methodName: String, vararg args: Any?) =
        clazz?.let { hookExact(it.name, null, it, methodName, null, args) }

    @JvmStatic
    fun findAndHookMethodWithId(className: String, classLoader: ClassLoader?, methodName: String, id: String, vararg args: Any?) =
        hookExact(className, classLoader, null, methodName, id, args)

    @JvmStatic
    fun findAndHookMethodWithId(clazz: Class<*>, methodName: String, id: String, vararg args: Any?) =
        hookExact(clazz.name, null, clazz, methodName, id, args)

    @JvmStatic
    fun findAndHookMethodSilently(className: String, classLoader: ClassLoader?, methodName: String, vararg args: Any?) =
        hookExact(className, classLoader, null, methodName, null, args, silent = true) != null

    @JvmStatic
    fun findAndHookMethodSilently(clazz: Class<*>?, methodName: String, vararg args: Any?) =
        clazz != null && hookExact(clazz.name, null, clazz, methodName, null, args, silent = true) != null

    @JvmStatic
    fun findAndHookConstructor(className: String, classLoader: ClassLoader?, vararg args: Any?) =
        hookExact(className, classLoader, null, null, null, args)

    private fun hookExact(
        className: String, loader: ClassLoader?, clazz: Class<*>?, method: String?, id: String?,
        args: Array<out Any?>, silent: Boolean = false
    ): CustomMethodUnhooker? {
        val recording = HookInstaller.isRecording()
        val operation = if (method == null) HookOperation.EXACT_CONSTRUCTOR else HookOperation.EXACT_METHOD
        var types: List<Class<*>>? = null
        return try {
            val target = clazz ?: resolveClass(className, loader, recording)
            if (recording) {
                types = if (args.size <= 1) emptyList() else List(args.lastIndex) { index ->
                    when (val type = args[index]) {
                        is Class<*> -> type
                        is String -> XposedHelpers.findClass(type, target.classLoader)
                        else -> throw IllegalArgumentException("Invalid parameter type for $className")
                    }
                }
            }
            val handle = if (method == null) {
                XposedHelpers.findAndHookConstructor(target, *args)
            } else {
                XposedHelpers.findAndHookMethodWithId(target, method, id, *args)
            }
            if (types != null) recordCount(className, method, operation, types, if (handle == null) 0 else 1)
            handle
        } catch (t: Throwable) {
            throwIfFatal(t)
            if (types != null) recordHookFailure(className, method, operation, types, t)
            else if (recording && t is XposedHelpers.ClassNotFoundError) {
                HookInstaller.recordClassFailure(className, HookFailureReason.CLASS_NOT_FOUND)
            }
            if (!silent) log("Failed to hook $className.${method ?: "<init>"}: $t")
            null
        }
    }

    @JvmStatic
    fun hookAllConstructors(className: String, classLoader: ClassLoader?, callback: MethodHook) {
        hookAll(className, classLoader, null, null, callback)
    }

    @JvmStatic
    fun hookAllConstructors(hookClass: Class<*>?, callback: MethodHook) {
        if (hookClass != null) hookAll(hookClass.name, null, hookClass, null, callback)
    }

    @JvmStatic
    fun hookAllMethods(className: String, classLoader: ClassLoader?, methodName: String, callback: MethodHook) {
        hookAll(className, classLoader, null, methodName, callback)
    }

    @JvmStatic
    fun hookAllMethods(hookClass: Class<*>?, methodName: String, callback: MethodHook) {
        if (hookClass != null) hookAll(hookClass.name, null, hookClass, methodName, callback)
    }

    @JvmStatic
    fun hookAllMethodsSilently(className: String, classLoader: ClassLoader?, methodName: String, callback: MethodHook) =
        hookAll(className, classLoader, null, methodName, callback, silent = true)

    @JvmStatic
    fun hookAllMethodsSilently(hookClass: Class<*>?, methodName: String, callback: MethodHook) =
        hookClass != null && hookAll(hookClass.name, null, hookClass, methodName, callback, silent = true)

    private fun hookAll(
        className: String, loader: ClassLoader?, clazz: Class<*>?, method: String?, callback: MethodHook,
        silent: Boolean = false
    ): Boolean {
        val recording = HookInstaller.isRecording()
        val operation = if (method == null) HookOperation.ALL_CONSTRUCTORS else HookOperation.ALL_METHODS_BY_NAME
        return try {
            val target = clazz ?: resolveClass(className, loader, recording)
            val handles = if (method == null) {
                XposedHelpers.hookAllConstructors(target, callback)
            } else {
                XposedHelpers.hookAllMethods(target, method, callback)
            }
            if (recording) recordCount(className, method, operation, emptyList(), handles.size)
            if (!silent && handles.isEmpty()) log("No matching $className.${method ?: "<init>"}")
            handles.isNotEmpty()
        } catch (t: Throwable) {
            throwIfFatal(t)
            if (recording) {
                if (t is XposedHelpers.ClassNotFoundError) {
                    HookInstaller.recordClassFailure(className, HookFailureReason.CLASS_NOT_FOUND)
                } else {
                    recordHookFailure(className, method, operation, emptyList(), t)
                }
            }
            if (!silent) log("Failed to hook $className.${method ?: "<init>"}: $t")
            false
        }
    }

    private fun resolveClass(name: String, loader: ClassLoader?, recording: Boolean): Class<*> {
        if (recording && loader != null) HookInstaller.resolveClassIfRecording(name, loader)?.let { return it }
        return XposedHelpers.findClass(name, loader)
    }

    private fun recordCount(
        name: String, method: String?, operation: HookOperation, types: List<Class<*>>, count: Int
    ) {
        if (count > 0) HookInstaller.recordInstall(name, method, operation, types, count)
        else HookInstaller.recordFailure(name, method, operation, types, HookFailureReason.MEMBER_NOT_FOUND)
    }

    private fun recordHookFailure(
        name: String, method: String?, operation: HookOperation, types: List<Class<*>>, t: Throwable
    ) {
        val reason = when {
            t is NoSuchMethodError -> HookFailureReason.MEMBER_NOT_FOUND
            t is XposedHelpers.ClassNotFoundError || t.cause is ClassNotFoundException -> HookFailureReason.CLASS_NOT_FOUND
            else -> HookFailureReason.HOOK_FAILED
        }
        HookInstaller.recordFailure(name, method, operation, types, reason, t.javaClass.name)
    }

    @JvmStatic
    fun proxySystemProperties(method: String, prop: String, value: Int, classLoader: ClassLoader?): Any? =
        XposedHelpers.callStaticMethod(
            XposedHelpers.findClassIfExists("android.os.SystemProperties", classLoader), method, prop, value
        )

    @JvmStatic
    fun getStaticObjectFieldSilently(clazz: Class<*>?, fieldName: String): Any? = try {
        XposedHelpers.getStaticObjectField(clazz, fieldName)
    } catch (t: Throwable) {
        throwIfFatal(t)
        NOT_EXIST_SYMBOL
    }

    @JvmStatic
    fun getObjectFieldSilently(obj: Any?, fieldName: String): Any? = try {
        XposedHelpers.getObjectField(obj, fieldName)
    } catch (t: Throwable) {
        throwIfFatal(t)
        NOT_EXIST_SYMBOL
    }

    // Publish a complete set of framework methods. A failed lookup must be retried.
    private class ActivityThreadMethods(loader: ClassLoader?) {
        private val type = XposedHelpers.findClass("android.app.ActivityThread", loader)
        val application = type.getDeclaredMethod("currentApplication").apply { isAccessible = true }
        val thread = type.getDeclaredMethod("currentActivityThread").apply { isAccessible = true }
        val systemContext = type.getDeclaredMethod("getSystemContext").apply { isAccessible = true }
    }

    @Volatile private var activityThread: ActivityThreadMethods? = null

    @JvmStatic
    @JvmOverloads
    fun findContext(lpparam: XposedModuleInterface.PackageReadyParam? = null): Context? = try {
        val methods = activityThread ?: ActivityThreadMethods(
            lpparam?.classLoader ?: MainModule::class.java.classLoader
        ).also { activityThread = it }
        methods.application.invoke(null) as? Context
            ?: methods.thread.invoke(null)?.let { methods.systemContext.invoke(it) as? Context }
    } catch (t: Throwable) {
        throwIfFatal(t)
        null
    }

    // Only an explicit empty value means "no alarm". A missing or unparseable
    // MIUI setting must leave the platform alarm available to the caller.
    @JvmStatic
    fun getNextMIUIAlarmTime(context: Context): Long {
        try {
            val alarm = Settings.System.getString(context.contentResolver, "next_alarm_clock_formatted") ?: return -1
            if (alarm.isEmpty()) return 0
            val locale = Locale.getDefault()
            val pattern = DateFormat.getBestDateTimePattern(locale, if (DateFormat.is24HourFormat(context)) "EHm" else "Ehma")
            // Parse the weekday independently of local daylight saving transitions.
            val format = SimpleDateFormat(pattern, locale).apply {
                timeZone = TimeZone.getTimeZone("UTC")
                isLenient = false
            }
            val position = ParsePosition(0)
            if (format.parse(alarm, position) == null || position.index != alarm.length) return -1
            val target = format.calendar
            val next = Calendar.getInstance()
            next.clear(Calendar.SECOND)
            next.clear(Calendar.MILLISECOND)
            val minute = next.timeInMillis
            next.add(Calendar.DAY_OF_MONTH, (target[Calendar.DAY_OF_WEEK] - next[Calendar.DAY_OF_WEEK] + 7) % 7)
            next.set(Calendar.HOUR_OF_DAY, target[Calendar.HOUR_OF_DAY])
            next.set(Calendar.MINUTE, target[Calendar.MINUTE])
            if (next.timeInMillis < minute) next.add(Calendar.DAY_OF_MONTH, 7)
            return next.timeInMillis
        } catch (t: Throwable) {
            throwIfFatal(t)
            log(t)
            return -1
        }
    }

    @JvmStatic
    fun openAppInfo(context: Context, pkg: String, user: Int) {
        try {
            val intent = Intent("miui.intent.action.APP_MANAGER_APPLICATION_DETAIL")
                .setPackage("com.miui.securitycenter")
                .putExtra("package_name", pkg)
            if (user != 0) intent.putExtra("miui.intent.extra.USER_ID", user)
            context.startActivity(intent)
            return
        } catch (t: Throwable) {
            throwIfFatal(t)
        }
        try {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$pkg".toUri())
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            if (user == 0) context.startActivity(intent)
            else XposedHelpers.callMethod(context, "startActivityAsUser", intent, XposedHelpers.newInstance(UserHandle::class.java, user))
        } catch (t: Throwable) {
            throwIfFatal(t)
            log(t)
        }
    }

    fun interface PreferenceObserver {
        fun onChange(key: String?)
    }

    fun interface OwnedPreferenceCallback {
        fun onChange(owner: Any, key: String?)
    }

    private class OwnedPreferenceObserver(
        val key: String, owner: Any, observer: PreferenceObserver? = null, val callback: OwnedPreferenceCallback? = null
    ) {
        val ownerRef = WeakReference(owner)
        val observerRef = observer?.let { WeakReference(it) }
    }

    internal val prefObservers = CopyOnWriteArraySet<PreferenceObserver>()
    private val keyedPrefObservers = ConcurrentHashMap<String, PreferenceObserver>()
    private val ownedPrefObservers = CopyOnWriteArrayList<OwnedPreferenceObserver>()

    @JvmStatic
    fun observePreferenceChange(prefObserver: PreferenceObserver?) {
        if (prefObserver != null) prefObservers.add(prefObserver)
    }

    @JvmStatic
    fun observePreferenceChange(key: String, prefObserver: PreferenceObserver?) {
        if (prefObserver == null) keyedPrefObservers.remove(key)
        else keyedPrefObservers[key] = prefObserver
    }

    @JvmStatic
    fun observePreferenceChange(key: String, owner: Any?, prefObserver: PreferenceObserver?) {
        if (owner == null) return observePreferenceChange(key, prefObserver)
        dropOwnedObserver(key, owner)
        if (prefObserver != null) ownedPrefObservers.add(OwnedPreferenceObserver(key, owner, prefObserver))
    }

    @JvmStatic
    fun observeOwnedPreferenceChange(key: String, owner: Any?, callback: OwnedPreferenceCallback?) {
        if (owner == null || callback == null) return
        dropOwnedObserver(key, owner)
        ownedPrefObservers.add(OwnedPreferenceObserver(key, owner, callback = callback))
    }

    @JvmStatic
    fun removePreferenceObserver(key: String, owner: Any?) {
        if (owner == null) keyedPrefObservers.remove(key)
        else dropOwnedObserver(key, owner)
    }

    private fun dropOwnedObserver(key: String?, owner: Any?) {
        ownedPrefObservers.removeIf {
            val current = it.ownerRef.get()
            current == null || it.callback == null && it.observerRef?.get() == null ||
                current === owner && it.key == key
        }
    }

    @JvmStatic
    fun handlePreferenceChanged(key: String?) {
        for (observer in prefObservers) notifyObserver(observer, key)
        for (observer in keyedPrefObservers.values) notifyObserver(observer, key)
        var cleared = false
        for (entry in ownedPrefObservers) {
            val owner = entry.ownerRef.get()
            val observer = entry.observerRef?.get()
            if (owner == null || entry.callback == null && observer == null) {
                cleared = true
                continue
            }
            try {
                if (entry.callback != null) entry.callback.onChange(owner, key)
                else observer?.onChange(key)
            } catch (t: Throwable) {
                throwIfFatal(t)
                log(t)
            }
        }
        if (cleared) dropOwnedObserver(null, null)
    }

    private fun notifyObserver(observer: PreferenceObserver, key: String?) {
        try {
            observer.onChange(key)
        } catch (t: Throwable) {
            throwIfFatal(t)
            log(t)
        }
    }

    private const val MAX_STALE_RECEIVERS = 3
    private enum class RegistrationState { PENDING_REGISTER, ACTIVE, STALE, RELEASED }

    private class ReceiverRegistration(context: Context, val key: String, val receiver: BroadcastReceiver, owner: Any? = null) {
        val context = context.applicationContext ?: context
        val ownerRef = owner?.let { WeakReference(it) }
        var state = RegistrationState.PENDING_REGISTER

        fun register(filter: IntentFilter, flags: Int, permission: String? = null): Boolean {
            try {
                if (permission == null) context.registerReceiver(receiver, filter, flags)
                else context.registerReceiver(receiver, filter, permission, null, flags)
                state = RegistrationState.ACTIVE
                return true
            } catch (t: Throwable) {
                throwIfFatal(t)
                // The framework may have registered the receiver before throwing.
                state = RegistrationState.ACTIVE
                release()
                log(key, t)
                return false
            }
        }

        @Synchronized
        fun release() {
            if (state != RegistrationState.ACTIVE || tryRelease()) return
            val stale = if (ownerRef == null) staleModuleReceivers else staleOwnedReceivers
            addToStale(stale, this)
        }

        @Synchronized
        fun tryRelease(): Boolean {
            if (state == RegistrationState.RELEASED) return true
            try {
                context.unregisterReceiver(receiver)
            } catch (t: IllegalArgumentException) {
                throwIfFatal(t)
                // Already unregistered.
            } catch (t: Throwable) {
                throwIfFatal(t)
                state = RegistrationState.STALE
                return false
            }
            state = RegistrationState.RELEASED
            return true
        }
    }

    private val moduleReceivers = ConcurrentHashMap<String, ReceiverRegistration>()
    private val staleModuleReceivers = ConcurrentHashMap<String, ConcurrentLinkedDeque<ReceiverRegistration>>()
    private val ownedReceivers = ConcurrentHashMap<String, OwnedReceiverBucket>()
    private val staleOwnedReceivers = ConcurrentHashMap<String, ConcurrentLinkedDeque<ReceiverRegistration>>()

    @JvmStatic
    fun registerModuleReceiver(
        context: Context, key: String, receiver: BroadcastReceiver, filter: IntentFilter, flags: Int,
        permission: String? = null
    ): Boolean = synchronized(moduleReceivers) {
        if (!drainStale(staleModuleReceivers, key)) return false
        val entry = ReceiverRegistration(context, key, receiver)
        if (!entry.register(filter, flags, permission)) return false
        moduleReceivers.put(key, entry)?.release()
        if (moduleReceivers[key] === entry) return true
        entry.release()
        false
    }

    // A queued event can outlive replacement, even if unregistration succeeded.
    internal fun isCurrentModuleReceiver(key: String, receiver: BroadcastReceiver): Boolean =
        moduleReceivers[key]?.receiver === receiver

    @JvmStatic
    fun unregisterModuleReceiver(key: String) {
        synchronized(moduleReceivers) {
            moduleReceivers.remove(key)?.release()
            drainStale(staleModuleReceivers, key)
        }
    }

    private class OwnedReceiverBucket {
        val entries = ArrayList<ReceiverRegistration>()

        fun removeOwner(owner: Any) {
            for (index in entries.indices.reversed()) {
                val existing = entries[index].ownerRef?.get()
                if (existing != null && existing !== owner) continue
                entries.removeAt(index).release()
            }
        }
    }

    @JvmStatic
    fun registerOwnedReceiver(
        context: Context, owner: Any, key: String, receiver: BroadcastReceiver, filter: IntentFilter, flags: Int,
        permission: String? = null
    ): Boolean {
        while (true) {
            val bucket = ownedReceivers.computeIfAbsent(key) { OwnedReceiverBucket() }
            synchronized(bucket) {
                if (ownedReceivers[key] !== bucket) continue
                if (!drainStale(staleOwnedReceivers, key)) {
                    if (bucket.entries.isEmpty()) ownedReceivers.remove(key, bucket)
                    return false
                }
                val entry = ReceiverRegistration(context, key, receiver, owner)
                if (!entry.register(filter, flags, permission)) {
                    if (bucket.entries.isEmpty()) ownedReceivers.remove(key, bucket)
                    return false
                }
                bucket.removeOwner(owner)
                // A framework callback can unregister the last owner while this lock is held.
                if (ownedReceivers[key] !== bucket) {
                    entry.release()
                    return false
                }
                bucket.entries.add(entry)
                return true
            }
        }
    }

    @JvmStatic
    fun unregisterOwnedReceiver(key: String, owner: Any) {
        val bucket = ownedReceivers[key] ?: return
        synchronized(bucket) {
            if (ownedReceivers[key] !== bucket) return
            bucket.removeOwner(owner)
            if (bucket.entries.isEmpty()) ownedReceivers.remove(key, bucket)
            drainStale(staleOwnedReceivers, key)
        }
    }

    private fun addToStale(
        map: ConcurrentHashMap<String, ConcurrentLinkedDeque<ReceiverRegistration>>, entry: ReceiverRegistration
    ) {
        while (true) {
            val queue = map.computeIfAbsent(entry.key) { ConcurrentLinkedDeque() }
            synchronized(queue) {
                if (map[entry.key] !== queue) continue
                queue.add(entry)
                return
            }
        }
    }

    private fun drainStale(
        map: ConcurrentHashMap<String, ConcurrentLinkedDeque<ReceiverRegistration>>, key: String
    ): Boolean {
        while (true) {
            val queue = map[key] ?: return true
            synchronized(queue) {
                if (map[key] !== queue) continue
                queue.removeIf { it.tryRelease() }
                if (queue.isEmpty()) map.remove(key, queue)
                return queue.size < MAX_STALE_RECEIVERS
            }
        }
    }

    private val moduleRegistrations = ConcurrentHashMap<String, Runnable>()

    @JvmStatic
    fun replaceModuleRegistration(key: String, cleanup: Runnable) {
        val previous = moduleRegistrations.put(key, cleanup) ?: return
        guarded("ModuleHelper.replaceRegistration:$key", previous)
    }

    @JvmStatic
    fun clearModuleRegistration(key: String) {
        val previous = moduleRegistrations.remove(key) ?: return
        guarded("ModuleHelper.clearRegistration:$key", previous)
    }

    @JvmStatic
    @JvmOverloads
    @Synchronized
    @Throws(Throwable::class)
    fun getModuleContext(context: Context, config: Configuration? = null): Context {
        val module = modulePackageContext ?: context.createPackageContext(HookUtils.modulePkg, Context.CONTEXT_IGNORE_SECURITY)
            .createDeviceProtectedStorageContext().also { modulePackageContext = it }
        return if (config == null) module else module.createConfigurationContext(config)
    }

    @JvmStatic
    @Throws(Throwable::class)
    fun getModuleRes(context: Context): Resources = getModuleContext(context, context.resources.configuration).resources

    @JvmStatic
    fun getActionImage(context: Context, key: String): Drawable? = try {
        val prefs = MainModule.mPrefs
        when (prefs.getInt("${key}_action", 1)) {
            8 -> HookUtils.getAppIcon(getModuleContext(context), prefs.getString("${key}_app", ""))
            20 -> HookUtils.getAppIcon(getModuleContext(context), prefs.getString("${key}_activity", ""), true)
            else -> null
        }
    } catch (t: Throwable) {
        throwIfFatal(t)
        null
    }

    @JvmStatic
    fun getActionName(context: Context, key: String): String? {
        try {
            val prefs = MainModule.mPrefs
            val action = prefs.getInt("${key}_action", 1)
            val resId = GlobalActions.getActionResId(action)
            if (resId != 0) return getModuleRes(context).getString(resId)
            return when (action) {
                8 -> HookUtils.getAppName(getModuleContext(context), prefs.getString("${key}_app", ""), true)?.toString()
                9 -> prefs.getString("${key}_shortcut_name", "")
                10 -> {
                    val toggle = when (prefs.getInt("${key}_toggle", 0)) {
                        1 -> R.string.array_global_toggle_wifi
                        2 -> R.string.array_global_toggle_bt
                        3 -> R.string.array_global_toggle_gps
                        4 -> R.string.array_global_toggle_nfc
                        5 -> R.string.array_global_toggle_sound
                        6 -> R.string.array_global_toggle_brightness
                        7 -> R.string.array_global_toggle_rotation
                        8 -> R.string.array_global_toggle_torch
                        9 -> R.string.array_global_toggle_mobiledata
                        else -> return null
                    }
                    getModuleRes(context).getString(toggle)
                }
                20 -> {
                    val module = getModuleContext(context)
                    val pref = prefs.getString("${key}_activity", "")
                    val name = HookUtils.getAppName(module, pref)
                    if (name.isNullOrEmpty()) HookUtils.getAppName(module, pref, true)?.toString() else name.toString()
                }
                else -> null
            }
        } catch (t: Throwable) {
            throwIfFatal(t)
            return null
        }
    }

    fun interface CallbackFailureLogger {
        fun log(callbackName: String, failure: Throwable)
    }

    private val callbackLogger = CallbackFailureLogger(XposedHelpers::log)
    private val loggedCallbackFailures = ConcurrentHashMap.newKeySet<String>()

    private fun logGuardedFailure(name: String, t: Throwable, logger: CallbackFailureLogger) {
        if (loggedCallbackFailures.add(name)) logger.log(name, t)
    }

    @JvmStatic
    fun guarded(block: Runnable) {
        try {
            block.run()
        } catch (t: Throwable) {
            throwIfFatal(t)
            log(t)
        }
    }

    @JvmStatic
    fun guarded(callbackName: String, block: Runnable) = guarded(callbackName, block, callbackLogger)

    internal fun guarded(callbackName: String, block: Runnable, failureLogger: CallbackFailureLogger) {
        try {
            block.run()
        } catch (t: Throwable) {
            throwIfFatal(t)
            logGuardedFailure(callbackName, t, failureLogger)
        }
    }

    @JvmStatic
    fun <T> guarded(fallback: T, block: Callable<T>): T = try {
        block.call()
    } catch (t: Throwable) {
        throwIfFatal(t)
        log(t)
        fallback
    }

    @JvmStatic
    fun <T> guarded(callbackName: String, fallback: T, block: Callable<T>): T =
        guarded(callbackName, fallback, block, callbackLogger)

    internal fun <T> guarded(callbackName: String, fallback: T, block: Callable<T>, failureLogger: CallbackFailureLogger): T =
        try {
            block.call()
        } catch (t: Throwable) {
            throwIfFatal(t)
            logGuardedFailure(callbackName, t, failureLogger)
            fallback
        }
}
