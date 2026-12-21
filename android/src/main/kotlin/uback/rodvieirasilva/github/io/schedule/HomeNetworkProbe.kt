package uback.rodvieirasilva.github.io.schedule

import android.content.Context
import android.net.wifi.WifiManager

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
