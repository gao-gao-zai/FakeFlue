package com.flue.launcher.surface.device

import android.Manifest
import android.app.NotificationManager
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.flue.launcher.surface.publicsettings.KnownCapabilities
import kotlinx.coroutines.delay

/**
 * 内置设置页的读写（R27、R31）。能用公开 API 的用公开 API；不够时才用已确认的 Root。
 * 每个写操作都读回真实状态确认，返回是否真的生效。
 */
object DeviceControls {

    fun capabilities(context: Context): KnownCapabilities = KnownCapabilities(
        root = RootShell.known(context),
        writeSettings = Settings.System.canWrite(context),
        bluetooth = bluetoothUsable(context),
    )

    /** Android 13 起普通应用不能再开关蓝牙；Android 12 起还需要附近设备权限。 */
    fun bluetoothUsable(context: Context): Boolean {
        if (context.getSystemService(BluetoothManager::class.java)?.adapter == null) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return false
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S || granted(context, Manifest.permission.BLUETOOTH_CONNECT)
    }

    fun granted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    /** 等到 [check] 为真，最多 [timeoutMs]。 */
    suspend fun awaitTrue(timeoutMs: Long = 5_000, check: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + timeoutMs
        while (true) {
            if (runCatching(check).getOrDefault(false)) return true
            if (System.currentTimeMillis() >= end) return false
            delay(250)
        }
    }

    // ---- 系统设置值 ----

    fun systemInt(context: Context, key: String, default: Int): Int =
        runCatching { Settings.System.getInt(context.contentResolver, key) }.getOrDefault(default)

    fun globalInt(context: Context, key: String, default: Int): Int =
        runCatching { Settings.Global.getInt(context.contentResolver, key) }.getOrDefault(default)

    fun canWriteSystem(context: Context): Boolean = Settings.System.canWrite(context) || RootShell.known(context)

    /** 能写系统设置时直接写，否则用 Root；写完读回。 */
    suspend fun putSystemInt(context: Context, key: String, value: Int): Boolean {
        val direct = Settings.System.canWrite(context) &&
            runCatching { Settings.System.putInt(context.contentResolver, key, value) }.getOrDefault(false)
        if (!direct) RootShell.run(context, DeviceCommands.putSetting("system", key, value)) ?: return false
        return awaitTrue(2_000) { systemInt(context, key, Int.MIN_VALUE) == value }
    }

    suspend fun putGlobalInt(context: Context, key: String, value: Int): Boolean {
        RootShell.run(context, DeviceCommands.putSetting("global", key, value)) ?: return false
        return awaitTrue(2_000) { globalInt(context, key, Int.MIN_VALUE) == value }
    }

    // ---- Wi-Fi ----

    fun wifiEnabled(context: Context): Boolean =
        context.applicationContext.getSystemService(WifiManager::class.java)?.isWifiEnabled == true

    suspend fun setWifi(context: Context, on: Boolean): Boolean {
        RootShell.run(context, DeviceCommands.wifiEnabled(on)) ?: return false
        return awaitTrue { wifiEnabled(context) == on }
    }

    suspend fun connectedSsid(context: Context): String? =
        RootShell.run(context, DeviceCommands.WIFI_STATUS)?.output?.let(DeviceCommands::parseConnectedSsid)

    /** 没有 Root 时的当前网络名：公开 API，需要位置权限，读不到返回 null。 */
    @Suppress("DEPRECATION")
    /** 是否连着 Wi-Fi（公开 API，不需要位置权限；名称读不到时列表显示“已连接”）。 */
    fun wifiConnected(context: Context): Boolean = runCatching {
        val cm = context.applicationContext.getSystemService(ConnectivityManager::class.java) ?: return false
        @Suppress("DEPRECATION")
        cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true }
    }.getOrDefault(false)

    fun connectedSsidPublic(context: Context): String? = runCatching {
        context.applicationContext.getSystemService(WifiManager::class.java)?.connectionInfo?.ssid
    }.getOrNull()?.removeSurrounding("\"")?.takeIf { it.isNotBlank() && it != WifiManager.UNKNOWN_SSID }

    suspend fun scan(context: Context, refresh: Boolean): List<WifiScanResult> {
        if (refresh) RootShell.run(context, DeviceCommands.WIFI_START_SCAN)
        val text = RootShell.run(context, DeviceCommands.WIFI_SCAN_RESULTS)?.takeIf { it.ok }?.output ?: return emptyList()
        return DeviceCommands.parseScanResults(text)
    }

    suspend fun savedNetworks(context: Context): List<WifiSavedNetwork> {
        val text = RootShell.run(context, DeviceCommands.WIFI_LIST_NETWORKS)?.takeIf { it.ok }?.output ?: return emptyList()
        return DeviceCommands.parseSavedNetworks(text)
    }

    /** 连接后最多等 20 秒，确认确实连上了这个网络。 */
    suspend fun connect(context: Context, ssid: String, security: WifiSecurity, password: String?): Boolean {
        val command = DeviceCommands.wifiConnect(ssid, security, password) ?: return false
        val result = RootShell.run(context, command) ?: return false
        if (!result.ok) return false
        val end = System.currentTimeMillis() + 20_000
        while (System.currentTimeMillis() < end) {
            if (connectedSsid(context) == ssid) return true
            delay(1_000)
        }
        return false
    }

    suspend fun forget(context: Context, network: WifiSavedNetwork): Boolean {
        RootShell.run(context, DeviceCommands.wifiForget(network.id)) ?: return false
        return savedNetworks(context).none { it.id == network.id }
    }

    // ---- 移动网络与飞行模式 ----

    fun hasTelephony(context: Context): Boolean =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)

    @Suppress("MissingPermission")
    fun mobileDataEnabled(context: Context): Boolean {
        val tm = context.getSystemService(TelephonyManager::class.java)
        val direct = if (tm != null && granted(context, Manifest.permission.READ_PHONE_STATE)) {
            runCatching { tm.isDataEnabled }.getOrNull()
        } else {
            null
        }
        return direct ?: (globalInt(context, "mobile_data", 0) == 1)
    }

    suspend fun setMobileData(context: Context, on: Boolean): Boolean {
        RootShell.run(context, DeviceCommands.mobileData(on)) ?: return false
        return awaitTrue { mobileDataEnabled(context) == on }
    }

    fun airplaneOn(context: Context): Boolean = globalInt(context, Settings.Global.AIRPLANE_MODE_ON, 0) == 1

    suspend fun setAirplane(context: Context, on: Boolean): Boolean {
        RootShell.run(context, DeviceCommands.airplane(on)) ?: return false
        return awaitTrue { airplaneOn(context) == on }
    }

    // ---- 勿扰 ----

    fun dndOn(context: Context): Boolean = com.flue.launcher.status.DoNotDisturbState.refresh(context)

    fun dndAccess(context: Context): Boolean =
        context.getSystemService(NotificationManager::class.java)?.isNotificationPolicyAccessGranted == true

    fun canSetDnd(context: Context): Boolean = dndAccess(context) || RootShell.known(context)

    suspend fun setDnd(context: Context, on: Boolean): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager?.isNotificationPolicyAccessGranted == true) {
            manager.setInterruptionFilter(
                if (on) NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL,
            )
        } else {
            RootShell.run(context, DeviceCommands.dnd(on)) ?: return false
        }
        return awaitTrue(2_000) { dndOn(context) == on }
    }

    // ---- 电源 ----

    fun powerSaveOn(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true

    suspend fun setPowerSave(context: Context, on: Boolean): Boolean {
        RootShell.run(context, DeviceCommands.batterySaver(on)) ?: return false
        return awaitTrue { powerSaveOn(context) == on }
    }

    suspend fun forceStop(context: Context, packageName: String): Boolean =
        RootShell.run(context, DeviceCommands.forceStop(packageName))?.ok == true

    suspend fun reboot(context: Context): Boolean = RootShell.run(context, DeviceCommands.REBOOT)?.ok == true

    suspend fun shutdown(context: Context): Boolean = RootShell.run(context, DeviceCommands.SHUTDOWN)?.ok == true

    /** 控制中心电源键在伪装下的 Root 替代：打开系统电源菜单。 */
    suspend fun powerMenu(context: Context): Boolean = RootShell.run(context, DeviceCommands.POWER_MENU)?.ok == true

    /** 熄屏手势在伪装下的 Root 替代。 */
    suspend fun sleep(context: Context): Boolean = RootShell.run(context, DeviceCommands.SLEEP)?.ok == true
}
