package tv.withaibuild.customiuizer.utils

import android.Manifest
import android.annotation.SuppressLint
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import android.os.IBinder
import android.util.LruCache
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import tv.withaibuild.customiuizer.BuildConfig
import tv.withaibuild.customiuizer.R
import java.lang.reflect.Method

/**
 * Settings app utilities. Functions also available in [HookUtils] are kept here for
 * settings-UI compatibility; hook code must use [HookUtils] to avoid running the
 * Helpers initializer in `system_server`, SystemUI or Launcher.
 */
@Suppress("WeakerAccess")
object Helpers {

    @Volatile private var appLists = ConcurrentHashMap<AppSource, List<AppData>>()

    private val ICON_CACHE_KB =
        (Runtime.getRuntime().maxMemory() / 1024 / 16)
            .toInt()
            .coerceIn(512, 8 * 1024)

    @JvmField
    val memoryCache: LruCache<String, Bitmap> = object : LruCache<String, Bitmap>(ICON_CACHE_KB) {
        override fun sizeOf(key: String, icon: Bitmap?): Int {
            return icon?.allocationByteCount?.div(1024) ?: (130 * 130 * 4 / 1024)
        }
    }

    @JvmStatic
    fun invalidateAppCaches() {
        memoryCache.evictAll()
        appLists = ConcurrentHashMap()
    }

    @JvmField
    val newMods: HashSet<String> = HashSet(listOf("pref_key_launcher_nozoomanim"))

    const val modulePkg: String = BuildConfig.APPLICATION_ID
    const val ACCESS_SECURITY_CENTER: String = "com.miui.securitycenter.permission.ACCESS_SECURITY_CENTER_PROVIDER"
    const val NEW_MODS_SEARCH_QUERY: String = "\uD83C\uDD95"

    const val REQUEST_PERMISSIONS_WIFI: Int = 3
    const val REQUEST_PERMISSIONS_BLUETOOTH: Int = 5
    const val REQUEST_PERMISSIONS_SECURITY_CENTER: Int = 6

    enum class SettingsType {
        Preference, Edit
    }

    enum class ActionBarType {
        HomeUp, Edit
    }

    object MimeType {
        const val IMAGE: Int = 1
        const val AUDIO: Int = 2
        const val VIDEO: Int = 4
        const val DOCUMENT: Int = 8
        const val ARCHIVE: Int = 16
        const val LINK: Int = 32
        const val OTHERS: Int = 64
        const val ALL: Int = IMAGE or AUDIO or VIDEO or DOCUMENT or ARCHIVE or LINK or OTHERS
    }

    @JvmStatic
    fun isDeviceEncrypted(context: Context?): Boolean {
        if (context == null) return false
        val policyMgr = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager ?: return false
        val encryption = policyMgr.storageEncryptionStatus
        return encryption == DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE ||
            encryption == DevicePolicyManager.ENCRYPTION_STATUS_ACTIVATING ||
            encryption == DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE_PER_USER
    }

    @JvmStatic
    fun launchActivity(act: AppCompatActivity?, pkg: String, cmp: String) {
        launchActivity(act, pkg, cmp, false)
    }

    @JvmStatic
    fun launchActivity(act: AppCompatActivity?, pkg: String, cmp: String, silent: Boolean): Boolean {
        if (act == null) return false
        val pm = act.packageManager
        return try {
            pm.getPackageInfo(pkg, PackageManager.GET_ACTIVITIES)
            val intent = Intent(Intent.ACTION_MAIN)
            intent.addCategory(Intent.CATEGORY_DEFAULT)
            intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
            intent.component = ComponentName(pkg, cmp)
            act.startActivity(intent)
            act.overridePendingTransition(R.anim.activity_open_enter, R.anim.activity_open_exit)
            true
        } catch (t: Throwable) {
            if (t is OutOfMemoryError || t is ThreadDeath || t is VirtualMachineError) throw t
            if (!silent) Toast.makeText(act, R.string.various_hiddenfeatures_not_found, Toast.LENGTH_LONG).show()
            false
        }
    }

    @JvmStatic
    fun showOKDialog(context: Context?, title: Int, text: Int) {
        if (context == null) return
        AlertDialog.Builder(context)
            .setTitle(title)
            .setMessage(text)
            .setPositiveButton(android.R.string.ok) { _, _ -> }
            .show()
    }

    @JvmStatic
    fun checkStorageReadable(context: Context?): Boolean {
        if (context == null) return false
        val state = Environment.getExternalStorageState()
        return if (state == Environment.MEDIA_MOUNTED_READ_ONLY || state == Environment.MEDIA_MOUNTED) {
            true
        } else {
            showOKDialog(context, R.string.warning, R.string.storage_unavailable)
            false
        }
    }

    @JvmStatic
    fun checkSettingsPerm(act: AppCompatActivity?): Boolean {
        if (act == null) return false
        return act.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED
    }

    @JvmStatic
    fun checkPermAndRequest(act: AppCompatActivity?, perm: String, action: Int): Boolean {
        if (act == null) return false
        if (act.checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED) {
            act.requestPermissions(arrayOf(perm), action)
            return false
        }
        return true
    }

    @JvmStatic
    fun openURL(context: Context?, url: String?) {
        if (context == null || url == null) return
        val uriIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        context.startActivity(uriIntent)
    }

    private fun checkMultiUserPermission(context: Context): Boolean {
        return context.packageManager.checkPermission("android.permission.INTERACT_ACROSS_USERS", modulePkg) == PackageManager.PERMISSION_GRANTED
    }

    @SuppressWarnings("ConstantConditions")
    @SuppressLint("PrivateApi", "DiscouragedPrivateApi")
    @JvmStatic
    fun getAnimationScale(type: Int): Float {
        return try {
            val smClass = Class.forName("android.os.ServiceManager")
            val getService = smClass.getDeclaredMethod("getService", String::class.java)
            getService.isAccessible = true
            val manager = getService.invoke(smClass, "window")

            val wmsClass = Class.forName("android.view.IWindowManager\$Stub")
            val asInterface = wmsClass.getDeclaredMethod("asInterface", IBinder::class.java)
            asInterface.isAccessible = true
            val wm = asInterface.invoke(wmsClass, manager)

            val getAnimationScale = wm.javaClass.getDeclaredMethod("getAnimationScale", Int::class.javaPrimitiveType)
            getAnimationScale.isAccessible = true
            (getAnimationScale.invoke(wm, type) as? Float) ?: 1.0f
        } catch (t: Throwable) {
            if (t is OutOfMemoryError || t is ThreadDeath || t is VirtualMachineError) throw t
            SettingsDiagnostics.failure("Helpers.getAnimationScale", t)
            1.0f
        }
    }

    @SuppressWarnings("ConstantConditions")
    @SuppressLint("PrivateApi", "DiscouragedPrivateApi")
    @JvmStatic
    fun setAnimationScale(type: Int, value: Float) {
        try {
            val smClass = Class.forName("android.os.ServiceManager")
            val getService = smClass.getDeclaredMethod("getService", String::class.java)
            getService.isAccessible = true
            val manager = getService.invoke(smClass, "window")

            val wmsClass = Class.forName("android.view.IWindowManager\$Stub")
            val asInterface = wmsClass.getDeclaredMethod("asInterface", IBinder::class.java)
            asInterface.isAccessible = true
            val wm = asInterface.invoke(wmsClass, manager)

            val setAnimationScale = wm.javaClass.getDeclaredMethod("setAnimationScale", Int::class.javaPrimitiveType, Float::class.javaPrimitiveType)
            setAnimationScale.isAccessible = true
            setAnimationScale.invoke(wm, type, value)
        } catch (t: Throwable) {
            if (t is OutOfMemoryError || t is ThreadDeath || t is VirtualMachineError) throw t
            SettingsDiagnostics.failure("Helpers.setAnimationScale", t)
        }
    }

    @SuppressLint("DiscouragedPrivateApi")
    private fun getPackageInfoAsUser(context: Context): Method? {
        return try {
            context.packageManager.javaClass.getDeclaredMethod("getPackageInfoAsUser", String::class.java, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
        } catch (t: Throwable) {
            if (t is OutOfMemoryError || t is ThreadDeath || t is VirtualMachineError) throw t
            SettingsDiagnostics.failure("Helpers.getPackageInfoAsUser", t)
            null
        }
    }

    // Capture the cache generation before querying. A package change detaches in-flight loads.
    internal suspend fun apps(context: Context, source: AppSource): List<AppData> {
        val cache = appLists
        cache[source]?.let { return it }
        val pm = context.packageManager
        val dual = if (checkMultiUserPermission(context)) getPackageInfoAsUser(context) else null
        val result = ArrayList<AppData>()
        val seen = HashSet<String>()
        val job = currentCoroutineContext()
        fun add(info: ApplicationInfo, name: String, enabled: Boolean, label: () -> CharSequence) {
            job.ensureActive()
            val id = if (name == "-") info.packageName else info.packageName + "|" + name
            if (!seen.add(id)) return
            val app = try {
                AppData(label().toString(), info.packageName, name, enabled,
                    info.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0)
            } catch (error: RuntimeException) {
                SettingsDiagnostics.failure("Helpers.apps.label", error)
                return
            }
            result.add(app)
            if (dual != null) try {
                if (dual.invoke(pm, app.pkgName, 0, 999) != null) result.add(app.copy(user = 999))
            } catch (error: Throwable) {
                // A missing dual installation is the usual result.
                ReflectionFatality.rethrowIfFatal(error)
            }
        }
        val all = PackageManager.MATCH_ALL or PackageManager.MATCH_DISABLED_COMPONENTS
        fun handlers(intent: Intent, flags: Int = all) {
            intent.putExtra("CustoMIUIzer", true)
            for (match in pm.queryIntentActivities(intent, flags)) {
                val info = match.activityInfo.applicationInfo
                add(info, "-", info.enabled) { info.loadLabel(pm) }
            }
        }
        when (source) {
            AppSource.INSTALLED -> for (info in pm.getInstalledApplications(PackageManager.MATCH_DISABLED_COMPONENTS)) {
                add(info, "-", info.enabled) { info.loadLabel(pm) }
            }
            AppSource.LAUNCHABLE -> {
                val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                for (match in pm.queryIntentActivities(intent, 0)) {
                    val activity = match.activityInfo
                    add(activity.applicationInfo, activity.name, activity.enabled) { match.loadLabel(pm) }
                }
            }
            AppSource.SHARE -> handlers(Intent(Intent.ACTION_SEND).setType("*/*"))
            AppSource.OPEN_WITH -> {
                handlers(Intent(Intent.ACTION_VIEW).setType("*/*"))
                handlers(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com")), PackageManager.MATCH_ALL)
            }
        }
        result.sortWith { a, b -> a.label.compareTo(b.label, ignoreCase = true) }
        job.ensureActive()
        return cache.putIfAbsent(source, result) ?: result
    }

    @JvmStatic
    @JvmOverloads
    fun getAppName(context: Context, pkgActName: String?, forcePkg: Boolean = false): CharSequence? {
        if (pkgActName == null) return null
        val pm = context.packageManager
        val notSelected = context.resources.getString(R.string.notselected)
        if (pkgActName == notSelected) return null
        val pkgActArray = splitPkgAct(pkgActName)

        return if (pkgActArray[1].isEmpty() || forcePkg) {
            if (pkgActArray[0].isEmpty()) return null
            try {
                val ai = pm.getApplicationInfo(pkgActArray[0], 0)
                pm.getApplicationLabel(ai)
            } catch (e: Throwable) {
                if (e is OutOfMemoryError || e is ThreadDeath || e is VirtualMachineError) throw e
                SettingsDiagnostics.failure("Helpers.getAppName.application", e)
                null
            }
        } else {
            try {
                pm.getActivityInfo(ComponentName(pkgActArray[0], pkgActArray[1]), 0).loadLabel(pm).toString()
            } catch (e: Throwable) {
                if (e is OutOfMemoryError || e is ThreadDeath || e is VirtualMachineError) throw e
                SettingsDiagnostics.failure("Helpers.getAppName.activity", e)
                null
            }
        }
    }

    private fun splitPkgAct(pkgActName: String): Array<String> {
        val idx = pkgActName.indexOf('|')
        if (idx < 0) return arrayOf(pkgActName.trim(), "")
        val next = pkgActName.indexOf('|', idx + 1)
        val pkg = pkgActName.substring(0, idx).trim()
        val act = if (next < 0) pkgActName.substring(idx + 1).trim() else pkgActName.substring(idx + 1, next).trim()
        return arrayOf(pkg, act)
    }
}
