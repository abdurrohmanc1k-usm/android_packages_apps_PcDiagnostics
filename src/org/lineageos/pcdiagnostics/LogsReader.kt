package org.lineageos.pcdiagnostics

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.net.wifi.WifiManager
import android.os.Build
import java.io.File
import org.json.JSONObject
import org.lineageos.pcdiagnostics.core.ContainerLog
import org.lineageos.pcdiagnostics.core.LogSources
import org.lineageos.pcdiagnostics.core.ProcessCommandRunner

/** What the logs read from Android: the radios as WifiManager and BluetoothAdapter see them, and the build. */
class LogsReader(context: Context) {
    private val wifiManager = context.getSystemService(WifiManager::class.java)
    private val bluetoothManager = context.getSystemService(BluetoothManager::class.java)

    fun buildSources() =
        LogSources(File("/sys"), File("/proc"), ProcessCommandRunner, ::readRadios, ::readBuild, File(BOOT_LOGS), readContainerLogs = ::readContainerLogs)

    /**
     * The install logs of this user's Linux containers: `base_logs` of pc-containerd (PcTerminal's
     * containerd/PROTOCOL.md), which answers the system uid of the user it runs in.
     */
    private fun readContainerLogs(): List<ContainerLog> = LocalSocket().use { socket ->
        socket.connect(LocalSocketAddress(CONTAINERD_SOCKET, LocalSocketAddress.Namespace.RESERVED))
        socket.soTimeout = CONTAINERD_TIMEOUT_MS
        socket.outputStream.write("{\"id\":1,\"cmd\":\"base_logs\"}\n".toByteArray())
        val line = socket.inputStream.bufferedReader().readLine() ?: error("pc-containerd closed the connection")
        val reply = JSONObject(line)
        check(reply.optBoolean("ok")) { "pc-containerd: ${reply.optString("error")} ${reply.optString("message")}" }
        val logs = reply.getJSONArray("logs")
        (0 until logs.length()).map { i -> logs.getJSONObject(i).let { ContainerLog(it.getString("name"), it.optString("distro"), it.getString("log")) } }
    }

    /** Each line on its own: a radio that cannot be read says why and the others stay. */
    private fun readRadios(): List<Pair<String, String>> = listOf(
        "wifi enabled" to describe { requireWifi().isWifiEnabled.toString() },
        "wifi state" to describe { requireWifi().wifiState.let { WIFI_STATES[it] ?: it.toString() } },
        "bluetooth enabled" to describe { requireBluetooth().isEnabled.toString() },
        "bluetooth state" to describe { requireBluetooth().state.let { BLUETOOTH_STATES[it] ?: it.toString() } },
    )

    private fun requireWifi(): WifiManager = checkNotNull(wifiManager) { "no WifiManager" }

    private fun requireBluetooth(): BluetoothAdapter = checkNotNull(bluetoothManager?.adapter) { "no Bluetooth adapter" }

    private fun readBuild(): List<Pair<String, String>> = listOf(
        "fingerprint" to Build.FINGERPRINT,
        "display" to Build.DISPLAY,
        "type" to Build.TYPE,
        "android" to Build.VERSION.RELEASE,
        "sdk" to Build.VERSION.SDK_INT.toString(),
        "incremental" to Build.VERSION.INCREMENTAL,
        "security patch" to Build.VERSION.SECURITY_PATCH,
        "manufacturer" to Build.MANUFACTURER,
        "model" to Build.MODEL,
        "kernel" to System.getProperty("os.version").orEmpty(),
    )

    private fun describe(read: () -> String): String = runCatching(read).getOrElse { "error: $it" }

    private companion object {
        const val BOOT_LOGS = "/metadata/pc-logs"
        const val CONTAINERD_SOCKET = "pc-containerd"
        const val CONTAINERD_TIMEOUT_MS = 10_000

        val WIFI_STATES = mapOf(
            WifiManager.WIFI_STATE_DISABLED to "disabled",
            WifiManager.WIFI_STATE_DISABLING to "disabling",
            WifiManager.WIFI_STATE_ENABLED to "enabled",
            WifiManager.WIFI_STATE_ENABLING to "enabling",
            WifiManager.WIFI_STATE_UNKNOWN to "unknown",
        )
        val BLUETOOTH_STATES = mapOf(
            BluetoothAdapter.STATE_OFF to "off",
            BluetoothAdapter.STATE_TURNING_ON to "turning on",
            BluetoothAdapter.STATE_ON to "on",
            BluetoothAdapter.STATE_TURNING_OFF to "turning off",
        )
    }
}
