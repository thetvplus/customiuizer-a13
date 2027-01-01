package tv.withaibuild.customiuizer.tasker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.BadParcelableException
import tv.withaibuild.customiuizer.mods.GlobalActions

class UnlockReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Constants.ACTION_FIRE_SETTING) return
        val option = try {
            intent.getBundleExtra(Constants.EXTRA_BUNDLE)?.getInt(Constants.EXTRA_FORCE, Int.MIN_VALUE) ?: return
        } catch (_: BadParcelableException) {
            return
        }
        if (option !in -1..1) return
        context.sendBroadcast(Intent(GlobalActions.ACTION_PREFIX + "UnlockSetForced")
            .setPackage("com.android.systemui")
            .putExtra(Constants.EXTRA_FORCE, option))
    }
}
