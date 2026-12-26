package tv.withaibuild.customiuizer

import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.FragmentManager
import androidx.preference.Preference
import tv.withaibuild.customiuizer.prefs.PreferenceCategoryEx
import tv.withaibuild.customiuizer.subs.AppSelector
import tv.withaibuild.customiuizer.subs.ColorSelector
import tv.withaibuild.customiuizer.subs.MultiAction
import tv.withaibuild.customiuizer.subs.SortableList
import tv.withaibuild.customiuizer.utils.AppData
import tv.withaibuild.customiuizer.utils.Helpers

open class SubFragment : PreferenceFragmentBase() {

    private var contentResId = 0

    @JvmField
    var settingTitle: String = ""

    @JvmField
    protected var sub: String? = null

    @JvmField
    protected var catInfo: Bundle? = null

    @JvmField
    protected var isStandalone = false

    private var order = 100.0f

    @JvmField
    var settingsType = Helpers.SettingsType.Preference

    @JvmField
    var abType = Helpers.ActionBarType.Edit

    @JvmField val openAppsEdit = multiAppSelector()
    @JvmField val openAppsBWEdit = multiAppSelector("bw")
    @JvmField val openShareEdit = multiAppSelector("share")
    @JvmField val openOpenWithEdit = multiAppSelector("openwith")

    private fun multiAppSelector(mode: String? = null) = Preference.OnPreferenceClickListener { preference ->
        val args = Bundle().apply {
            putString("key", preference.key)
            putBoolean("multi", true)
            if (mode != null) putBoolean(mode, true)
        }
        openAppSelector(args)
        true
    }

    @JvmField
    val openLauncherActions: Preference.OnPreferenceClickListener = Preference.OnPreferenceClickListener { preference ->
        openMultiAction(preference, MultiAction.Actions.LAUNCHER)
        true
    }

    @JvmField
    val openControlsActions: Preference.OnPreferenceClickListener = Preference.OnPreferenceClickListener { preference ->
        openMultiAction(preference, MultiAction.Actions.CONTROLS)
        true
    }

    @JvmField
    val openNavbarActions: Preference.OnPreferenceClickListener = Preference.OnPreferenceClickListener { preference ->
        openMultiAction(preference, MultiAction.Actions.NAVBAR)
        true
    }

    @JvmField
    val openStatusbarActions: Preference.OnPreferenceClickListener = Preference.OnPreferenceClickListener { preference ->
        openMultiAction(preference, MultiAction.Actions.STATUSBAR)
        true
    }

    @JvmField
    val openLockScreenActions: Preference.OnPreferenceClickListener = Preference.OnPreferenceClickListener { preference ->
        openMultiAction(preference, MultiAction.Actions.LOCKSCREEN)
        true
    }

    @JvmField
    val openLaunchActions: Preference.OnPreferenceClickListener = Preference.OnPreferenceClickListener { preference ->
        openMultiAction(preference, MultiAction.Actions.LAUNCH)
        true
    }

    @JvmField
    val openActivitiesList: Preference.OnPreferenceClickListener = Preference.OnPreferenceClickListener { preference ->
        val act = activity as? AppCompatActivity
        if (act != null && !Helpers.checkPermAndRequest(act, Helpers.ACCESS_SECURITY_CENTER, Helpers.REQUEST_PERMISSIONS_SECURITY_CENTER)) {
            return@OnPreferenceClickListener false
        }
        openActivitiesItemList(preference)
        true
    }

    @JvmField
    val openColorSelector: Preference.OnPreferenceClickListener = Preference.OnPreferenceClickListener { preference ->
        doOpenColorSelector(preference)
        true
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val args = requireArguments()
        settingsType = Helpers.SettingsType.values()[args.getInt("settingsType")]
        abType = Helpers.ActionBarType.values()[args.getInt("abType")]
        contentResId = args.getInt("contentResId")
        settingTitle = args.getString("titleResId") ?: ""
        order = args.getFloat("order") + 10.0f
        catInfo = args.getBundle("catInfo")
        sub = args.getString("sub")
        isStandalone = args.getBoolean("isStandalone")

        super.onCreate(savedInstanceState)
        if (contentResId == 0 && settingsType == Helpers.SettingsType.Preference) {
            activity?.finish()
            return
        }
        if (settingsType == Helpers.SettingsType.Preference) {
            createSettings(savedInstanceState, contentResId)
            if (savedInstanceState == null) args.getString("mod")?.let { key ->
                findPreference<Preference>(key)?.let {
                    it.extras.putBoolean("ui.highlight", true)
                    scrollTarget = key
                }
            }
        }
    }

    internal override val pageTitle: String
        get() {
            val category = if (isStandalone || sub == null) null
                else preferenceScreen?.takeIf { it.preferenceCount > 0 }?.getPreference(0) as? PreferenceCategoryEx
            val dynamic = if (isStandalone) catInfo?.getBoolean("isDynamic") == true else category?.isDynamic() == true
            val title = category?.title?.toString() ?: settingTitle
            return if (dynamic) "$title ⟳" else title
        }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        view.translationZ = order
    }

    open fun saveSharedPrefs() = Unit

    protected fun openAppSelector(args: Bundle, title: Int = R.string.select_apps, requestCode: Int = 0) {
        openSelector(AppSelector(), args, title, requestCode)
    }

    // FragmentManager stores the caller's identity in the arguments and resolves it after recreation.
    protected fun openSelector(page: SubFragmentWithSearch, args: Bundle, title: Int, requestCode: Int = 0) {
        if (!isAdded || parentFragmentManager.isStateSaved) return
        parentFragmentManager.putFragment(args, "selector.owner", this)
        args.putInt("selector.request", requestCode)
        openSubFragment(page, args, Helpers.SettingsType.Edit, Helpers.ActionBarType.HomeUp, title)
    }

    internal open fun onAppSelected(requestCode: Int, app: AppData) = Unit

    protected fun openMultiAction(pref: Preference, actions: MultiAction.Actions) {
        val args = Bundle().apply {
            putString("key", pref.key)
            putInt("actions", actions.ordinal)
        }
        openSubFragment(MultiAction(), args, Helpers.SettingsType.Edit, Helpers.ActionBarType.Edit, pref.title?.toString() ?: "")
    }

    protected fun openStandaloneApp(pref: Preference, resultId: Int) {
        val args = Bundle().apply {
            putString("key", pref.key)
            putBoolean("standalone", true)
        }
        openAppSelector(args, R.string.select_app, resultId)
    }

    private fun doOpenColorSelector(pref: Preference) {
        val args = Bundle().apply { putString("key", pref.key) }
        openSubFragment(ColorSelector(), args, Helpers.SettingsType.Edit, Helpers.ActionBarType.Edit, pref.title?.toString() ?: "")
    }

    fun openActivitiesItemList(pref: Preference) {
        val args = Bundle().apply {
            putBoolean("activities", true)
            putString("key", pref.key)
            putString("titleResId", pref.title?.toString() ?: "")
        }
        openSubFragment(SortableList(), args, Helpers.SettingsType.Edit, Helpers.ActionBarType.HomeUp, pref.title?.toString() ?: "")
    }

    fun selectSub() {
        if (isStandalone) return
        val screen = preferenceScreen ?: return
        var i = screen.preferenceCount - 1
        while (i >= 0) {
            val pref = screen.getPreference(i)
            val key = pref.key
            if (key == null || key != sub) {
                screen.removePreference(pref)
            } else {
                val category = pref as? PreferenceCategoryEx
                category?.hide()
            }
            i--
        }
    }

    fun finish() {
        val act = activity as? AppCompatActivity
        view?.windowInsetsController?.hide(android.view.WindowInsets.Type.ime())
        val fragmentManager: FragmentManager = parentFragmentManager
        if (!isResumed) {
            act?.supportFragmentManager?.popBackStack()
        } else {
            fragmentManager.popBackStackImmediate()
        }
    }

    override fun confirmEdit() {
        saveSharedPrefs()
        finish()
    }
}
