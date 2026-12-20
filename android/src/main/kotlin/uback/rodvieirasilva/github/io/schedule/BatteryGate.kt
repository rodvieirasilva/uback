package uback.rodvieirasilva.github.io.schedule

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.WifiManager
import android.os.BatteryManager

/** Battery floor / charging checks for automated runs. */
object BatteryGate {
    fun batteryPercent(context: Context): Int = runCatching {
        val manager = context.getSystemService(BatteryManager::class.java) ?: return 100
        manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).coerceIn(0, 100)
    }.getOrDefault(100)

    fun isCharging(context: Context): Boolean = runCatching {
        val status = context
            .registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
    }.getOrDefault(false)

    fun canRun(context: Context, config: ScheduleConfig): Boolean {
        val percent = batteryPercent(context)
        val charging = isCharging(context)
        if (config.chargingOnly && !charging) return false
        return charging || percent >= config.batteryFloorPercent
    }
}

/** Optional home-network detection: SSID is a hint, TCP reachability is the real proof. */
object HomeNetworkProbe {
    fun canReach(host: String, port: Int, timeoutMs: Int = 1500): Boolean {
        if (host.isBlank()) return false
        return runCatching {
            java.net.Socket().use { socket ->
                socket.connect(java.net.InetSocketAddress(host, port), timeoutMs)
                true
            }
        }.getOrDefault(false)
    }

    fun currentSsid(context: Context): String? = runCatching {
        val manager = context.applicationContext
            .getSystemService(WifiManager::class.java) ?: return null
        @Suppress("DEPRECATION")
        val ssid = manager.connectionInfo?.ssid?.trim('"') ?: return null
        if (ssid.isBlank() || ssid == WifiManager.UNKNOWN_SSID) null else ssid
    }.getOrNull()
}
