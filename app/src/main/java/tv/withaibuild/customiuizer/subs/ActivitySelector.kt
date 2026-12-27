@file:Suppress("DEPRECATION")
package tv.withaibuild.customiuizer.subs

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.View
import tv.withaibuild.customiuizer.AppSelectionRow
import tv.withaibuild.customiuizer.SubFragmentWithSearch
import tv.withaibuild.customiuizer.mods.GlobalActions
import tv.withaibuild.customiuizer.utils.AppData

class ActivitySelector : SubFragmentWithSearch() {
    override val activityRows = true

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val pkg = requireArguments().getString("package").orEmpty()
        val user = requireArguments().getInt("user")
        loadRows("ActivitySelector.loadActivities") { context ->
            val pm = context.packageManager
            pm.getPackageInfo(pkg, PackageManager.GET_ACTIVITIES).activities.orEmpty().map { info ->
                val app = AppData(info.loadLabel(pm).toString(), pkg, info.name, info.enabled, false, user)
                AppSelectionRow(app, info.name.removePrefix(pkg))
            }.sortedBy { it.app.actName }
        }
    }

    override fun selectApp(row: AppSelectionRow) = returnSelection(row.app)

    override fun longSelectApp(row: AppSelectionRow): Boolean {
        val intent = Intent().apply {
            component = ComponentName(row.app.pkgName, row.app.actName)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
            putExtra("user", row.app.user)
        }
        requireContext().sendBroadcast(Intent(GlobalActions.PREVIEW_ACTIVITY).setPackage("android").putExtra("intent", intent))
        return true
    }
}
