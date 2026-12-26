package tv.withaibuild.customiuizer.settings

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tv.withaibuild.customiuizer.R
import tv.withaibuild.customiuizer.utils.AppHelper
import tv.withaibuild.customiuizer.utils.AppSelectionSanitizer
import tv.withaibuild.customiuizer.utils.BackupRestore
import tv.withaibuild.customiuizer.utils.SettingsDiagnostics

/** Keep the document operation and its result across a configuration change. */
internal class SettingsTransfer : ViewModel() {
    var dialog by mutableIntStateOf(0)
        private set

    fun show(message: Int) {
        if (dialog != BUSY) dialog = message
    }

    fun backup(app: Application, uri: Uri) = run(R.string.storage_cannot_backup) {
        BackupRestore.performBackup(AppHelper.getSharedPrefs(app)) { mode ->
            app.contentResolver.openOutputStream(uri, mode)
        }
        R.string.backup_ok
    }

    fun restore(app: Application, uri: Uri) = replace(app, uri, R.string.storage_cannot_restore, R.string.restore_ok)

    fun reset(app: Application) = replace(app, null, R.string.reset_settings_failed, R.string.reset_settings_done)

    private fun replace(app: Application, uri: Uri?, failure: Int, success: Int) = run(failure) {
        val prefs = AppHelper.getSharedPrefs(app)
        val reconcile = { SettingsComponent.reconcile(app, prefs) }
        val result = if (uri == null) {
            BackupRestore.reset(prefs, reconcile)
        } else {
            val packages = AppSelectionSanitizer.queryInstalledPackageNames(app.packageManager)
            val input = checkNotNull(app.contentResolver.openInputStream(uri))
            BackupRestore.performRestore(input, prefs, packages, reconcile)
        }
        when (result.status) {
            BackupRestore.Status.SUCCESS -> success
            BackupRestore.Status.PARTIAL_FAILURE -> R.string.component_update_failed
            BackupRestore.Status.FAILURE -> failure
        }
    }

    private fun run(failure: Int, work: () -> Int) {
        if (dialog == BUSY) return
        dialog = BUSY
        viewModelScope.launch {
            dialog = try {
                withContext(Dispatchers.IO) { work() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SettingsDiagnostics.failure("SettingsTransfer", e)
                failure
            }
        }
    }

    companion object {
        const val BUSY = -1
    }
}
