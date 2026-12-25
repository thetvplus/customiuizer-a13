package tv.withaibuild.customiuizer

import android.content.ActivityNotFoundException
import android.content.res.Configuration
import android.os.Bundle
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import android.widget.Toast
import androidx.preference.Preference
import tv.withaibuild.customiuizer.prefs.ListPreferenceEx
import tv.withaibuild.customiuizer.utils.AppHelper
import tv.withaibuild.customiuizer.utils.AppLocaleController
import tv.withaibuild.customiuizer.utils.Helpers
import tv.withaibuild.customiuizer.utils.SettingsDiagnostics
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AboutFragment : SubFragment() {

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        super.onCreatePreferences(savedInstanceState, rootKey)
        val locale = findPreference<ListPreferenceEx>("pref_key_miuizer_locale")
        AppLocaleController.setupLocalePreference(locale, AppHelper.appPrefs)
        bindLink("about_repository", REPOSITORY_URL)
        bindLink("about_releases", "$REPOSITORY_URL/releases/latest")
        bindLink("about_support", "https://paypal.me/Jinjitv")
    }

    private fun bindLink(key: String, url: String) {
        findPreference<Preference>(key)?.setOnPreferenceClickListener {
            val host = context ?: return@setOnPreferenceClickListener false
            try {
                Helpers.openURL(host, url)
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(host, R.string.about_link_unavailable, Toast.LENGTH_SHORT).show()
            }
            true
        }
    }

    override fun header(): @Composable () -> Unit = {
        val configuration = LocalConfiguration.current
        val version = remember(configuration) { versionText() }
        Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (configuration.orientation != Configuration.ORIENTATION_LANDSCAPE) {
                Image(painterResource(R.mipmap.ic_launcher_foreground), null, Modifier.size(80.dp))
            }
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge)
            for (line in listOf(stringResource(R.string.about_maintainer), stringResource(R.string.about_based_on), version)) {
                Text(line, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    private fun versionText(): String = try {
        val versionName = if (BuildConfig.BUILD_TYPE == "develop") {
            SimpleDateFormat("yy.MM.dd", Locale.getDefault()).format(Date(BuildConfig.BUILD_TIME)) + "-test"
        } else BuildConfig.VERSION_NAME
        getString(R.string.about_version, versionName)
    } catch (e: Exception) {
        SettingsDiagnostics.failure("AboutFragment.bindVersionText", e)
        BuildConfig.VERSION_NAME
    }

    private companion object {
        const val REPOSITORY_URL = "https://github.com/thetvplus/customiuizer-a13"
    }
}
