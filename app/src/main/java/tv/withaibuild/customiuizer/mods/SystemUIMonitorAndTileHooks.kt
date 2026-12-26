package tv.withaibuild.customiuizer.mods

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.provider.Settings
import android.view.View
import android.widget.Switch
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import miui.telephony.TelephonyManager
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.R
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.AfterHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.BeforeHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.CustomMethodUnhooker
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.MethodHook
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import java.lang.ref.WeakReference

object SystemUIMonitorAndTileHooks {
    private const val FIVE_G = "custom_5G"
    private const val FPS = "custom_FPS"
    private const val STOCK = "miui_quick_settings_tiles_stock"
    private const val SPEC = "a13.tileSpec"
    private const val OBSERVER = "a13.5gObserver"
    private const val FLINGER = "a13.surfaceFlinger"

    private class Tile(val name: String, val label: Int, icon: String, drawable: Int) {
        // SystemUI caches icons by ID and tints them according to state.
        val onIcon = MainModule.getResHooks().addResource(icon + "_on", drawable)
        val offIcon = MainModule.getResHooks().addResource(icon + "_off", drawable)

        fun title(owner: Any) = ModuleHelper.getModuleRes(context(owner)).getString(label)
    }

    private fun context(tile: Any) = XposedHelpers.getObjectField(tile, "mContext") as Context

    private fun spec(tile: Any) = XposedHelpers.getAdditionalInstanceField(tile, SPEC) as? Tile

    @JvmStatic
    fun AddCustomTileHook(lpparam: PackageReadyParam) {
        val prefs = MainModule.mPrefs
        val fiveG = prefs.getBoolean("system_fivegtile")
        val fps = prefs.getBoolean("system_cc_fpstile")
        if (!fiveG && !fps) return
        ModuleHelper.guarded("SystemUI.customTiles") {
            install(lpparam.classLoader, fiveG, fps)
        }
    }

    private fun install(loader: ClassLoader, fiveG: Boolean, fps: Boolean) {
        val factory = XposedHelpers.findClassIfExists("com.android.systemui.qs.tileimpl.MiuiQSFactory", loader) ?: return
        val provider = XposedHelpers.findFieldIfExists(factory, "nfcTileProvider") ?: return
        val nfc = XposedHelpers.findClassIfExists("com.android.systemui.qs.tiles.MiuiNfcTile", loader) ?: return
        val state = XposedHelpers.findClassIfExists("com.android.systemui.plugins.qs.QSTile\$BooleanState", loader) ?: return
        val icon = XposedHelpers.findMethodExactIfExists(
            "com.android.systemui.qs.tileimpl.QSTileImpl\$ResourceIcon", loader, "get", Integer.TYPE
        )
        val message = XposedHelpers.findMethodExactIfExists(nfc, "handleShowStateMessage")
        val installed = ArrayList<CustomMethodUnhooker>(9)
        var ready = false
        try {
            installed += ModuleHelper.findAndHookMethod(nfc, "isAvailable", object : MethodHook() {
                override fun before(param: BeforeHookCallback) {
                    val tile = spec(param.thisObject ?: return) ?: return
                    param.returnAndSkip(false)
                    if (tile.name == FPS || TelephonyManager.getDefault().isFiveGCapable) param.returnAndSkip(true)
                }
            }) ?: return
            installed += ModuleHelper.findAndHookMethod(nfc, "getTileLabel", object : MethodHook() {
                override fun before(param: BeforeHookCallback) {
                    val owner = param.thisObject ?: return
                    val tile = spec(owner) ?: return
                    param.returnAndSkip("")
                    param.returnAndSkip(tile.title(owner))
                }
            }) ?: return
            installed += ModuleHelper.findAndHookMethod(nfc, "handleSetListening", Boolean::class.javaPrimitiveType, object : MethodHook() {
                override fun before(param: BeforeHookCallback) {
                    val owner = param.thisObject ?: return
                    val tile = spec(owner) ?: return
                    param.returnAndSkip(null)
                    setListening(owner, tile.name, param.getArg(0) == true)
                }
            }) ?: return
            if (message != null) {
                installed += ModuleHelper.hookMethod(message, object : MethodHook() {
                    override fun before(param: BeforeHookCallback) {
                        if (spec(param.thisObject ?: return) != null) param.returnAndSkip(null)
                    }
                }) ?: return
            }
            installed += ModuleHelper.findAndHookMethod(nfc, "getLongClickIntent", object : MethodHook() {
                override fun before(param: BeforeHookCallback) {
                    val tile = spec(param.thisObject ?: return) ?: return
                    param.returnAndSkip(null)
                    if (tile.name == FIVE_G) param.returnAndSkip(Intent(Intent.ACTION_MAIN).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
                        component = ComponentName("com.android.phone", "com.android.phone.settings.MiuiFiveGNetworkSetting")
                    })
                }
            }) ?: return
            installed += ModuleHelper.findAndHookMethod(nfc, "handleClick", View::class.java, object : MethodHook() {
                override fun before(param: BeforeHookCallback) {
                    val owner = param.thisObject ?: return
                    val tile = spec(owner) ?: return
                    // Even if the custom action fails, never let the carrier toggle NFC.
                    param.returnAndSkip(null)
                    if (tile.name == FIVE_G) {
                        val manager = TelephonyManager.getDefault()
                        manager.setUserFiveGEnabled(!manager.isUserFiveGEnabled)
                    } else {
                        val current = XposedHelpers.getObjectField(owner, "mState")
                        val enabled = XposedHelpers.getBooleanField(current, "value")
                        if (frameRate(owner, if (enabled) 0 else 1)) XposedHelpers.callMethod(owner, "refreshState")
                    }
                }
            }) ?: return
            installed += ModuleHelper.findAndHookMethod(nfc, "handleUpdateState", state, Any::class.java, object : MethodHook() {
                override fun before(param: BeforeHookCallback) {
                    val owner = param.thisObject ?: return
                    val tile = spec(owner) ?: return
                    param.returnAndSkip(null)
                    val target = param.getArg(0) ?: return
                    val enabled = if (tile.name == FIVE_G) {
                        TelephonyManager.getDefault().isUserFiveGEnabled
                    } else {
                        frameRate(owner, 2)
                    }
                    val title = tile.title(owner)
                    XposedHelpers.setBooleanField(target, "value", enabled)
                    XposedHelpers.setIntField(target, "state", if (enabled) 2 else 1)
                    XposedHelpers.setObjectField(target, "label", title)
                    XposedHelpers.setObjectField(target, "contentDescription", title)
                    XposedHelpers.setObjectField(target, "expandedAccessibilityClassName", Switch::class.java.name)
                    if (icon != null) {
                        val id = if (enabled) tile.onIcon else tile.offIcon
                        XposedHelpers.setObjectField(target, "icon", icon.invoke(null, id))
                    }
                }
            }) ?: return

            val tiles = LinkedHashMap<String, Tile>(3)
            if (fiveG) tiles[FIVE_G] = Tile(FIVE_G, R.string.qs_toggle_5g, "ic_qs_m5g", R.drawable.ic_qs_5g)
            if (fps) tiles[FPS] = Tile(FPS, R.string.qs_toggle_fps, "ic_qs_mfps", R.drawable.ic_qs_fps)
            installed += ModuleHelper.findAndHookMethod("com.android.systemui.SystemUIApplication", loader, "onCreate", object : MethodHook() {
                override fun after(param: AfterHookCallback) {
                    if (param.throwable != null) return
                    val app = param.thisObject as? Context ?: return
                    val id = app.resources.getIdentifier(STOCK, "string", "com.android.systemui")
                    if (id == 0) return
                    val stock = app.getString(id)
                    val names = stock.split(',')
                    val updated = buildString {
                        append(stock)
                        for (name in tiles.keys) if (name !in names) {
                            if (isNotEmpty()) append(',')
                            append(name)
                        }
                    }
                    val hooks = MainModule.getResHooks()
                    if (updated != stock) hooks.setObjectReplacement("com.android.systemui", "string", STOCK, updated)
                    hooks.setObjectReplacement("miui.systemui.plugin", "string", STOCK, updated)
                    hooks.setObjectReplacement("miui.systemui.plugin", "string", "quick_settings_tiles_stock", updated)
                }
            }) ?: return
            // Both A13 factory overloads initialize the returned tile and post stale themselves.
            installed += ModuleHelper.findAndHookMethod(factory, "createTileInternal", String::class.java, object : MethodHook() {
                override fun before(param: BeforeHookCallback) {
                    val definition = tiles[param.getArg(0) as? String ?: return] ?: return
                    val tile = XposedHelpers.callMethod(provider.get(param.thisObject), "get") ?: return
                    if (!nfc.isInstance(tile) || spec(tile) != null) return
                    XposedHelpers.setAdditionalInstanceField(tile, SPEC, definition)
                    param.returnAndSkip(tile)
                }
            }) ?: return
            ready = true
        } finally {
            if (!ready) for (handle in installed.asReversed()) ModuleHelper.guarded { handle.unhook() }
        }
    }

    // QSTileImpl dispatches listening changes on its handler and sends false on destruction.
    private fun setListening(tile: Any, name: String, listening: Boolean) {
        if (name == FPS) {
            if (!listening) XposedHelpers.removeAdditionalInstanceField(tile, FLINGER)
            else if (XposedHelpers.getAdditionalInstanceField(tile, FLINGER) == null) {
                val services = XposedHelpers.findClass("android.os.ServiceManager", tile.javaClass.classLoader)
                val service = XposedHelpers.callStaticMethod(services, "getService", "SurfaceFlinger") ?: return
                XposedHelpers.setAdditionalInstanceField(tile, FLINGER, service)
            }
            return
        }
        val previous = XposedHelpers.getAdditionalInstanceField(tile, OBSERVER) as? FiveGObserver
        if (previous != null) {
            if (listening && previous.owner.get() === tile) return
            previous.release(tile)
        }
        if (!listening) return
        val observer = FiveGObserver(tile)
        XposedHelpers.setAdditionalInstanceField(tile, OBSERVER, observer)
        var registered = false
        try {
            observer.register()
            registered = true
        } finally {
            if (!registered) ModuleHelper.guarded { observer.release(tile) }
        }
    }

    private class FiveGObserver(tile: Any) : ContentObserver(Handler(Looper.myLooper() ?: Looper.getMainLooper())) {
        val owner = WeakReference(tile)
        private val resolver = context(tile).contentResolver

        override fun onChange(selfChange: Boolean) {
            ModuleHelper.guarded {
                val tile = owner.get() ?: return@guarded
                XposedHelpers.callMethod(tile, "refreshState")
            }
        }

        fun register() {
            resolver.registerContentObserver(Settings.Global.getUriFor("fiveg_user_enable"), false, this)
            resolver.registerContentObserver(Settings.Global.getUriFor("dual_nr_enabled"), false, this)
        }

        fun release(tile: Any) {
            owner.clear()
            resolver.unregisterContentObserver(this)
            XposedHelpers.removeAdditionalInstanceField(tile, OBSERVER)
        }
    }

    private fun frameRate(tile: Any, command: Int): Boolean {
        val service = XposedHelpers.getAdditionalInstanceField(tile, FLINGER) as? IBinder ?: return false
        val data = Parcel.obtain(service)
        val reply = if (command == 2) Parcel.obtain() else null
        return try {
            data.writeInterfaceToken("android.ui.ISurfaceComposer")
            data.writeInt(command)
            service.transact(1034, data, reply, 0) && (reply?.readBoolean() ?: true)
        } finally {
            reply?.recycle()
            data.recycle()
        }
    }
}
