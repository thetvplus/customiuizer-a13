package tv.withaibuild.customiuizer.mods

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.view.SurfaceControl
import android.view.View
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.AfterHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.BeforeHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.MethodHook
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers

@Suppress("UNUSED_PARAMETER")
object SystemUIScreenshotHooks {

    @JvmStatic
    fun TempHideOverlaySystemUIHook(lpparam: PackageReadyParam) {
        ModuleHelper.hookAllMethods("com.android.wm.shell.pip.PipTaskOrganizer", lpparam.classLoader, "onTaskAppeared", object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val organizer = param.thisObject ?: return
                val mContext = XposedHelpers.getObjectField(organizer, "mContext") as? Context ?: return
                val intentFilter = IntentFilter("miui.intent.TAKE_SCREENSHOT")
                val pipScreenshotReceiver = object : BroadcastReceiver() {
                    override fun onReceive(context: Context, intent: Intent) {
                        ModuleHelper.guarded {
                            if (intent.action != "miui.intent.TAKE_SCREENSHOT") return@guarded
                            val state = intent.getBooleanExtra("IsFinished", true)
                            val mState = XposedHelpers.getObjectField(organizer, "mPipTransitionState") ?: return@guarded
                            val isPip = XposedHelpers.callMethod(mState, "isInPip") as? Boolean ?: return@guarded
                            if (isPip) {
                                val mSurfaceControlTransactionFactory = XposedHelpers.getObjectField(organizer, "mSurfaceControlTransactionFactory")
                                val transaction = XposedHelpers.callMethod(mSurfaceControlTransactionFactory, "getTransaction") as? SurfaceControl.Transaction ?: return@guarded
                                val mLeash = XposedHelpers.getObjectField(organizer, "mLeash") as? SurfaceControl ?: return@guarded
                                transaction.setVisibility(mLeash, state)
                                transaction.apply()
                            }
                        }
                    }
                }
                ModuleHelper.registerModuleReceiver(
                    mContext,
                    "systemui.pipScreenshotReceiver",
                    pipScreenshotReceiver,
                    intentFilter,
                    Context.RECEIVER_EXPORTED
                )
            }
        })
    }

    @JvmStatic
    fun HideStatusBarBeforeScreenshotHook(lpparam: PackageReadyParam) {
        ModuleHelper.findAndHookMethod("com.android.systemui.statusbar.phone.MiuiCollapsedStatusBarFragment", lpparam.classLoader, "initMiuiViewsOnViewCreated", View::class.java, object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val view = param.getArg(0) as? View ?: return
                val br = object : BroadcastReceiver() {
                    override fun onReceive(context: Context, intent: Intent) {
                        ModuleHelper.guarded("SystemUIScreenshotHooks.statusBarReceiver") {
                            if ("miui.intent.TAKE_SCREENSHOT" == intent.action) {
                                val finished = intent.getBooleanExtra("IsFinished", true)
                                view.visibility = if (finished) View.VISIBLE else View.INVISIBLE
                            }
                        }
                    }
                }
                ModuleHelper.registerModuleReceiver(
                    view.context,
                    "systemui.statusBarScreenshotReceiver",
                    br,
                    IntentFilter("miui.intent.TAKE_SCREENSHOT"),
                    Context.RECEIVER_EXPORTED
                )
            }
        })
    }

    @JvmStatic
    fun HideNavBarBeforeScreenshotHook(lpparam: PackageReadyParam) {
        val hideNavHook = object : MethodHook() {
            var visibleState = 0
            override fun after(param: AfterHookCallback) {
                val view = XposedHelpers.callMethod(param.thisObject, "getView") as? View ?: return
                val br = object : BroadcastReceiver() {
                    override fun onReceive(context: Context, intent: Intent) {
                        ModuleHelper.guarded("SystemUIScreenshotHooks.navigationBarReceiver") {
                            if ("miui.intent.TAKE_SCREENSHOT" == intent.action) {
                                val finished = intent.getBooleanExtra("IsFinished", true)
                                if (!finished) visibleState = view.visibility
                                view.visibility = if (finished) visibleState else View.INVISIBLE
                            }
                        }
                    }
                }
                ModuleHelper.registerModuleReceiver(
                    view.context,
                    "systemui.navigationBarScreenshotReceiver",
                    br,
                    IntentFilter("miui.intent.TAKE_SCREENSHOT"),
                    Context.RECEIVER_EXPORTED
                )
            }
        }
        ModuleHelper.findAndHookMethod("com.android.systemui.navigationbar.NavigationBar", lpparam.classLoader, "onInit", hideNavHook)
    }
}
