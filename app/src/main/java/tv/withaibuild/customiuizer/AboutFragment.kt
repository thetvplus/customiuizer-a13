package tv.withaibuild.customiuizer

import android.content.ActivityNotFoundException
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.os.Bundle
import android.widget.Toast
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.preference.Preference
import tv.withaibuild.customiuizer.settings.SettingsPreferenceList
import tv.withaibuild.customiuizer.prefs.ListPreferenceEx
import tv.withaibuild.customiuizer.utils.AppHelper
import tv.withaibuild.customiuizer.utils.AppLocaleController
import tv.withaibuild.customiuizer.utils.Helpers
import tv.withaibuild.customiuizer.utils.SettingsDiagnostics
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AboutFragment : SubFragment() {
    private var showDonation by mutableStateOf(false)

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        super.onCreatePreferences(savedInstanceState, rootKey)
        val locale = findPreference<ListPreferenceEx>("pref_key_miuizer_locale")
        AppLocaleController.setupLocalePreference(locale, AppHelper.appPrefs)
        bindLink("about_repository", REPOSITORY_URL)
        bindLink("about_releases", "$REPOSITORY_URL/releases/latest")
        findPreference<Preference>("about_donate")?.setOnPreferenceClickListener {
            showDonation = true
            true
        }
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

    @Composable
    internal override fun SettingsContent(model: SettingsPreferenceList) {
        super.SettingsContent(model)
        if (!showDonation) return
        val resources = LocalResources.current
        val code = remember(resources) {
            BitmapFactory.decodeResource(resources, R.drawable.wechat_donation_code,
                BitmapFactory.Options().apply { inSampleSize = 2 })?.asImageBitmap()
        }
        val title = stringResource(R.string.about_donate_title)
        AlertDialog(
            onDismissRequest = { showDonation = false },
            title = { Text(title) },
            text = {
                if (code == null) Text(stringResource(R.string.about_donation_unavailable))
                else Column(Modifier.verticalScroll(rememberScrollState())) {
                    Image(code, title, Modifier.fillMaxWidth().aspectRatio(code.width.toFloat() / code.height))
                }
            },
            confirmButton = {
                TextButton(onClick = { showDonation = false }) { Text(stringResource(android.R.string.ok)) }
            },
        )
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
