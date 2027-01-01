@file:Suppress("DEPRECATION")

package tv.withaibuild.customiuizer.mods

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlarmManager
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentResolver
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.res.Resources
import android.content.res.TypedArray
import android.graphics.Rect
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.Message
import android.os.Process
import android.os.SystemClock
import android.os.UserHandle
import android.provider.Settings
import android.text.SpannableStringBuilder
import android.text.TextUtils
import android.text.style.RelativeSizeSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TableLayout
import android.widget.TableRow
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.edit
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam
import miui.process.ProcessManager
import tv.withaibuild.customiuizer.MainModule
import tv.withaibuild.customiuizer.R
import tv.withaibuild.customiuizer.mods.catalog.ProcessTarget
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.AfterHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.BeforeHookCallback
import tv.withaibuild.customiuizer.mods.utils.HookerClassHelper.MethodHook
import tv.withaibuild.customiuizer.mods.utils.ModuleHelper
import tv.withaibuild.customiuizer.mods.utils.RuntimeFatality
import tv.withaibuild.customiuizer.mods.utils.XposedHelpers
import tv.withaibuild.customiuizer.utils.HookUtils
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.text.SimpleDateFormat
import java.util.ArrayList
import java.util.Arrays
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@SuppressLint("StaticFieldLeak")
object Various {

    private val MIUI_CORE_APPS = setOf(
        "com.lbe.security.miui", "com.miui.securitycenter", "com.miui.packageinstaller"
    )

    private fun protectedApp(pkg: String) = pkg in MIUI_CORE_APPS || ProcessTarget.Launcher.matches(pkg)

    private const val APP_INFO_ROW = "customiuizer.appInfoRow"

    private class AppInfoPage(
        val fragment: Any, val screen: Any, val activity: Activity, val pkg: String, val app: ApplicationInfo, val version: Long
    )

    // Additional fields must not retain the host through its preference hierarchy.
    private class AppInfoRow(val key: String, val title: String, page: AppInfoPage) {
        private val fragment = WeakReference(page.fragment)
        private val screen = WeakReference(page.screen)
        private val activity = WeakReference(page.activity)
        private val pkg = page.pkg
        private val uid = page.app.uid

        fun belongsTo(page: AppInfoPage) = fragment.get() === page.fragment && screen.get() === page.screen &&
            activity.get() === page.activity && pkg == page.pkg && uid == page.app.uid
    }

    private class AppInfoAccess(fragment: Class<*>, private val host: Class<*>) {
        private val info = fragment.declaredFields.single {
            it.type == PackageInfo::class.java && !Modifier.isStatic(it.modifiers)
        }.apply { isAccessible = true }
        private val getActivity = fragment.getMethod("getActivity")
        private val arguments = fragment.getMethod("getArguments")
        private val screen = fragment.getMethod("getPreferenceScreen")
        val find = fragment.getMethod("findPreference", CharSequence::class.java)
        val add = XposedHelpers.findMethodsByExactParameters(
            fragment, Void.TYPE, String::class.java, String::class.java, String::class.java
        ).single { !Modifier.isStatic(it.modifiers) }

        fun current(fragment: Any): AppInfoPage? {
            val activity = getActivity.invoke(fragment) as? Activity ?: return null
            if (!host.isInstance(activity) || activity.isFinishing || activity.isDestroyed) return null
            val args = arguments.invoke(fragment) as? Bundle ?: return null
            val target = info.get(fragment) as? PackageInfo ?: return null
            val pkg = args.getString("am_app_pkgname") ?: return null
            val app = target.applicationInfo ?: return null
            if (pkg.isBlank() || pkg != target.packageName || pkg != app.packageName ||
                app.uid < 0 || app.uid != args.getInt("am_app_uid", -1)) return null
            return AppInfoPage(fragment, screen.invoke(fragment) ?: return null, activity, pkg, app, target.longVersionCode)
        }
    }

    @JvmStatic
    fun AppInfoHook(lpparam: PackageReadyParam) {
        val loader = lpparam.classLoader
        val fragmentClass = XposedHelpers.findClassIfExists(
            "com.miui.appmanager.fragment.AMAppInformationFragment", loader
        ) ?: return
        val activityClass = XposedHelpers.findClassIfExists("com.miui.appmanager.AMAppInfomationActivity", loader) ?: return
        val preferenceClass = XposedHelpers.findClassIfExists("androidx.preference.Preference", loader) ?: return
        val create = XposedHelpers.findMethodExactIfExists(
            fragmentClass, "onCreatePreferences", Bundle::class.java, String::class.java
        )?.takeIf { it.returnType == Void.TYPE } ?: return
        val click = XposedHelpers.findMethodExactIfExists(
            fragmentClass, "onPreferenceTreeClick", preferenceClass
        )?.takeIf { it.returnType == Boolean::class.javaPrimitiveType } ?: return
        val access = try {
            AppInfoAccess(fragmentClass, activityClass)
        } catch (t: Throwable) {
            RuntimeFatality.throwIfFatal(t)
            return
        }
        val clickHandle = ModuleHelper.hookMethod(click, appInfoPreferenceClickHook(access)) ?: return
        val createHandle = ModuleHelper.hookMethod(create, object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.throwable != null) return
                val fragment = param.thisObject ?: return
                val page = access.current(fragment) ?: return
                val resources = ModuleHelper.getModuleRes(page.activity)
                fun row(key: String, title: Int, value: String, clickable: Boolean = false) {
                    if (access.find.invoke(fragment, key) != null) return
                    val label = resources.getString(title)
                    access.add.invoke(fragment, key, label, value)
                    if (!clickable) return
                    val preference = access.find.invoke(fragment, key) ?: return
                    XposedHelpers.setAdditionalInstanceField(preference, APP_INFO_ROW, AppInfoRow(key, label, page))
                }
                row("apk_versioncode", R.string.appdetails_apk_version_code, page.version.toString())
                row("apk_filename", R.string.appdetails_apk_file, page.app.sourceDir.orEmpty(), clickable = true)
                row("data_path", R.string.appdetails_data_path, page.app.dataDir.orEmpty(), clickable = true)
                row("app_uid", R.string.appdetails_app_uid, page.app.uid.toString())
                row("target_sdk", R.string.appdetails_sdk, page.app.targetSdkVersion.toString())
                row("open_in_store", R.string.appdetails_playstore, "", clickable = true)
                row("launch_app", R.string.appdetails_launch, "", clickable = true)
            }
        })
        if (createHandle == null) clickHandle.unhook()
    }

    private fun appInfoPreferenceClickHook(access: AppInfoAccess) = object : MethodHook() {
        override fun before(param: BeforeHookCallback) {
            val fragment = param.thisObject ?: return
            val preference = param.getArg(0) ?: return
            val row = XposedHelpers.getAdditionalInstanceField(preference, APP_INFO_ROW) as? AppInfoRow ?: return
            val page = access.current(fragment) ?: return
            if (!row.belongsTo(page) || access.find.invoke(fragment, row.key) !== preference) return
            // Only module-created actions carry a binding. A failed launch must not dispatch a second click.
            param.returnAndSkip(true)
            val act = page.activity
            when (row.key) {
                "apk_filename", "data_path" -> {
                    val path = if (row.key == "apk_filename") page.app.sourceDir else page.app.dataDir
                    if (path.isNullOrEmpty()) return
                    val clipboard = act.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
                    clipboard.setPrimaryClip(ClipData.newPlainText(row.title, path))
                    val copied = act.resources.getIdentifier("app_manager_copy_pkg_to_clip", "string", act.packageName)
                    if (copied != 0) Toast.makeText(act, copied, Toast.LENGTH_SHORT).show()
                }
                "open_in_store" -> {
                    fun open(uri: String) {
                        act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri + page.pkg))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED))
                    }
                    try {
                        open("market://details?id=")
                    } catch (_: android.content.ActivityNotFoundException) {
                        open("https://play.google.com/store/apps/details?id=")
                    }
                }
                "launch_app" -> {
                    val launch = act.packageManager.getLaunchIntentForPackage(page.pkg)
                    if (launch == null) {
                        Toast.makeText(act, ModuleHelper.getModuleRes(act).getString(R.string.appdetails_nolaunch), Toast.LENGTH_SHORT).show()
                    } else {
                        val user = UserHandle.getUserHandleForUid(page.app.uid)
                        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                        if (user == Process.myUserHandle()) act.startActivity(launch)
                        else XposedHelpers.callMethod(act, "startActivityAsUser", launch, user)
                    }
                }
            }
        }
    }

    @JvmStatic
    fun checkBundle(context: Context?, bundle: Bundle?): Bundle? {
        if (context == null) return null
        val option = MainModule.mPrefs.getStringAsInt("various_appsort", 1)
        if (option !in 2..4 || bundle?.containsKey("current_sory_type") == true ||
            bundle?.containsKey("current_sort_type") == true) return bundle
        // Initial order only. A recreated list owns its saved choice and the caller owns the Bundle.
        return (bundle?.let(::Bundle) ?: Bundle()).apply {
            putInt("current_sory_type", option - 1)
            putInt("current_sort_type", option - 1)
        }
    }

    private fun applyInitialSort(param: BeforeHookCallback, context: Context?) {
        val original = param.getArg(0) as? Bundle
        val updated = checkBundle(context, original) ?: return
        if (updated !== original) param.args[0] = updated
    }

    @JvmStatic
    fun AppsDefaultSortHook(lpparam: PackageReadyParam) {
        val loader = lpparam.classLoader
        // ManageFragment consumes the order. AppFragment is a different page in the same activity.
        XposedHelpers.findClassIfExists("com.miui.appmanager.fragment.ManageFragment", loader)?.let {
            tryInstallSortOnActivityCreated(it)
            return
        }

        val activity = XposedHelpers.findClassIfExists("com.miui.appmanager.AppManagerMainActivity", loader) ?: return
        val androidX = XposedHelpers.findClassIfExists("androidx.fragment.app.Fragment", loader)
        val platform = XposedHelpers.findClassIfExists("android.app.Fragment", loader)
        fun fragments(host: Class<*>) = host.declaredFields.filter { field ->
            !Modifier.isStatic(field.modifiers) &&
                (androidX?.isAssignableFrom(field.type) == true || platform?.isAssignableFrom(field.type) == true)
        }
        fun installList(fields: List<Field>): Boolean {
            val type = fields.singleOrNull()?.type ?: return false
            if (type == androidX || type == platform || type.name == "com.miui.appmanager.fragment.AppFragment") return false
            return tryInstallSortOnActivityCreated(type)
        }
        val declared = fragments(activity)
        if (declared.isNotEmpty()) {
            installList(declared)
            return
        }

        // Older hosts may declare the list only on a runtime subclass, or use the activity itself.
        ModuleHelper.findAndHookMethod(activity, "onCreate", Bundle::class.java, object : MethodHook() {
            private var installed = false
            override fun before(param: BeforeHookCallback) {
                if (installed) return
                val host = param.thisObject as? Activity ?: return
                val fields = if (host.javaClass == activity) declared else fragments(host.javaClass)
                if (fields.isEmpty()) applyInitialSort(param, host)
                else installed = installList(fields)
            }
        })
    }

    private fun tryInstallSortOnActivityCreated(fragmentClass: Class<*>): Boolean {
        return try {
            val created = XposedHelpers.findMethodExactIfExists(fragmentClass, "onActivityCreated", Bundle::class.java)
                ?.takeIf { it.returnType == Void.TYPE && !Modifier.isStatic(it.modifiers) } ?: return false
            val getContext = fragmentClass.getMethod("getContext")
            ModuleHelper.hookMethod(created, object : MethodHook() {
                override fun before(param: BeforeHookCallback) {
                    applyInitialSort(param, getContext.invoke(param.thisObject) as? Context)
                }
            }) != null
        } catch (t: Throwable) {
            RuntimeFatality.throwIfFatal(t)
            XposedHelpers.log("AppsDefaultSortHook", t.message)
            false
        }
    }

    private const val APP_STATE_ID = 666
    private const val APP_STATE_ITEM = "customiuizer.appStateItem"

    private data class AppStateTarget(
        val pkg: String, val uid: Int, val enabled: Boolean, val system: Boolean
    )

    private class AppStateAccess(activity: Class<*>) {
        private val user = XposedHelpers.callStaticMethod(UserHandle::class.java, "myUserId") as Int
        private val packageField: Field
        private val appField: Field

        init {
            val fields = activity.declaredFields.filterNot { Modifier.isStatic(it.modifiers) }
            packageField = fields.single { it.type == PackageInfo::class.java }.apply { isAccessible = true }
            appField = fields.single { it.type == ApplicationInfo::class.java }.apply { isAccessible = true }
        }

        fun current(activity: Activity): AppStateTarget? {
            if (activity.isFinishing || activity.isDestroyed) return null
            val intent = activity.intent ?: return null
            if (intent.getIntExtra("miui.intent.extra.USER_ID", user) != user) return null
            val pkg = intent.getStringExtra("package_name") ?: return null
            if (pkg.isBlank() || protectedApp(pkg)) return null
            val info = packageField.get(activity) as? PackageInfo ?: return null
            val app = info.applicationInfo ?: return null
            val page = appField.get(activity) as? ApplicationInfo ?: return null
            if (info.packageName != pkg || app.packageName != pkg || page.packageName != pkg ||
                app.uid < 0 || page.uid != app.uid || UserHandle.getUserHandleForUid(app.uid) != Process.myUserHandle()) return null

            // The page can outlive an uninstall, user switch or an external state change.
            val live = try {
                activity.packageManager.getApplicationInfo(pkg, PackageManager.MATCH_DISABLED_COMPONENTS)
            } catch (_: PackageManager.NameNotFoundException) {
                return null
            }
            if (live.packageName != pkg || live.uid != app.uid) return null
            val system = live.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
            return AppStateTarget(pkg, live.uid, live.enabled, system)
        }
    }

    private fun setAppState(act: Activity, target: AppStateTarget) {
        val enable = !target.enabled
        val pm = act.packageManager
        val changed = ModuleHelper.guarded(false) {
            val state = if (enable) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            pm.setApplicationEnabledSetting(target.pkg, state, 0)
            val actual = pm.getApplicationInfo(target.pkg, PackageManager.MATCH_DISABLED_COMPONENTS)
            actual.packageName == target.pkg && actual.uid == target.uid && actual.enabled == enable
        }
        if (act.isFinishing || act.isDestroyed) return
        act.invalidateOptionsMenu()
        if (changed) {
            val name = if (enable) "app_manager_enabled" else "app_manager_disabled"
            val message = act.resources.getIdentifier(name, "string", act.packageName)
            if (message != 0) Toast.makeText(act, message, Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(act, ModuleHelper.getModuleRes(act).getString(R.string.disable_app_fail), Toast.LENGTH_LONG).show()
        }
    }

    @JvmStatic
    fun createAppsDisableServiceHook(): MethodHook = object : MethodHook() {
        override fun after(param: AfterHookCallback) {
            // Do not mask an exception thrown by the original PackageManager call;
            // only override the result on a normal return path.
            if (param.throwable != null) return
            val pkgName = param.getArg(0) as? String ?: return
            val canBeDisabled = param.result as? Boolean ?: return
            if (!canBeDisabled && pkgName.isNotBlank() && !protectedApp(pkgName)) {
                param.result = true
            }
        }
    }

    @JvmStatic
    fun AppsDisableServiceHook(lpparam: SystemServerStartingParam) {
        ModuleHelper.findAndHookMethod("com.android.server.pm.PackageManagerServiceImpl", lpparam.classLoader, "canBeDisabled", String::class.java, Int::class.javaPrimitiveType, createAppsDisableServiceHook())
    }

    @JvmStatic
    fun AppsDisableHook(lpparam: PackageReadyParam) {
        val activityClass = XposedHelpers.findClassIfExists("com.miui.appmanager.ApplicationsDetailsActivity", lpparam.classLoader) ?: return
        val access = ModuleHelper.guarded<AppStateAccess?>(null) { AppStateAccess(activityClass) } ?: return
        ModuleHelper.findAndHookMethod(activityClass, "onCreateOptionsMenu", Menu::class.java, object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val act = param.thisObject as? Activity ?: return
                val previous = XposedHelpers.removeAdditionalInstanceField(act, APP_STATE_ITEM) as? WeakReference<*>
                if (param.throwable != null || param.result != true) return
                val menu = param.getArg(0) as? Menu ?: return
                val existing = menu.findItem(APP_STATE_ID)
                if (existing != null && existing !== previous?.get()) return
                val target = access.current(act)
                val title = if (target == null) 0 else act.resources.getIdentifier(
                    if (target.enabled) "app_manager_disable_text" else "app_manager_enable_text", "string", act.packageName
                )
                // The host also uses item 2 for uninstall, rollback and clearing app data.
                val native = menu.findItem(2)
                if (target == null || title == 0 ||
                    (native != null && native.isVisible && native.isEnabled && TextUtils.equals(native.title, act.getText(title)))) {
                    if (existing != null) menu.removeItem(APP_STATE_ID)
                    return
                }
                val item = existing?.setTitle(title) ?: menu.add(0, APP_STATE_ID, 1, title)
                val icon = act.resources.getIdentifier("action_button_stop", "drawable", act.packageName)
                if (icon != 0) item.setIcon(icon)
                item.setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)

                // Only this item's listener can request a change. Rebuilding the menu cancels pending confirmations.
                val owner = WeakReference(item)
                fun current(): Boolean {
                    if (XposedHelpers.getAdditionalInstanceField(act, APP_STATE_ITEM) !== owner ||
                        menu.findItem(APP_STATE_ID) !== item || !item.isEnabled || !item.isVisible) return false
                    if (access.current(act) == target) return true
                    if (!act.isFinishing && !act.isDestroyed) act.invalidateOptionsMenu()
                    return false
                }
                item.setOnMenuItemClickListener {
                    ModuleHelper.guarded {
                        if (!current()) return@guarded
                        if (target.system && target.enabled) {
                            val res = ModuleHelper.getModuleRes(act)
                            AlertDialog.Builder(act)
                                .setTitle(res.getString(R.string.disable_app_title))
                                .setMessage(target.pkg + "\n\n" + res.getString(R.string.disable_app_text))
                                .setPositiveButton(android.R.string.ok) { _, _ ->
                                    ModuleHelper.guarded { if (current()) setAppState(act, target) }
                                }
                                .setNegativeButton(android.R.string.cancel, null).show()
                        } else {
                            setAppState(act, target)
                        }
                    }
                    true
                }
                XposedHelpers.setAdditionalInstanceField(act, APP_STATE_ITEM, owner)
            }
        })
    }

    @JvmStatic
    fun AppsRestrictHook(lpparam: PackageReadyParam) {
        val appManageUtils = XposedHelpers.findClassIfExists("com.miui.appmanager.AppManageUtils", lpparam.classLoader)
        if (appManageUtils == null) {
            XposedHelpers.log("AppsRestrictHook", "Cannot find AppManageUtils class!")
        } else {
            val mGetAppInfo = XposedHelpers.findMethodsByExactParameters(
                appManageUtils,
                ApplicationInfo::class.java,
                Any::class.java,
                PackageManager::class.java,
                String::class.java,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType
            )
            if (mGetAppInfo.isEmpty()) {
                XposedHelpers.log("AppsRestrictHook", "Cannot find getAppInfo method!")
            } else {
                ModuleHelper.hookMethod(mGetAppInfo[0], object : MethodHook() {
                    override fun after(param: AfterHookCallback) {
                        if ((param.getArg(3) as? Int ?: -1) == 128 && (param.getArg(4) as? Int ?: -1) == 0) {
                            val appInfo = param.result as? ApplicationInfo ?: return
                            appInfo.flags = appInfo.flags and ApplicationInfo.FLAG_SYSTEM.inv()
                            param.result = appInfo
                        }
                    }
                })
            }
        }

        ModuleHelper.findAndHookMethod("com.miui.networkassistant.ui.fragment.ShowAppDetailFragment", lpparam.classLoader, "initFirewallData", object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val mAppInfo = XposedHelpers.getObjectField(param.thisObject, "mAppInfo")
                if (mAppInfo != null) XposedHelpers.setBooleanField(mAppInfo, "isSystemApp", false)
            }
        })

        ModuleHelper.hookAllMethods("com.miui.networkassistant.service.FirewallService", lpparam.classLoader, "setSystemAppWifiRuleAllow", HookerClassHelper.DO_NOTHING)
    }

    @JvmStatic
    @Suppress("UNCHECKED_CAST")
    fun AppsRestrictPowerHook(lpparam: PackageReadyParam) {
        ModuleHelper.findAndHookMethod("com.miui.powerkeeper.provider.PowerKeeperConfigureManager", lpparam.classLoader, "pkgHasIcon", String::class.java, HookerClassHelper.returnConstant(true))

        ModuleHelper.findAndHookMethod("com.miui.powerkeeper.provider.PreSetGroup", lpparam.classLoader, "initGroup", object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val mGroupHeadUidMap = XposedHelpers.getStaticObjectField(
                    XposedHelpers.findClass("com.miui.powerkeeper.provider.PreSetGroup", lpparam.classLoader),
                    "mGroupHeadUidMap"
                ) as? MutableMap<String, Int> ?: return
                mGroupHeadUidMap.clear()
            }
        })

        ModuleHelper.findAndHookMethod("com.miui.powerkeeper.provider.PreSetApp", lpparam.classLoader, "isPreSetApp", String::class.java, HookerClassHelper.returnConstant(false))
        ModuleHelper.hookAllMethods("com.miui.powerkeeper.utils.Utils", lpparam.classLoader, "pkgHasIcon", HookerClassHelper.returnConstant(true))
    }

    @JvmStatic
    fun PersistBatteryOptimizationHook(lpparam: PackageReadyParam) {
        ModuleHelper.hookAllMethods("com.miui.powerkeeper.utils.CommonAdapter", lpparam.classLoader, "addPowerSaveWhitelistApps", HookerClassHelper.DO_NOTHING)
        ModuleHelper.hookAllMethods("com.miui.powerkeeper.millet.MilletPolicy", lpparam.classLoader, "dealSleepModeWhiteList", object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val addWhiteList = param.getArg(1) as? Boolean ?: false
                if (addWhiteList) {
                    param.returnAndSkip(null)
                }
            }
        })
        ModuleHelper.findAndHookMethod("com.miui.powerkeeper.statemachine.ForceDozeController", lpparam.classLoader, "restoreWhiteListAppsIfQuitForceIdle", HookerClassHelper.DO_NOTHING)
    }

    private const val SIDE_BAR_SOURCE = 9999

    private class SideBarTouch(private val original: View.OnTouchListener) : View.OnTouchListener {
        // The host listener handles the synthetic swipe. Ordinary touches fall through to View.onTouchEvent.
        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(view: View, event: MotionEvent) =
            event.source == SIDE_BAR_SOURCE && original.onTouch(view, event)
    }

    internal class SideBarReceiver(private val keepSwipe: Boolean) : BroadcastReceiver() {
        private val action = GlobalActions.ACTION_PREFIX + "ShowSideBar"
        private var target: WeakReference<ImageView>? = null

        fun owns(view: Any?) = view != null && target?.get() === view

        fun attach(view: ImageView) {
            if (owns(view)) return
            // The host installs its listener and background before attaching this handle.
            val touch = if (keepSwipe) null else {
                val info = XposedHelpers.getObjectField(view, "mListenerInfo") ?: return
                XposedHelpers.getObjectField(info, "mOnTouchListener") as? View.OnTouchListener ?: return
            }
            if (target == null && !ModuleHelper.registerModuleReceiver(
                    view.context, action, this, IntentFilter(action), Context.RECEIVER_EXPORTED)) return
            target = WeakReference(view)
            if (touch != null && touch !is SideBarTouch) {
                // Only filter swipes on this handle. The host retains its own click and accessibility dispatch.
                @SuppressLint("ClickableViewAccessibility")
                view.setOnTouchListener(SideBarTouch(touch))
            }
            view.background = null
        }

        fun detach(view: View) {
            if (!owns(view)) return
            target = null
            ModuleHelper.unregisterModuleReceiver(action)
        }

        override fun onReceive(context: Context, intent: Intent) {
            ModuleHelper.guarded("Various.sideBarReceiver") {
                if (intent.action != action) return@guarded
                val view = target?.get()?.takeIf { it.isAttachedToWindow } ?: return@guarded
                val prefs = view.context.getSharedPreferences("sp_video_box", 0)
                val stored = prefs.getInt("dock_line_location", 0)
                val pos = intent.getBundleExtra("actionInfo")?.getInt("inDirection", stored) ?: stored
                if (pos !in 0..1) return@guarded
                if (pos != stored) prefs.edit { putInt("dock_line_location", pos) }
                showSideBar(view, pos)
            }
        }
    }

    private fun showSideBar(view: View, dockLocation: Int) {
        val location = IntArray(2)
        view.getLocationOnScreen(location)
        val now = SystemClock.uptimeMillis()
        fun dispatch(action: Int, delay: Long, distance: Int) {
            val x = if (dockLocation == 0) distance else location[0] - distance
            val event = MotionEvent.obtain(now, now + delay, action, x.toFloat(), location[1] + 15f, 0)
            try {
                event.source = SIDE_BAR_SOURCE
                view.dispatchTouchEvent(event)
            } finally {
                event.recycle()
            }
        }
        dispatch(MotionEvent.ACTION_DOWN, 0, 4)
        dispatch(MotionEvent.ACTION_MOVE, 20, 160)
        dispatch(MotionEvent.ACTION_UP, 21, 160)
    }

    private class SideBarSampler(
        val helper: Class<*>,
        val handle: Class<*>,
        val view: Field?,
        val start: Method?
    )

    private fun findSideBarSampler(loader: ClassLoader): SideBarSampler? {
        val named = XposedHelpers.findClassIfExists(
            "com.android.systemui.navigationbar.gestural.RegionSamplingHelper", loader
        )
        // Global builds rename the sampler. Resolve it through the handle, never a short helper name alone.
        val handle = if (named != null) ImageView::class.java else listOf("v5.f", "x5.f")
            .mapNotNull { XposedHelpers.findClassIfExists(it, loader) }
            .singleOrNull { it.superclass === ImageView::class.java } ?: return null
        val helper = named ?: handle.declaredFields.singleOrNull {
            !Modifier.isStatic(it.modifiers) &&
                View.OnAttachStateChangeListener::class.java.isAssignableFrom(it.type) &&
                View.OnLayoutChangeListener::class.java.isAssignableFrom(it.type)
        }?.type ?: return null
        val view = helper.declaredFields.singleOrNull {
            !Modifier.isStatic(it.modifiers) && it.type === View::class.java
        }?.apply { isAccessible = true }
        val start = XposedHelpers.findMethodsByExactParameters(helper, Void.TYPE, Rect::class.java)
            .singleOrNull { !Modifier.isStatic(it.modifiers) }
        if (named == null && (view == null || start == null)) return null
        return SideBarSampler(helper, handle, view, start)
    }

    @JvmStatic
    fun AddSideBarExpandReceiverHook(lpparam: PackageReadyParam) {
        val sampler = ModuleHelper.guarded<SideBarSampler?>(null) {
            findSideBarSampler(lpparam.classLoader)
        } ?: return
        val helper = sampler.helper
        val keepSwipe = MainModule.mPrefs.getBoolean("various_swipe_expand_sidebar")
        val receiver = SideBarReceiver(keepSwipe)
        val detach = ModuleHelper.findAndHookMethod(helper, "onViewDetachedFromWindow", View::class.java, object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                receiver.detach(param.getArg(0) as? View ?: return)
            }
        }) ?: return
        val attach = ModuleHelper.findAndHookMethod(helper, "onViewAttachedToWindow", View::class.java, object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.throwable != null) return
                val target = param.getArg(0) as? ImageView ?: return
                if (!sampler.handle.isInstance(target)) return
                if (sampler.view != null && sampler.view.get(param.thisObject) !== target) return
                receiver.attach(target)
            }
        })
        if (attach == null) {
            detach.unhook()
            return
        }
        if (!keepSwipe) {
            MainModule.getResHooks().setDensityReplacement("com.miui.securitycenter", "dimen", "sidebar_height_default", 8f)
            MainModule.getResHooks().setDensityReplacement("com.miui.securitycenter", "dimen", "sidebar_height_vertical", 8f)
        }
        val start = sampler.start ?: return
        val view = sampler.view ?: return
        ModuleHelper.hookMethod(start, object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                if (receiver.owns(view.get(param.thisObject))) param.returnAndSkip(null)
            }
        })
    }

    @JvmStatic
    fun InterceptPermHook(lpparam: PackageReadyParam) {
        val interceptBaseFragmentClass = XposedHelpers.findClassIfExists(
            "com.miui.permcenter.privacymanager.InterceptBaseFragment",
            lpparam.classLoader
        )
        if (interceptBaseFragmentClass == null) {
            XposedHelpers.log("InterceptPermHook", "Cannot find InterceptBaseFragment class!")
            return
        }
        val innerClasses = interceptBaseFragmentClass.declaredClasses
        var handlerClass: Class<*>? = null
        for (innerClass in innerClasses) {
            if (Handler::class.java.isAssignableFrom(innerClass)) {
                handlerClass = innerClass
                break
            }
        }
        if (handlerClass != null) {
            ModuleHelper.hookAllConstructors(handlerClass, object : MethodHook() {
                override fun before(param: BeforeHookCallback) {
                    if (param.getArgsCount() == 2) {
                        param.args[1] = 0
                    }
                }
            })
            val methods = XposedHelpers.findMethodsByExactParameters(handlerClass, Void.TYPE, Int::class.javaPrimitiveType)
            if (methods.isNotEmpty()) {
                ModuleHelper.hookMethod(methods[0], object : MethodHook() {
                    override fun before(param: BeforeHookCallback) {
                        param.args[0] = 0
                    }
                })
            }
        }
    }

    @JvmStatic
    fun PrivacyAppsLayoutHook(lpparam: PackageReadyParam) {
        ModuleHelper.findAndHookMethod("com.miui.privacyapps.ui.PrivacyAppsActivity", lpparam.classLoader, "onCreate", Bundle::class.java, object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val act = param.thisObject as? Activity ?: return
                val gridViewId = act.resources.getIdentifier("privacy_apps_gridview", "id", "com.miui.securitycenter")
                val gridView = act.findViewById<GridView>(gridViewId)
                gridView?.numColumns = 4
                val params = gridView?.layoutParams as? LinearLayout.LayoutParams
                if (params != null) {
                    params.rightMargin = HookUtils.dp2px(16f).toInt()
                    params.leftMargin = params.rightMargin
                    gridView.layoutParams = params
                }
            }
        })
    }

    @JvmStatic
    fun NoLowBatteryWarningHook() {
        val settingHook = object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val key = param.getArg(1) as? String ?: return
                if ("low_battery_dialog_disabled" == key) param.returnAndSkip(1)
                else if ("low_battery_sound" == key) param.returnAndSkip(null)
            }
        }
        ModuleHelper.hookAllMethods(Settings.System::class.java, "getInt", settingHook)
        ModuleHelper.hookAllMethods(Settings.Global::class.java, "getString", settingHook)
    }

    @JvmStatic
    fun OpenByDefaultHook(lpparam: PackageReadyParam) {
        val hostUser = XposedHelpers.callStaticMethod(UserHandle::class.java, "myUserId") as? Int ?: return
        var defaultViewId = -1
        ModuleHelper.findAndHookMethod("com.miui.appmanager.ApplicationsDetailsActivity", lpparam.classLoader, "initView", object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val act = param.thisObject as? Activity ?: return
                if (act.intent.getIntExtra("miui.intent.extra.USER_ID", hostUser) != hostUser) return
                if (defaultViewId == -1) {
                    defaultViewId = act.resources.getIdentifier("am_detail_default", "id", "com.miui.securitycenter")
                    if (defaultViewId != 0) {
                        MainModule.getResHooks().setResReplacement("com.miui.securitycenter", "string", "app_manager_default_open_title", R.string.various_open_by_default_title)
                    }
                }
            }
        })

        ModuleHelper.findAndHookMethod("com.miui.appmanager.ApplicationsDetailsActivity", lpparam.classLoader, "onClick", View::class.java, object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val view = param.getArg(0) as? View ?: return
                if (defaultViewId > 0 && view.id == defaultViewId) {
                    val act = param.thisObject as? Activity ?: return
                    if (act.intent.getIntExtra("miui.intent.extra.USER_ID", hostUser) != hostUser) return
                    val intent = Intent("android.settings.APP_OPEN_BY_DEFAULT_SETTINGS")
                    val pkgName = act.intent.getStringExtra("package_name")?.takeIf { it.isNotEmpty() } ?: return
                    intent.data = Uri.fromParts("package", pkgName, null)
                    try {
                        act.startActivity(intent)
                    } catch (_: android.content.ActivityNotFoundException) {
                        return
                    }
                    param.returnAndSkip(null)
                }
            }
        })
    }

    @JvmStatic
    fun SkipSecurityScanHook(lpparam: PackageReadyParam) {
        val skipScan = object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                param.returnAndSkip(ArrayList<Any>())
            }
        }
        ModuleHelper.findAndHookMethod("com.miui.securityscan.model.ModelFactory", lpparam.classLoader, "produceSystemGroupModel", Context::class.java, skipScan)
        ModuleHelper.findAndHookMethod("com.miui.securityscan.model.ModelFactory", lpparam.classLoader, "produceManualGroupModel", Context::class.java, skipScan)
        ModuleHelper.findAndHookMethod("com.miui.common.customview.ScoreTextView", lpparam.classLoader, "setScore", Int::class.javaPrimitiveType, object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                param.args[0] = 100
            }
        })
        ModuleHelper.findAndHookMethod(ContentResolver::class.java, "call", Uri::class.java, String::class.java, String::class.java, Bundle::class.java, object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                if ("callPreference" == param.getArg(1) as? String && "GET" == param.getArg(2) as? String) {
                    val extras = param.getArg(3) as? Bundle ?: return
                    if ("latest_optimize_date" == extras.getString("key")) {
                        val res = Bundle()
                        res.putLong("latest_optimize_date", java.lang.System.currentTimeMillis() - 10000)
                        param.returnAndSkip(res)
                    }
                }
            }
        })
        ModuleHelper.findAndHookMethod("com.miui.securityscan.ui.main.MainContentFrame", lpparam.classLoader, "onClick", View::class.java, HookerClassHelper.DO_NOTHING)
    }

    @JvmStatic
    fun SmartClipboardActionHook(lpparam: PackageReadyParam) {
        val opt = MainModule.mPrefs.getStringAsInt("various_clipboard_defaultaction", 1)
        if (opt == 3) {
            ModuleHelper.findAndHookMethod("com.lbe.security.ui.ClipboardTipDialog", lpparam.classLoader, "customReadClipboardDialog", Context::class.java, String::class.java, HookerClassHelper.returnConstant(false))
        } else {
            ModuleHelper.findAndHookMethod("com.lbe.security.ui.ClipboardTipDialog", lpparam.classLoader, "customReadClipboardDialog", Context::class.java, String::class.java, HookerClassHelper.returnConstant(true))

            try {
                val securityPromptHandler = XposedHelpers.findClassIfExists(
                    "com.lbe.security.ui.SecurityPromptHandler",
                    lpparam.classLoader
                ) ?: return
                ModuleHelper.hookAllMethods(securityPromptHandler, "handleNewRequest", object : MethodHook() {
                    override fun before(param: BeforeHookCallback) {
                        val permissionRequest = param.getArg(0) ?: return
                        val permId = XposedHelpers.callMethod(permissionRequest, "getPermission") as? Long ?: return
                        if (permId == 274877906944L) {
                            XposedHelpers.setAdditionalInstanceField(param.thisObject, "currentStopped", XposedHelpers.getBooleanField(param.thisObject, "mStopped"))
                        }
                    }

                    override fun after(param: AfterHookCallback) {
                        val permissionRequest = param.getArg(0) ?: return
                        val permId = XposedHelpers.callMethod(permissionRequest, "getPermission") as? Long ?: return
                        if (permId == 274877906944L) {
                            val mStopped = XposedHelpers.getAdditionalInstanceField(param.thisObject, "currentStopped") as? Boolean ?: return
                            if (mStopped) {
                                XposedHelpers.callMethod(param.thisObject, "gotChoice", 3, true, true)
                            }
                            XposedHelpers.removeAdditionalInstanceField(param.thisObject, "currentStopped")
                        }
                    }
                })
            } catch (t: Throwable) {
                RuntimeFatality.throwIfFatal(t)
                XposedHelpers.log(t)
            }
        }
    }

    @JvmStatic
    fun ShowTempInBatteryHook(lpparam: PackageReadyParam) {
        val fragment = XposedHelpers.findClassIfExists("com.miui.powercenter.BatteryFragment", lpparam.classLoader) ?: return
        // Obfuscated names vary. Only hook a locally declared handler with one weak owner.
        val (message, owner) = fragment.declaredClasses.mapNotNull { type ->
            if (!Handler::class.java.isAssignableFrom(type)) return@mapNotNull null
            val method = XposedHelpers.findMethodExactIfExists(type, "handleMessage", Message::class.java)
                ?: return@mapNotNull null
            if (method.declaringClass !== type || method.returnType != Void.TYPE) return@mapNotNull null
            val field = type.declaredFields.singleOrNull {
                !Modifier.isStatic(it.modifiers) && WeakReference::class.java.isAssignableFrom(it.type)
            } ?: return@mapNotNull null
            method to field
        }.singleOrNull() ?: return
        owner.isAccessible = true
        ModuleHelper.hookMethod(message, object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.throwable != null || (param.getArg(0) as? Message)?.what != 1) return
                val frag = (owner.get(param.thisObject) as? WeakReference<*>)?.get() ?: return
                if (!fragment.isInstance(frag)) return
                val activity = XposedHelpers.callMethod(frag, "getActivity") as? Activity ?: return
                val battery = activity.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED), Context.RECEIVER_NOT_EXPORTED)
                    ?: return
                if (!battery.hasExtra("temperature")) return
                val temp = battery.getIntExtra("temperature", 0) / 10
                val resources = activity.resources
                val locale = resources.configuration.locales[0]
                fun label(name: String): TextView? {
                    val id = resources.getIdentifier(name, "id", activity.packageName)
                    return if (id == 0) null else activity.findViewById<View>(id) as? TextView
                }
                val state = label("current_temperature_state")
                val symbol = label("temp_symbol")
                val digits = if (symbol == null) null else label("current_temperature_value")
                if (symbol != null && digits != null) {
                    digits.text = String.format(locale, "%d", temp)
                    digits.visibility = View.VISIBLE
                    symbol.visibility = View.VISIBLE
                    state?.visibility = View.GONE
                } else {
                    state?.text = String.format(locale, "%d℃", temp)
                }
            }
        })
    }

    @JvmStatic
    fun DisableDockSuggestHook(lpparam: PackageReadyParam) {
        val clearHook = object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val blackList = ArrayList<String>()
                blackList.add("xx.yy.zz")
                var topMethod = 10
                val stackTrace = Thread.currentThread().stackTrace
                for (el in stackTrace) {
                    if (el != null && topMethod < 20 && (el.className.contains("edit.DockAppEditActivity") || el.className.contains("BubblesSettings"))) {
                        return
                    }
                    topMethod++
                }
                param.returnAndSkip(blackList)
            }
        }
        ModuleHelper.hookAllMethodsSilently("android.util.MiuiMultiWindowUtils", lpparam.classLoader, "getFreeformSuggestionList", clearHook)
    }

    @JvmStatic
    @Suppress("UNCHECKED_CAST")
    fun UnlockClipboardAndLocationHook(lpparam: PackageReadyParam) {
        ModuleHelper.findAndHookMethod("com.miui.permcenter.settings.PrivacyLabActivity", lpparam.classLoader, "onCreateFragment", object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val utilCls = XposedHelpers.findClassIfExists("com.miui.permcenter.utils.h", lpparam.classLoader)
                if (utilCls != null) {
                    val fm = ModuleHelper.getStaticObjectFieldSilently(utilCls, "b")
                    if (fm != ModuleHelper.NOT_EXIST_SYMBOL) {
                        try {
                            val featMap = fm as? MutableMap<String, Int> ?: return
                            featMap["mi_lab_ai_clipboard_enable"] = 0
                            featMap["mi_lab_blur_location_enable"] = 0
                        } catch (fatal: Throwable) {
                            RuntimeFatality.throwIfFatal(fatal)
                        }
                    }
                }
            }
        })
    }

    @JvmStatic
    fun AlarmCompatHook(pkg: String) {
        ModuleHelper.findAndHookMethod(Settings.System::class.java, "getStringForUser",
            ContentResolver::class.java, String::class.java, Integer.TYPE, object : MethodHook() {
                override fun after(param: AfterHookCallback) {
                    if (param.getArg(1) != "next_alarm_formatted" || param.throwable != null || param.isSkipped) return
                    val prefs = MainModule.mPrefs
                    if (!prefs.getBoolean("various_alarmcompat") ||
                        (prefs["various_alarmcompat_apps"] as? Set<*>)?.contains(pkg) != true) return
                    // Keep the caller's resolver and user. The MIUI key bypasses this branch.
                    val value = (param.member as Method).invoke(null, param.getArg(0), "next_alarm_clock_formatted", param.getArg(2))
                    if (value is String) param.result = value
                }
            })
    }

    @JvmStatic
    fun AlarmCompatServiceHook(lpparam: SystemServerStartingParam) {
        ModuleHelper.findAndHookMethod("com.android.server.alarm.AlarmManagerService", lpparam.classLoader,
            "getNextAlarmClockImpl", Integer.TYPE, object : MethodHook() {
                override fun after(param: AfterHookCallback) {
                    // The server context reads user 0. Never substitute that user's clock for another profile.
                    if (param.throwable != null || param.isSkipped || param.getArg(0) != 0) return
                    val uid = Binder.getCallingUid()
                    if (uid !in 0 until 100_000) return
                    val prefs = MainModule.mPrefs
                    if (!prefs.getBoolean("various_alarmcompat")) return
                    val apps = prefs["various_alarmcompat_apps"] as? Set<*> ?: return
                    if (apps.isEmpty()) return
                    val context = XposedHelpers.callMethod(param.thisObject, "getContext") as? Context ?: return
                    val pkg = context.packageManager.getNameForUid(uid) ?: return
                    if (pkg !in apps) return

                    val time = ModuleHelper.getNextMIUIAlarmTime(context)
                    if (time < 0) return
                    val original = param.result as? AlarmManager.AlarmClockInfo
                    if (original?.triggerTime == time) return
                    param.result = if (time == 0L) null else AlarmManager.AlarmClockInfo(time, null)
                }
            })
    }

    @JvmStatic
    fun AnswerCallInHeadUpHook(lpparam: PackageReadyParam) {
        ModuleHelper.findAndHookMethod("com.android.incallui.InCallPresenter", lpparam.classLoader, "answerIncomingCall", Context::class.java, String::class.java, Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType, object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                if (param.getArg(3) != true || !MainModule.mPrefs.getBoolean("various_answerinheadup")) return
                val top = ProcessManager.getForegroundInfo()?.mForegroundPackageName
                if (!top.isNullOrBlank() && !ProcessTarget.Launcher.matches(top)) param.args[3] = false
            }
        })
    }

    @JvmStatic
    fun ShowCallUIHook(lpparam: PackageReadyParam) {
        val loader = lpparam.classLoader
        val presenter = XposedHelpers.findClassIfExists("com.android.incallui.InCallPresenter", loader) ?: return
        val state = XposedHelpers.findClassIfExists("com.android.incallui.InCallPresenter\$InCallState", loader) ?: return
        val context = XposedHelpers.findFieldIfExists(presenter, "mContext") ?: return
        val show = XposedHelpers.findMethodExactIfExists(presenter, "showInCall", Boolean::class.javaPrimitiveType,
            Boolean::class.javaPrimitiveType) ?: return
        val notifier = XposedHelpers.findFieldIfExists(presenter, "mStatusBarNotifier")
        val cancel = notifier?.let { XposedHelpers.findMethodExactIfExists(it.type, "cancelInCall") }
        ModuleHelper.findAndHookMethod(presenter, "startUi", state, object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                if (param.throwable != null || param.isSkipped || param.result != true) return
                if ((param.getArg(0) as? Enum<*>)?.name != "INCOMING") return
                val owner = param.thisObject ?: return
                when (MainModule.mPrefs.getStringAsInt("various_showcallui", 0)) {
                    1 -> {
                        val resolver = (context.get(owner) as? Context)?.contentResolver ?: return
                        if (Settings.Global.getInt(resolver, HookUtils.modulePkg + ".foreground.fullscreen", -1) != 0) return
                    }
                    2 -> Unit
                    3 -> {
                        val resolver = (context.get(owner) as? Context)?.contentResolver ?: return
                        val top = Settings.Global.getString(resolver, HookUtils.modulePkg + ".foreground.package") ?: return
                        if (!ProcessTarget.Launcher.matches(top)) return
                    }
                    else -> return
                }
                show.invoke(owner, false, false)
                if (cancel != null) notifier.get(owner)?.let { cancel.invoke(it) }
            }
        })
    }

    @JvmStatic
    fun InCallBrightnessHook(lpparam: PackageReadyParam) {
        ModuleHelper.findAndHookMethod("com.android.incallui.InCallActivity", lpparam.classLoader, "onCreate", Bundle::class.java, object : MethodHook() {
            override fun after(param: AfterHookCallback) {
                val act = param.thisObject as? Activity ?: return

                var opt = MainModule.mPrefs.getStringAsInt("various_calluibright_type", 0)
                if (opt == 1 || opt == 2) {
                    val presenter = XposedHelpers.callStaticMethod(
                        XposedHelpers.findClass("com.android.incallui.InCallPresenter", lpparam.classLoader),
                        "getInstance"
                    )
                    if (presenter == null) {
                        XposedHelpers.log("InCallBrightnessHook", "InCallPresenter is null")
                        return
                    }

                    val state = XposedHelpers.callMethod(presenter, "getInCallState")?.toString() ?: ""
                    if (opt == 1 && state != "INCOMING") return
                    else if (opt == 2 && state != "OUTGOING" && state != "PENDING_OUTGOING") return
                }

                val key = "various_calluibright_night"
                val checkNight = MainModule.mPrefs.getBoolean(key)
                if (checkNight) {
                    val startHour = MainModule.mPrefs.getInt(key + "_start_hour", 0)
                    val startMinute = MainModule.mPrefs.getInt(key + "_start_minute", 0)
                    val endHour = MainModule.mPrefs.getInt(key + "_end_hour", 0)
                    val endMinute = MainModule.mPrefs.getInt(key + "_end_minute", 0)

                    val formatter = SimpleDateFormat("H:m", Locale.ENGLISH)
                    formatter.timeZone = TimeZone.getDefault()
                    val start = formatter.parse("$startHour:$startMinute") ?: return
                    val end = formatter.parse("$endHour:$endMinute") ?: return
                    val now = formatter.parse(formatter.format(Date())) ?: return

                    val isNight = if (start.before(end)) now.after(start) && now.before(end) else now.before(end) || now.after(start)
                    if (isNight) return
                }

                val params = act.window.attributes
                val value = MainModule.mPrefs.getInt("various_calluibright_val", 0)
                if (value == 0) return
                params.screenBrightness = value / 100f
                act.window.setAttributes(params)
            }
        })
    }

    private fun createTitleTextView(context: Context, lp: ViewGroup.LayoutParams, resId: Int): TextView {
        val tv = TextView(context)
        tv.maxLines = 1
        @Suppress("DEPRECATION")
        tv.setSingleLine(true)
        tv.gravity = Gravity.START
        tv.layoutParams = lp
        @Suppress("DEPRECATION")
        tv.setTextAppearance(resId.takeIf { it != -1 } ?: android.R.style.TextAppearance_DeviceDefault)
        return tv
    }

    private fun createValueTextView(context: Context, lp: ViewGroup.LayoutParams, resId: Int, gravity: Int): TextView {
        val tv = TextView(context)
        tv.maxLines = 1
        @Suppress("DEPRECATION")
        tv.setSingleLine(true)
        tv.gravity = gravity
        tv.ellipsize = TextUtils.TruncateAt.START
        tv.layoutParams = lp
        @Suppress("DEPRECATION")
        tv.setTextAppearance(resId.takeIf { it != -1 } ?: android.R.style.TextAppearance_DeviceDefault)
        return tv
    }

    @JvmStatic
    fun AppInfoDuringMiuiInstallHook(lpparam: PackageReadyParam) {
        val appInfoViewObjectClass = XposedHelpers.findClassIfExists("com.miui.packageInstaller.ui.listcomponets.AppInfoViewObject", lpparam.classLoader)
        if (appInfoViewObjectClass != null) {
            val viewHolderClass = XposedHelpers.findClassIfExists("com.miui.packageInstaller.ui.listcomponets.AppInfoViewObject\$ViewHolder", lpparam.classLoader)
            val methods = XposedHelpers.findMethodsByExactParameters(appInfoViewObjectClass, Void.TYPE, viewHolderClass)
            if (methods.isEmpty()) {
                XposedHelpers.log("AppInfoDuringMiuiInstallHook", "Cannot find appropriate method")
                return
            }
            val apkInfoClass = XposedHelpers.findClassIfExists("com.miui.packageInstaller.model.ApkInfo", lpparam.classLoader)

            val fields = appInfoViewObjectClass.declaredFields
            var apkInfoFieldName: String? = null
            for (field in fields) {
                if (apkInfoClass != null && apkInfoClass.isAssignableFrom(field.type)) {
                    apkInfoFieldName = field.name
                    break
                }
            }
            if (apkInfoFieldName == null) return
            val finalApkInfoFieldName = apkInfoFieldName
            ModuleHelper.hookMethod(methods[0], object : MethodHook() {
                override fun after(param: AfterHookCallback) {
                    val viewHolder = param.getArg(0) ?: return
                    val tvAppVersion = XposedHelpers.callMethod(viewHolder, "getTvDes") as? TextView ?: return
                    val tvAppSize = XposedHelpers.callMethod(viewHolder, "getAppSize") as? TextView ?: return
                    val tvAppName = XposedHelpers.callMethod(viewHolder, "getTvAppName") as? TextView ?: return

                    val appNameLp = tvAppName.layoutParams as? ViewGroup.MarginLayoutParams
                    if (appNameLp != null) {
                        appNameLp.topMargin = 0
                        tvAppName.layoutParams = appNameLp
                    }

                    val apkInfo = XposedHelpers.getObjectField(param.thisObject, finalApkInfoFieldName)
                    val mAppInfo = XposedHelpers.callMethod(apkInfo, "getInstalledPackageInfo") as? ApplicationInfo
                    val mPkgInfo = XposedHelpers.callMethod(apkInfo, "getPackageInfo") as? PackageInfo ?: return
                    val modRes = ModuleHelper.getModuleRes(tvAppVersion.context)
                    val builder = SpannableStringBuilder()
                    builder.append(modRes.getString(R.string.various_installappinfo_vername)).append(": ")
                    if (mAppInfo != null) builder.append((XposedHelpers.callMethod(apkInfo, "getInstalledVersionName") as? String) ?: "").append(" ➟ ")
                    builder.append(mPkgInfo.versionName).append("\n")
                    builder.append(tvAppSize.text).append("\n")
                    builder.append(modRes.getString(R.string.various_installappinfo_vercode)).append(": ")
                    if (mAppInfo != null) builder.append((XposedHelpers.callMethod(apkInfo, "getInstalledVersionCode") as? Int)?.toString() ?: "").append(" ➟ ")
                    builder.append(mPkgInfo.longVersionCode.toString()).append("\n")
                    builder.append(modRes.getString(R.string.various_installappinfo_sdk)).append(": ")
                    if (mAppInfo != null) builder.append(mAppInfo.minSdkVersion.toString()).append("-").append(mAppInfo.targetSdkVersion.toString()).append(" ➟ ")
                    builder.append(mPkgInfo.applicationInfo?.minSdkVersion?.toString() ?: "").append("-").append(mPkgInfo.applicationInfo?.targetSdkVersion?.toString() ?: "")

                    tvAppVersion.text = builder
                    @Suppress("DEPRECATION")
                    tvAppVersion.setSingleLine(false)
                    tvAppVersion.maxLines = 10
                    val layout = tvAppVersion.parent as? LinearLayout
                    val versionSizeLp = layout?.layoutParams as? ViewGroup.MarginLayoutParams
                    if (versionSizeLp != null) {
                        versionSizeLp.topMargin = 0
                        layout.layoutParams = versionSizeLp
                    }
                    layout?.removeAllViews()
                    layout?.addView(tvAppVersion)
                }
            })
        } else {
            val installActivity = XposedHelpers.findClassIfExists("com.android.packageinstaller.PackageInstallerActivity", lpparam.classLoader)
            if (installActivity == null) {
                XposedHelpers.log("AppInfoDuringMiuiInstallHook", "Cannot find appropriate activity")
                return
            }
            val methods = XposedHelpers.findMethodsByExactParameters(installActivity, Void.TYPE, String::class.java)
            if (methods.isEmpty()) {
                XposedHelpers.log("AppInfoDuringMiuiInstallHook", "Cannot find appropriate method")
                return
            }
            for (method in methods) {
                ModuleHelper.hookMethod(method, object : MethodHook() {
                    override fun after(param: AfterHookCallback) {
                        val act = param.thisObject as? Activity ?: return
                        val version = act.findViewById<TextView>(act.resources.getIdentifier("install_version", "id", lpparam.packageName))
                            ?: return
                        val fPkgInfo = XposedHelpers.findFirstFieldByExactType(act.javaClass, PackageInfo::class.java)
                        val mPkgInfo = fPkgInfo.get(act) as? PackageInfo ?: return

                        val source = act.findViewById<TextView>(act.resources.getIdentifier("install_source", "id", lpparam.packageName))
                        source?.gravity = Gravity.CENTER_HORIZONTAL
                        source?.text = mPkgInfo.packageName

                        val mAppInfo = try {
                            act.packageManager.getPackageInfo(mPkgInfo.packageName, 0)
                        } catch (fatal: Throwable) {
                            if (fatal is OutOfMemoryError || fatal is ThreadDeath || fatal is VirtualMachineError) throw fatal
                            null
                        }

                        val modRes = ModuleHelper.getModuleRes(act)
                        val builder = SpannableStringBuilder()
                        builder.append(modRes.getString(R.string.various_installappinfo_vername)).append(":\t\t")
                        if (mAppInfo != null) builder.append(mAppInfo.versionName ?: "").append("  ➟  ")
                        builder.append(mPkgInfo.versionName).append("\n")
                        builder.append(modRes.getString(R.string.various_installappinfo_vercode)).append(":\t\t")
                        if (mAppInfo != null) builder.append(mAppInfo.versionCode.toString()).append("  ➟  ")
                        builder.append(mPkgInfo.versionCode.toString()).append("\n")
                        builder.append(modRes.getString(R.string.various_installappinfo_sdk)).append(":\t\t")
                        if (mAppInfo != null) builder.append(mAppInfo.applicationInfo?.minSdkVersion?.toString() ?: "").append("-").append(mAppInfo.applicationInfo?.targetSdkVersion?.toString() ?: "").append("  ➟  ")
                        builder.append(mPkgInfo.applicationInfo?.minSdkVersion?.toString() ?: "").append("-").append(mPkgInfo.applicationInfo?.targetSdkVersion?.toString() ?: "")

                        version.gravity = Gravity.CENTER_HORIZONTAL
                        @Suppress("DEPRECATION")
                        version.setSingleLine(false)
                        version.maxLines = 10
                        version.text = builder
                        version.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.09f)
                    }
                })
            }
        }
    }

    @JvmStatic
    fun MiuiPackageInstallerHook(lpparam: PackageReadyParam) {
        ModuleHelper.findAndHookMethod("android.os.SystemProperties", lpparam.classLoader, "getBoolean", String::class.java, Boolean::class.javaPrimitiveType, object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                if ("persist.sys.allow_sys_app_update" == param.getArg(0) as? String) {
                    param.returnAndSkip(true)
                }
            }
        })
        ModuleHelper.findAndHookMethodSilently("com.miui.packageInstaller.InstallStart", lpparam.classLoader, "getCallingPackage", object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                param.returnAndSkip("com.android.fileexplorer")
            }
        })
    }

    @JvmStatic
    fun GboardPaddingHook(lpparam: PackageReadyParam) {
        val cls = XposedHelpers.findClass("android.os.SystemProperties", lpparam.classLoader)
        ModuleHelper.findAndHookMethod(cls, "get", String::class.java, object : MethodHook() {
            override fun before(param: BeforeHookCallback) {
                val key = param.getArg(0) as? String ?: return
                if (key == "ro.com.google.ime.kb_pad_port_b") {
                    val opt = MainModule.mPrefs.getInt("various_gboardpadding_port", 0)
                    if (opt > 0) param.returnAndSkip(opt.toString())
                } else if (key == "ro.com.google.ime.kb_pad_land_b") {
                    val opt = MainModule.mPrefs.getInt("various_gboardpadding_land", 0)
                    if (opt > 0) param.returnAndSkip(opt.toString())
                }
            }
        })
    }

    @JvmStatic
    fun FixInputMethodBottomMarginHook(lpparam: PackageReadyParam) {
        val inputMethodServiceInjectorClass = XposedHelpers.findClassIfExists("android.inputmethodservice.InputMethodServiceInjector", lpparam.classLoader)
        ModuleHelper.hookAllMethods(inputMethodServiceInjectorClass, "addMiuiBottomView", object : MethodHook() {
            private var isHooked = false
            override fun after(param: AfterHookCallback) {
                if (isHooked) return
                val sClassLoader = XposedHelpers.getStaticObjectField(inputMethodServiceInjectorClass, "sClassLoader") as? ClassLoader ?: return
                isHooked = true
                val inputMethodUtil = XposedHelpers.findClassIfExists("com.miui.inputmethod.InputMethodUtil", sClassLoader) ?: return
                XposedHelpers.setStaticBooleanField(inputMethodUtil, "sIsGestureLineEnable", false)
                ModuleHelper.findAndHookMethod(inputMethodUtil, "updateGestureLineEnable", Context::class.java, object : MethodHook() {
                    override fun before(param: BeforeHookCallback) {
                        XposedHelpers.setStaticBooleanField(inputMethodUtil, "sIsGestureLineEnable", false)
                        param.returnAndSkip(null)
                    }
                })
            }
        })
    }

    @JvmStatic
    internal fun shouldHideReportMenuItem(itemId: Int): Boolean = itemId == 4

    @JvmStatic
    fun HideReportButtonHook(lpparam: PackageReadyParam) {
        ModuleHelper.findAndHookMethod(
            "com.miui.appmanager.ApplicationsDetailsActivity",
            lpparam.classLoader,
            "onCreateOptionsMenu",
            Menu::class.java,
            object : MethodHook() {
                override fun after(param: AfterHookCallback) {
                    val menu = param.getArg(0) as? Menu ?: return
                    val reportMenu = menu.findItem(4)
                    if (reportMenu != null && shouldHideReportMenuItem(reportMenu.itemId)) {
                        reportMenu.isVisible = false
                    }
                }
            }
        )
    }

    @JvmStatic
    internal fun purifiedInstallerBoolean(prefKey: String): Boolean? = when (prefKey) {
        "ads_enable", "app_store_recommend", "secure_verify_enable" -> false
        "secure_verify_cloud_once" -> true
        else -> null
    }

    @JvmStatic
    internal fun purifiedInstallerSystemInt(prefKey: String): Int? =
        if (prefKey == "virus_scan_install") 0 else null

    @JvmStatic
    internal fun purifiedInstallerSecureInt(prefKey: String): Int? =
        if (prefKey == "miui_safe_mode") 0 else null

    @JvmStatic
    fun PurePackageInstallerHook(lpparam: PackageReadyParam) {
        ModuleHelper.findAndHookMethod(
            "android.app.SharedPreferencesImpl",
            lpparam.classLoader,
            "getBoolean",
            String::class.java,
            Boolean::class.javaPrimitiveType,
            object : MethodHook() {
                override fun before(param: BeforeHookCallback) {
                    val override = purifiedInstallerBoolean(param.getArg(0) as? String ?: return)
                    if (override != null) param.returnAndSkip(override)
                }
            }
        )
        ModuleHelper.findAndHookMethod(
            Settings.System::class.java,
            "getInt",
            ContentResolver::class.java,
            String::class.java,
            Int::class.javaPrimitiveType,
            object : MethodHook() {
                override fun before(param: BeforeHookCallback) {
                    val override = purifiedInstallerSystemInt(param.getArg(1) as? String ?: return)
                    if (override != null) param.returnAndSkip(override)
                }
            }
        )
        ModuleHelper.findAndHookMethod(
            Settings.Secure::class.java,
            "getInt",
            ContentResolver::class.java,
            String::class.java,
            Int::class.javaPrimitiveType,
            object : MethodHook() {
                override fun before(param: BeforeHookCallback) {
                    val override = purifiedInstallerSecureInt(param.getArg(1) as? String ?: return)
                    if (override != null) param.returnAndSkip(override)
                }
            }
        )
        ModuleHelper.findAndHookMethodSilently(
            "com.miui.packageInstaller.ui.listcomponets.SafeModeTipViewObject\$ViewHolder",
            lpparam.classLoader,
            "updateSuggestionMsgState",
            Context::class.java,
            Boolean::class.javaPrimitiveType,
            object : MethodHook() {
                override fun after(param: AfterHookCallback) {
                    val itemView = XposedHelpers.getObjectField(param.thisObject, "itemView") as? View ?: return
                    itemView.visibility = View.GONE
                    itemView.layoutParams?.let { lp ->
                        lp.height = 0
                        itemView.layoutParams = lp
                    }
                }
            }
        )
    }
}
