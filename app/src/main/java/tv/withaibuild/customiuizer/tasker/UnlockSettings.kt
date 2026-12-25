package tv.withaibuild.customiuizer.tasker

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import tv.withaibuild.customiuizer.R
import tv.withaibuild.customiuizer.settings.SettingsTheme

class UnlockSettings : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val key = "system_noscreenlock_force"
        val initial = intent.getBundleExtra(Constants.EXTRA_BUNDLE)?.getInt(key, -1) ?: -1
        val labels = mapOf(
            0 to R.string.system_noscreenlock_force_locked,
            1 to R.string.system_noscreenlock_force_unlocked,
            -1 to R.string.system_noscreenlock_force_off
        )
        setContent {
            SettingsTheme {
                var option by rememberSaveable { mutableIntStateOf(if (initial in labels) initial else -1) }
                Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
                    Column(Modifier.selectableGroup()) {
                        for ((value, label) in labels) {
                            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(
                                selected = option == value, role = Role.RadioButton, onClick = { option = value }
                            ), verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(option == value, null)
                                Text(getString(label), Modifier.padding(start = 12.dp))
                            }
                        }
                    }
                    Button(modifier = Modifier.align(Alignment.End), onClick = {
                        val result = Intent()
                            .putExtra(Constants.EXTRA_STRING_BLURB, getString(labels.getValue(option)))
                            .putExtra(Constants.EXTRA_BUNDLE, Bundle().apply { putInt(key, option) })
                        setResult(Activity.RESULT_OK, result)
                        finish()
                    }) { Text(getString(android.R.string.ok)) }
                }
            }
        }
    }
}
