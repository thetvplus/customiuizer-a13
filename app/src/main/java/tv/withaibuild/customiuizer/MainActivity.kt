package tv.withaibuild.customiuizer

import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowInsets
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.fragment.app.FragmentContainerView
import tv.withaibuild.customiuizer.utils.AppHelper

class MainActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(FragmentContainerView(this).apply {
            id = R.id.fragment_container
            // Keep every fragment, including both pages during a transition, inside the same safe area.
            setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets.inset(bars)
            }
        })
        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .setReorderingAllowed(true)
                .replace(R.id.fragment_container, MainFragment())
                .commit()
        }
    }

    internal fun showResetSettingsDialog() {
        AlertDialog.Builder(this)
            .setTitle(R.string.reset_settings)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                // The confirmation can close the process. Check the disk write before reporting success.
                if (AppHelper.appPrefs?.edit()?.clear()?.commit() != true) {
                    Toast.makeText(this, R.string.reset_settings_failed, Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                AlertDialog.Builder(this)
                    .setTitle(R.string.reset_settings_done)
                    .setCancelable(true)
                    .setPositiveButton(android.R.string.ok) { _, _ ->
                        val pid = android.os.Process.myPid()
                        android.os.Process.killProcess(pid)
                    }
                    .show()
            }
            .setNegativeButton(android.R.string.cancel) { _, _ -> }
            .show()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        return if (keyCode == KeyEvent.KEYCODE_MENU) {
            true
        } else {
            super.onKeyDown(keyCode, event)
        }
    }
}
