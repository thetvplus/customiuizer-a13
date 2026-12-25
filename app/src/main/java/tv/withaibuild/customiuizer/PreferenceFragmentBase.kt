package tv.withaibuild.customiuizer

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.animation.Animator
import android.animation.ObjectAnimator
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import androidx.compose.runtime.*
import androidx.preference.Preference
import androidx.preference.PreferenceScreen
import tv.withaibuild.customiuizer.settings.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentTransaction
import androidx.preference.PreferenceManager
import java.io.InputStream
import java.io.OutputStream
import tv.withaibuild.customiuizer.mods.GlobalActions
import tv.withaibuild.customiuizer.utils.AppHelper
import tv.withaibuild.customiuizer.utils.AppLocaleController
import tv.withaibuild.customiuizer.utils.BackupRestore
import tv.withaibuild.customiuizer.utils.Helpers
import tv.withaibuild.customiuizer.utils.SettingsDiagnostics

@SuppressLint("RestrictedApi")
open class PreferenceFragmentBase : Fragment() {

    companion object {
        const val PICK_BACKFILE = 11
        const val SAVE_BACKFILE = 12
    }

    private var actContext: Context? = null
    private var manager: PreferenceManager? = null
    protected val preferenceScreen: PreferenceScreen? get() = manager?.preferenceScreen
    private var dialogPreference by mutableStateOf<Preference?>(null)
    protected var scrollTarget by mutableStateOf<String?>(null)
    private var navigationPending = false

    protected var activeMenus = ""
    internal open val searching get() = false
    internal open val pageTitle: String get() = getString(R.string.app_name)

    @Composable
    internal fun Toolbar() {
        if (searching) return
        val back = this !is MainFragment || requireActivity().intent.getBooleanExtra("from.settings", false)
        SettingsToolbar(pageTitle, back, activeMenus, this is SubFragment && abType == Helpers.ActionBarType.Edit,
            onBack = { requireActivity().onBackPressedDispatcher.onBackPressed() }, onAction = ::onToolbarAction)
    }

    open fun confirmEdit() {}

    open fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) = Unit

    fun <T : Preference> findPreference(key: CharSequence): T? = manager?.findPreference(key)

    open fun onPreferenceTreeClick(preference: Preference): Boolean = false

    internal open fun onToolbarAction(action: Int) {
        when (action) {
            R.string.reset_settings -> (activity as? MainActivity)?.showResetSettingsDialog()
            android.R.string.ok -> {
                confirmEdit()
            }
            R.string.restart_launcher -> {
                if (!AppHelper.moduleActive) {
                    showXposedDialog(activity as? AppCompatActivity)
                    return
                }
                val actionIntent = Intent(GlobalActions.ACTION_PREFIX + "RestartLauncher")
                actionIntent.setPackage("com.android.systemui")
                getValidContext().sendBroadcast(actionIntent)
            }
            R.string.restart_systemui -> {
                if (!AppHelper.moduleActive) {
                    showXposedDialog(activity as? AppCompatActivity)
                    return
                }
                val actionIntent = Intent(GlobalActions.ACTION_PREFIX + "RestartSystemUI")
                actionIntent.setPackage("com.android.systemui")
                getValidContext().sendBroadcast(actionIntent)
            }
            R.string.restart_securitycenter -> {
                val actionIntent = Intent(GlobalActions.ACTION_PREFIX + "RestartSecurityCenter")
                actionIntent.setPackage("com.android.systemui")
                getValidContext().sendBroadcast(actionIntent)
            }
            R.string.backup_restore -> {
                showBackupRestoreDialog()
            }
            R.string.soft_reboot -> {
                val ctx = getValidContext()
                AlertDialog.Builder(ctx)
                    .setTitle(R.string.soft_reboot)
                    .setMessage(R.string.soft_reboot_ask)
                    .setPositiveButton(android.R.string.ok) { _, _ ->
                        val intent = Intent(GlobalActions.ACTION_PREFIX + "FastReboot")
                        // Explicitly addressed; ordered so SystemUI can report whether it
                        // actually handled the request. Not gated on this process's bind state.
                        intent.setPackage("com.android.systemui")

                        val resultReceiver = object : android.content.BroadcastReceiver() {
                            override fun onReceive(context: android.content.Context, received: android.content.Intent) {
                                if (resultCode != GlobalActions.ACTION_UNHANDLED) return
                                // Resolve the Activity at result time, not at send time.
                                val current = activity as? AppCompatActivity ?: return
                                if (!isAdded) return
                                if (current.isFinishing || current.isDestroyed) return
                                showXposedDialog(current)
                            }
                        }

                        ctx.sendOrderedBroadcast(
                            intent, null, resultReceiver, null,
                            GlobalActions.ACTION_UNHANDLED, null, null
                        )
                    }
                    .setNegativeButton(android.R.string.cancel) { _, _ -> }
                    .show()
            }
            R.string.app_about -> {
                openSubFragment(
                    AboutFragment(),
                    null,
                    Helpers.SettingsType.Preference,
                    Helpers.ActionBarType.HomeUp,
                    R.string.app_about,
                    R.xml.prefs_about
                )
            }
        }
    }

    fun showXposedDialog(act: AppCompatActivity?) {
        if (act == null || act.isFinishing || act.isDestroyed) return
        AlertDialog.Builder(act)
            .setTitle(R.string.warning)
            .setMessage(R.string.module_not_active)
            .setCancelable(true)
            .setPositiveButton(android.R.string.ok) { _, _ -> }
            .show()
    }

    fun showBackupRestoreDialog() {
        val act = activity as? AppCompatActivity ?: return

        AlertDialog.Builder(act)
            .setTitle(R.string.backup_restore)
            .setMessage(R.string.backup_restore_choose)
            .setPositiveButton(R.string.do_restore) { _, _ ->
                restoreSettings(act)
            }
            .setNegativeButton(R.string.do_backup) { _, _ ->
                backupSettings(act)
            }
            .show()
    }

    // Only preference pages own a manager. Editors never inflate an unused hierarchy.
    protected fun createSettings(savedInstanceState: Bundle?, xml: Int) {
        val prefs = PreferenceManager(requireContext()).apply {
            sharedPreferencesName = AppHelper.prefsName
            onPreferenceTreeClickListener = PreferenceManager.OnPreferenceTreeClickListener { onPreferenceTreeClick(it) }
            onDisplayPreferenceDialogListener = PreferenceManager.OnDisplayPreferenceDialogListener { dialogPreference = it }
        }
        manager = prefs
        val screen = prefs.inflateFromResource(requireContext(), xml, null)
        prefs.setPreferences(screen)
        onCreatePreferences(savedInstanceState, null)
        savedInstanceState?.getBundle("android:preferences")?.let(screen::restoreHierarchyState)
        savedInstanceState?.getString("settings.dialog")?.let { dialogPreference = findPreference(it) }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        settingsView {
            val screen = requireNotNull(preferenceScreen)
            val model = remember(screen) { SettingsPreferenceList(screen) }
            DisposableEffect(model) { onDispose { model.close() } }
            SettingsContent(model)
            dialogPreference?.let { pref ->
                val row = model.rows.firstOrNull { it.preference === pref }
                row?.revision?.intValue
                if (row == null || !pref.isEnabled || !pref.isVisible) {
                    LaunchedEffect(pref) { dialogPreference = null }
                } else SettingsPreferenceEditor(pref) { dialogPreference = null }
            }
        }

    @Composable
    internal open fun SettingsContent(model: SettingsPreferenceList) {
        SettingsPreferencePage(model, scrollTarget, { scrollTarget = null }, { dialogPreference = it }, header())
    }

    internal open fun header(): (@Composable () -> Unit)? = null

    override fun onSaveInstanceState(outState: Bundle) {
        preferenceScreen?.let { screen ->
            outState.putBundle("android:preferences", Bundle().also(screen::saveHierarchyState))
            dialogPreference?.key?.let { outState.putString("settings.dialog", it) }
        }
        super.onSaveInstanceState(outState)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        preferenceScreen?.onAttached()
    }

    override fun onResume() {
        super.onResume()
        navigationPending = false
    }

    override fun onDestroyView() {
        dialogPreference = null
        preferenceScreen?.onDetached()
        navigationPending = false
        super.onDestroyView()
    }

    fun openSubFragment(fragment: Fragment, args: Bundle?, settingsType: Helpers.SettingsType, abType: Helpers.ActionBarType, titleResId: Int, contentResId: Int = 0) {
        openSubFragment(fragment, args, settingsType, abType, getString(titleResId), contentResId)
    }

    fun openSubFragment(fragment: Fragment, args: Bundle?, settingsType: Helpers.SettingsType, abType: Helpers.ActionBarType, title: String, contentResId: Int = 0) {
        if (!isAdded || parentFragmentManager.isStateSaved || navigationPending) return
        val bundle = args ?: Bundle()
        bundle.putInt("settingsType", settingsType.ordinal)
        bundle.putInt("abType", abType.ordinal)
        bundle.putString("titleResId", title)
        bundle.putInt("contentResId", contentResId)
        bundle.putFloat("order", view?.translationZ ?: 100f)
        if (fragment.arguments == null) {
            fragment.arguments = bundle
        } else {
            fragment.arguments?.clear()
            fragment.arguments?.putAll(bundle)
        }
        navigationPending = true
        parentFragmentManager.beginTransaction()
            .setReorderingAllowed(true)
            .setTransition(FragmentTransaction.TRANSIT_FRAGMENT_OPEN)
            .replace(R.id.fragment_container, fragment)
            .addToBackStack(null)
            .commit()
    }

    override fun onCreateAnimator(transit: Int, enter: Boolean, nextAnim: Int): Animator? {
        val forward = when (transit) {
            FragmentTransaction.TRANSIT_FRAGMENT_OPEN -> true
            FragmentTransaction.TRANSIT_FRAGMENT_CLOSE -> false
            else -> return null
        }
        val page = view ?: return null
        val width = (page.parent as? View)?.width?.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        val rtl = resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val distance = if ((enter == forward) != rtl) width.toFloat() else -width.toFloat()
        // FragmentManager owns visibility. ObjectAnimator applies the system scale once.
        return ObjectAnimator.ofFloat(page, View.TRANSLATION_X,
            if (enter) distance else 0f, if (enter) 0f else distance).apply {
            duration = 350L
            interpolator = DecelerateInterpolator(1.2f)
        }
    }

    override fun onAttach(context: Context) {
        super.onAttach(context)
        actContext = context
    }

    override fun onDetach() {
        super.onDetach()
        actContext = null
    }

    fun getValidContext(): Context {
        return actContext ?: (activity?.applicationContext ?: requireContext())
    }

    @Suppress("DEPRECATION")
    fun backupSettings(act: AppCompatActivity?) {
        val context = act ?: getValidContext()
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT)
        intent.addCategory(Intent.CATEGORY_OPENABLE)
        intent.type = "application/octet-stream"
        intent.putExtra(
            Intent.EXTRA_TITLE,
            BackupRestore.generateBackupFilename()
        )
        startActivityForResult(intent, SAVE_BACKFILE)
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == PICK_BACKFILE && resultCode == Activity.RESULT_OK) {
            val uri = data?.data
            if (uri != null) {
                doRestoreSettings(uri)
            }
        } else if (requestCode == SAVE_BACKFILE && resultCode == Activity.RESULT_OK) {
            val uri = data?.data ?: return
            var output: OutputStream? = null
            try {
                output = getValidContext().contentResolver.openOutputStream(uri)
                    ?: throw IllegalStateException("Backup output stream unavailable")
                val prefs = AppHelper.appPrefs ?: return
                BackupRestore.performBackup(prefs, output)

                AlertDialog.Builder(getValidContext())
                    .setTitle(R.string.do_backup)
                    .setMessage(R.string.backup_ok)
                    .setPositiveButton(android.R.string.ok) { _, _ -> }
                    .show()
            } catch (e: Throwable) {
                if (e is OutOfMemoryError || e is ThreadDeath || e is VirtualMachineError) throw e
                SettingsDiagnostics.failure("PreferenceFragmentBase.backup.write", e)
                AlertDialog.Builder(getValidContext())
                    .setTitle(R.string.warning)
                    .setMessage(getString(R.string.storage_cannot_backup) + "\n" + e.message)
                    .setPositiveButton(android.R.string.ok) { _, _ -> }
                    .show()
            } finally {
                try {
                    output?.flush()
                    output?.close()
                } catch (ex: Throwable) {
                    if (ex is OutOfMemoryError || ex is ThreadDeath || ex is VirtualMachineError) throw ex
                    SettingsDiagnostics.failure("PreferenceFragmentBase.backup.close", ex)
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    fun restoreSettings(act: AppCompatActivity?) {
        val activity = act ?: (activity as? AppCompatActivity)
        if (activity == null || !Helpers.checkStorageReadable(activity)) return
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
        intent.addCategory(Intent.CATEGORY_OPENABLE)
        intent.type = "application/octet-stream"
        startActivityForResult(intent, PICK_BACKFILE)
    }

    fun doRestoreSettings(uri: Uri?) {
        val act = activity as? AppCompatActivity ?: return
        if (uri == null) return
        var input: InputStream? = null
        try {
            input = act.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("Backup input stream unavailable")
            val appPrefs = AppHelper.appPrefs ?: return
            val result = BackupRestore.performRestore(
                input,
                act.packageManager,
                appPrefs,
                AppHelper.launcherComponent(act),
            )
            when (result.status) {
                BackupRestore.Status.SUCCESS, BackupRestore.Status.PARTIAL_FAILURE -> {
                    AppLocaleController.invalidateFastPath(appPrefs)
                    AlertDialog.Builder(act)
                        .setTitle(R.string.do_restore)
                        .setMessage(R.string.restore_ok)
                        .setCancelable(false)
                        .setPositiveButton(android.R.string.ok) { _, _ ->
                            act.finish()
                            act.startActivity(act.intent)
                        }
                        .show()
                }
                BackupRestore.Status.FAILURE -> {
                    AlertDialog.Builder(act)
                        .setTitle(R.string.warning)
                        .setMessage(R.string.storage_cannot_restore)
                        .setPositiveButton(android.R.string.ok) { _, _ -> }
                        .show()
                }
            }
        } catch (t: Throwable) {
            if (t is OutOfMemoryError || t is ThreadDeath || t is VirtualMachineError) throw t
            SettingsDiagnostics.failure("PreferenceFragmentBase.restore.read", t)
            AlertDialog.Builder(act)
                .setTitle(R.string.warning)
                .setMessage(R.string.storage_cannot_restore)
                .setPositiveButton(android.R.string.ok) { _, _ -> }
                .show()
        } finally {
            try {
                input?.close()
            } catch (ex: Throwable) {
                if (ex is OutOfMemoryError || ex is ThreadDeath || ex is VirtualMachineError) throw ex
                SettingsDiagnostics.failure("PreferenceFragmentBase.restore.close", ex)
            }
        }
    }
}
