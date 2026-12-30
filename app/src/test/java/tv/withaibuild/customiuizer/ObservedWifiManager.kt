package tv.withaibuild.customiuizer

import android.net.wifi.ScanResult
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import androidx.arch.core.executor.ArchTaskExecutor
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowWifiManager

@Implements(WifiManager::class)
class ObservedWifiManager : ShadowWifiManager() {
    @Volatile var onMain = false
    @Volatile var states = 0
    @Volatile var connections = 0
    @Volatile var results = 0
    @Volatile var scans = 0
    @Volatile var onConnection: () -> Unit = {}
    @Volatile var onResults: () -> Unit = {}
    @Volatile var scan: () -> Boolean = { true }

    private fun observe() {
        if (ArchTaskExecutor.getInstance().isMainThread) onMain = true
    }

    @Implementation override fun isWifiEnabled(): Boolean {
        observe()
        states++
        return super.isWifiEnabled()
    }

    @Implementation override fun getConnectionInfo(): WifiInfo {
        observe()
        connections++
        onConnection()
        return super.getConnectionInfo()
    }

    @Implementation override fun getScanResults(): List<ScanResult> {
        observe()
        results++
        onResults()
        return super.getScanResults().orEmpty()
    }

    @Implementation override fun startScan(): Boolean {
        observe()
        scans++
        return scan()
    }
}
