package tv.withaibuild.customiuizer.mods

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.media.AudioManager
import android.os.Handler
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.telecom.TelecomManager
import android.view.KeyEvent
import android.view.ViewConfiguration
import io.github.libxposed.api.XposedInterface
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.BeforeHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.MethodHook
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.RuntimeFatality
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.prefs.volumeMediaKeys
import java.lang.reflect.Field
import java.lang.reflect.Modifier

/** One window policy owns both keys. The input thread and the policy Handler can race on release. */
internal class ScreenOffKeys private constructor(
    private val flash: Boolean,
    private val powerField: Field,
    private val handlerField: Field,
    private val contextField: Field,
    private val wakeLockField: Field?
) : MethodHook() {
    @Volatile private var press: Press? = null
    @Volatile private var torch: QuickTorch? = null

    override fun intercept(chain: XposedInterface.Chain): Any? {
        val event = chain.getArg(0) as? KeyEvent ?: return chain.proceed()
        val code = event.keyCode
        if (code != KeyEvent.KEYCODE_POWER && code != KeyEvent.KEYCODE_VOLUME_UP && code != KeyEvent.KEYCODE_VOLUME_DOWN ||
            event.flags and KeyEvent.FLAG_FROM_SYSTEM == 0 || event.flags and KeyEvent.FLAG_VIRTUAL_HARD_KEY != 0
        ) return chain.proceed()

        if (event.action != KeyEvent.ACTION_DOWN && event.action != KeyEvent.ACTION_UP) return chain.proceed()
        if ((chain.getArg(1) as Int) and FLAG_INTERACTIVE != 0) {
            cancel()
            return chain.proceed()
        }
        val host = chain.thisObject ?: return chain.proceed()
        val handled = try {
            handle(host, event)
        } catch (t: Throwable) {
            RuntimeFatality.throwIfFatal(t)
            cancel()
            XposedHelpers.log(t)
            false
        }
        return if (handled) 0 else chain.proceed()
    }

    private fun configuredAction(code: Int): Int {
        val prefs = MainModule.mPrefs
        if (code == KeyEvent.KEYCODE_POWER) return if (flash && prefs.getBoolean("controls_powerflash")) code else 0
        if (wakeLockField == null) return 0
        val key = if (code == KeyEvent.KEYCODE_VOLUME_UP) "controls_volumemedia_up" else "controls_volumemedia_down"
        return prefs.getStringAsInt(key, 0).takeIf { it in volumeMediaKeys } ?: 0
    }

    private fun handle(host: Any, event: KeyEvent): Boolean {
        val previous = press
        if (previous != null && previous.matches(host, event)) {
            if (event.isCanceled) cancel(previous)
            else if (event.action == KeyEvent.ACTION_UP && cancel(previous) && !previous.fired &&
                configuredAction(previous.code) == previous.action && !previous.power.isInteractive
            ) ModuleHelper.guarded("ScreenOffKeys.shortPress") { previous.shortPress() }
            return true
        }
        if (event.action != KeyEvent.ACTION_DOWN || event.repeatCount != 0 || event.isCanceled) return false
        if (previous != null) {
            cancel(previous)
            if (previous.code != event.keyCode && previous.device == event.deviceId) return false
        }
        val configured = configuredAction(event.keyCode)
        if (configured == 0) return false
        val power = powerField.get(host) as? PowerManager ?: return false
        if (power.isInteractive) return false
        val handler = handlerField.get(host) as? Handler ?: return false
        val context = contextField.get(host) as? Context ?: return false
        val next = Press(host, event, context, handler, power, configured)
        val timeout = ViewConfiguration.getLongPressTimeout().toLong()
        val delay = if (next.code != KeyEvent.KEYCODE_POWER) timeout
            else 500L + timeout * if (MainModule.mPrefs.getBoolean("controls_powerflash_delay")) 3 else 1
        press = next
        if (handler.postDelayed(next, delay)) return true
        cancel(next)
        return false
    }

    private fun cancel(current: Press? = press): Boolean {
        if (current == null) return false
        synchronized(this) {
            if (press !== current) return false
            press = null
        }
        current.handler.removeCallbacks(current)
        return true
    }

    private inner class Press(
        val host: Any, event: KeyEvent, val context: Context, val handler: Handler, val power: PowerManager, val action: Int
    ) : Runnable {
        val code = event.keyCode
        val device = event.deviceId
        val downTime = event.downTime
        var fired = false

        fun matches(owner: Any, event: KeyEvent) = host === owner && event.keyCode == code &&
            event.deviceId == device && event.downTime == downTime

        override fun run() {
            if (press !== this) return
            ModuleHelper.guarded("ScreenOffKeys.longPress") {
                if (power.isInteractive || configuredAction(code) != action) return@guarded
                if (code != KeyEvent.KEYCODE_POWER && !GlobalActions.isMediaActionsAllowed(context)) return@guarded
                synchronized(this@ScreenOffKeys) {
                    if (press !== this || fired) return@guarded
                    fired = true
                }
                if (code == KeyEvent.KEYCODE_POWER) {
                    val active = torch
                    if (active == null) QuickTorch(context, handler).start(power) else active.stop()
                } else {
                    GlobalActions.sendDownUpKeyEvent(context, action, true)
                }
            }
        }

        @SuppressLint("MissingPermission")
        fun shortPress() {
            if (code == KeyEvent.KEYCODE_POWER) {
                torch?.stop()
                XposedHelpers.callMethod(power, "wakeUp", SystemClock.uptimeMillis())
                return
            }
            val audio = context.getSystemService(AudioManager::class.java) ?: return
            val direction = if (code == KeyEvent.KEYCODE_VOLUME_UP) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
            val lock = wakeLockField?.get(host) as? PowerManager.WakeLock
            lock?.acquire(5000L)
            try {
                when {
                    audio.isMusicActive -> audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, 0)
                    context.getSystemService(TelecomManager::class.java)?.isInCall == true ->
                        audio.adjustStreamVolume(AudioManager.STREAM_VOICE_CALL, direction, 0)
                    Settings.System.getInt(context.contentResolver, "volumekey_wake_screen", 0) == 1 ->
                        XposedHelpers.callMethod(power, "wakeUp", SystemClock.uptimeMillis())
                }
            } finally {
                if (lock?.isHeld == true) lock.release()
            }
        }
    }

    /** SystemUI publishes the actual camera state. Never change the user's lift-to-wake setting. */
    private inner class QuickTorch(private val context: Context, private val handler: Handler) : ContentObserver(handler), Runnable {
        private val resolver = context.contentResolver
        @Volatile var lit = false
            private set

        private fun send(enabled: Boolean) {
            context.sendBroadcast(Intent("miui.intent.action.TOGGLE_TORCH").setPackage("com.android.systemui")
                .addFlags(Intent.FLAG_RECEIVER_FOREGROUND).putExtra("miui.intent.extra.IS_ENABLE", enabled))
        }

        fun start(power: PowerManager) {
            if (Settings.Global.getInt(resolver, TORCH_STATE, 0) != 0) return
            resolver.registerContentObserver(Settings.Global.getUriFor(TORCH_STATE), false, this)
            torch = this
            var requested = false
            try {
                if (power.isInteractive || !MainModule.mPrefs.getBoolean("controls_powerflash")) return
                // Camera unavailable or denied: SystemUI may never report a state change.
                if (!handler.postDelayed(this, 5000L)) return
                send(true)
                requested = true
            } finally {
                if (!requested) finish(false)
            }
        }

        override fun onChange(selfChange: Boolean) = run()

        override fun run() {
            if (torch !== this) return
            handler.removeCallbacks(this)
            lit = ModuleHelper.guarded(false) { Settings.Global.getInt(resolver, TORCH_STATE, 0) == 1 }
            if (!lit) finish(false)
        }

        fun stop() {
            if (!handler.post { finish(true) }) finish(true)
        }

        private fun finish(turnOff: Boolean) {
            if (torch !== this) return
            torch = null
            handler.removeCallbacks(this)
            ModuleHelper.guarded { resolver.unregisterContentObserver(this) }
            if (turnOff) ModuleHelper.guarded { send(false) }
        }
    }

    companion object {
        // MiuiPhoneWindowManager derives the event's interactive state from policyFlags.
        private const val FLAG_INTERACTIVE = 0x20000000
        private const val TORCH_STATE = "torch_state"

        fun install(loader: ClassLoader, flash: Boolean, media: Boolean) {
            val policy = XposedHelpers.findClassIfExists("com.android.server.policy.MiuiPhoneWindowManager", loader) ?: return
            val method = XposedHelpers.findMethodExactIfExists(policy, "interceptKeyBeforeQueueing",
                KeyEvent::class.java, Int::class.javaPrimitiveType) ?: return
            if (method.returnType != Int::class.javaPrimitiveType ||
                Modifier.isStatic(method.modifiers) || Modifier.isAbstract(method.modifiers)) return

            fun field(name: String, type: Class<*>) = XposedHelpers.findFieldIfExists(policy, name)?.takeIf {
                !Modifier.isStatic(it.modifiers) && type.isAssignableFrom(it.type)
            }
            val lock = if (media) field("mBroadcastWakeLock", PowerManager.WakeLock::class.java) else null
            if (!flash && lock == null) return
            val keys = ScreenOffKeys(
                flash,
                field("mPowerManager", PowerManager::class.java) ?: return,
                field("mHandler", Handler::class.java) ?: return,
                field("mContext", Context::class.java) ?: return,
                lock
            )
            val waking = ModuleHelper.findAndHookMethod("com.android.server.policy.BaseMiuiPhoneWindowManager",
                loader, "startedWakingUp", Int::class.javaPrimitiveType, object : MethodHook() {
                    override fun before(param: BeforeHookCallback) {
                        keys.cancel()
                        keys.torch?.stop()
                    }
                }) ?: return
            val pickup = if (flash) ModuleHelper.findAndHookMethod("com.android.server.power.PowerManagerService", loader,
                "wakePowerGroupLocked", "com.android.server.power.PowerGroup", Long::class.javaPrimitiveType,
                Int::class.javaPrimitiveType, String::class.java, Int::class.javaPrimitiveType, String::class.java,
                Int::class.javaPrimitiveType, object : MethodHook() {
                    override fun before(param: BeforeHookCallback) {
                        if (keys.torch?.lit == true && param.getArg(2) == 0 &&
                            param.getArg(3) == "com.android.systemui:PICK_UP" && param.getArg(5) == "com.android.systemui" &&
                            MainModule.mPrefs.getBoolean("controls_powerflash")
                        ) param.returnAndSkip(null)
                    }
                }) else null
            if (ModuleHelper.findAndHookMethod(policy, method.name, KeyEvent::class.java, Int::class.javaPrimitiveType, keys) == null) {
                ModuleHelper.guarded { pickup?.unhook() }
                ModuleHelper.guarded { waking.unhook() }
                return
            }
            ModuleHelper.observePreferenceChange("system.screenOffKeys") { key ->
                if (key == null || key == "pref_key_controls_powerflash" || key == "pref_key_controls_volumemedia_up" ||
                    key == "pref_key_controls_volumemedia_down") {
                    val active = keys.press
                    if (active != null && keys.configuredAction(active.code) != active.action) keys.cancel(active)
                    if (!MainModule.mPrefs.getBoolean("controls_powerflash")) keys.torch?.stop()
                }
            }
        }
    }
}
