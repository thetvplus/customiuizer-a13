package tv.withaibuild.customiuizer.mods

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.view.SurfaceControl
import android.view.View
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.AfterHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.MethodHook
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.ResourceHooks
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import java.lang.ref.WeakReference

object SystemUIScreenshotHooks {
    internal const val ACTION = "miui.intent.TAKE_SCREENSHOT"
    internal const val PERMISSION = "android.permission.READ_FRAME_BUFFER"
    private val receiverTag = ResourceHooks.getFakeResId("screenshot_visibility_receiver")

    @JvmStatic
    fun TempHideOverlaySystemUIHook(lpparam: PackageReadyParam) {
        ModuleHelper.findAndHookMethod("com.android.wm.shell.pip.PipTaskOrganizer", lpparam.classLoader,
            "onTaskAppeared", ActivityManager.RunningTaskInfo::class.java, SurfaceControl::class.java, object : MethodHook() {
                private var owner = WeakReference<Any>(null)

                override fun after(param: AfterHookCallback) {
                    if (param.isSkipped || param.throwable != null) return
                    val organizer = param.thisObject ?: return
                    if (owner.get() === organizer) return
                    val context = XposedHelpers.getObjectField(organizer, "mContext") as? Context ?: return
                    val ref = WeakReference(organizer)
                    if (ModuleHelper.registerModuleReceiver(context, "systemui.pipScreenshotReceiver",
                            PipReceiver(ref), IntentFilter(ACTION), Context.RECEIVER_EXPORTED, PERMISSION)) {
                        owner = ref
                    }
                }
            })
    }

    private class PipReceiver(private val owner: WeakReference<Any>) : BroadcastReceiver() {
        private var hidden: WeakReference<SurfaceControl>? = null

        override fun onReceive(context: Context, intent: Intent) {
            ModuleHelper.guarded("screenshot.pip") {
                if (intent.action != ACTION || !intent.hasExtra("IsFinished")) return@guarded
                val organizer = owner.get() ?: return@guarded
                val finished = intent.getBooleanExtra("IsFinished", true)
                val leash = XposedHelpers.getObjectField(organizer, "mLeash") as? SurfaceControl ?: return@guarded
                // A new task can replace the original surface before capture finishes.
                if (!leash.isValid || finished != (hidden?.get() === leash)) return@guarded
                val state = XposedHelpers.getObjectField(organizer, "mPipTransitionState") ?: return@guarded
                if (XposedHelpers.callMethod(state, "isInPip") != true) return@guarded
                val factory = XposedHelpers.getObjectField(organizer, "mSurfaceControlTransactionFactory")
                val transaction = XposedHelpers.callMethod(factory, "getTransaction") as? SurfaceControl.Transaction ?: return@guarded
                transaction.use {
                    it.setVisibility(leash, finished)
                    it.apply()
                }
                hidden = if (finished) null else WeakReference(leash)
            }
        }
    }

    private class BarReceiver(private val view: View) : BroadcastReceiver(), View.OnAttachStateChangeListener {
        private var registered = false
        private var hidden = false

        override fun onViewAttachedToWindow(v: View) {
            if (registered) return
            ModuleHelper.guarded("screenshot.attach") {
                v.context.registerReceiver(this, IntentFilter(ACTION), PERMISSION, null, Context.RECEIVER_EXPORTED)
                registered = true
            }
        }

        override fun onViewDetachedFromWindow(v: View) {
            if (!registered) return
            registered = false
            ModuleHelper.guarded("screenshot.detach") { v.context.unregisterReceiver(this) }
            restore()
        }

        override fun onReceive(context: Context, intent: Intent) {
            ModuleHelper.guarded("screenshot.bar") {
                if (!registered || intent.action != ACTION || !intent.hasExtra("IsFinished")) return@guarded
                if (intent.getBooleanExtra("IsFinished", true)) {
                    restore()
                } else if (!hidden && view.visibility == View.VISIBLE) {
                    view.visibility = View.INVISIBLE
                    hidden = true
                }
            }
        }

        private fun restore() {
            if (!hidden) return
            hidden = false
            if (view.visibility == View.INVISIBLE) view.visibility = View.VISIBLE
        }
    }

    internal fun bindBar(view: View) {
        if (view.getTag(receiverTag) is BarReceiver) return
        val receiver = BarReceiver(view)
        view.setTag(receiverTag, receiver)
        view.addOnAttachStateChangeListener(receiver)
        if (view.isAttachedToWindow) receiver.onViewAttachedToWindow(view)
    }

    @JvmStatic
    fun HideStatusBarBeforeScreenshotHook(lpparam: PackageReadyParam) {
        ModuleHelper.findAndHookMethod("com.android.systemui.statusbar.phone.MiuiCollapsedStatusBarFragment",
            lpparam.classLoader, "initMiuiViewsOnViewCreated", View::class.java, object : MethodHook() {
                override fun after(param: AfterHookCallback) {
                    if (!param.isSkipped && param.throwable == null) (param.getArg(0) as? View)?.let(::bindBar)
                }
            })
    }

    @JvmStatic
    fun HideNavBarBeforeScreenshotHook(lpparam: PackageReadyParam) {
        ModuleHelper.findAndHookMethod("com.android.systemui.navigationbar.NavigationBar",
            lpparam.classLoader, "onInit", object : MethodHook() {
                override fun after(param: AfterHookCallback) {
                    if (param.isSkipped || param.throwable != null) return
                    (XposedHelpers.callMethod(param.thisObject, "getView") as? View)?.let(::bindBar)
                }
            })
    }
}
