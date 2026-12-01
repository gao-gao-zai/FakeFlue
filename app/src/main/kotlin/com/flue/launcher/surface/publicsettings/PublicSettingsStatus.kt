package com.flue.launcher.surface.publicsettings

import android.content.Context
import android.media.AudioManager
import android.provider.Settings
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.BatteryFull
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BrightnessMedium
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.ui.graphics.vector.ImageVector
import com.flue.launcher.R
import com.flue.launcher.surface.device.DeviceControls
import com.flue.launcher.surface.tools.battery.BatteryReader
import kotlin.math.roundToInt

/** 公开“设置”列表每一项的图标，普通手表设置的样子（R26）。 */
fun PublicSettingsItem.icon(): ImageVector = when (this) {
    PublicSettingsItem.NETWORK -> Icons.Rounded.Wifi
    PublicSettingsItem.BLUETOOTH -> Icons.Rounded.Bluetooth
    PublicSettingsItem.DISPLAY -> Icons.Rounded.BrightnessMedium
    PublicSettingsItem.SOUND -> Icons.AutoMirrored.Rounded.VolumeUp
    PublicSettingsItem.NOTIFICATIONS -> Icons.Rounded.Notifications
    PublicSettingsItem.BATTERY -> Icons.Rounded.BatteryFull
    PublicSettingsItem.APPS -> Icons.Rounded.Apps
    PublicSettingsItem.SECURITY -> Icons.Rounded.Lock
    PublicSettingsItem.SYSTEM -> Icons.Rounded.Settings
    PublicSettingsItem.ABOUT -> Icons.Rounded.Info
}

/**
 * 列表里的一行状态（Wi-Fi 名称、蓝牙开关、亮度、响铃方式、电量）。只读公开 API 和系统设置值，
 * 不运行 Root 命令、不探测权限；读不到就不显示。
 */
class PublicSettingsStatus(
    private val wifiOn: Boolean,
    private val ssid: String?,
    private val wifiConnected: Boolean,
    private val bluetoothOn: Boolean?,
    private val brightnessPercent: Int?,
    private val ringerMode: Int?,
    private val batteryPercent: Int?,
) {
    fun line(context: Context, item: PublicSettingsItem): String? = when (item) {
        PublicSettingsItem.NETWORK -> when {
            !wifiOn -> context.getString(R.string.device_state_off)
            ssid != null -> ssid
            wifiConnected -> context.getString(R.string.device_wifi_connected)
            else -> context.getString(R.string.device_wifi_not_connected)
        }
        PublicSettingsItem.BLUETOOTH -> bluetoothOn?.let { context.getString(if (it) R.string.device_state_on else R.string.device_state_off) }
        PublicSettingsItem.DISPLAY -> brightnessPercent?.let { context.getString(R.string.public_settings_status_brightness, it) }
        PublicSettingsItem.SOUND -> when (ringerMode) {
            AudioManager.RINGER_MODE_NORMAL -> context.getString(R.string.public_settings_status_ring)
            AudioManager.RINGER_MODE_VIBRATE -> context.getString(R.string.device_ringer_vibrate)
            AudioManager.RINGER_MODE_SILENT -> context.getString(R.string.public_settings_status_silent)
            else -> null
        }
        PublicSettingsItem.BATTERY -> batteryPercent?.let { "$it%" }
        else -> null
    }

    companion object {
        fun read(context: Context): PublicSettingsStatus {
            val wifiOn = DeviceControls.wifiEnabled(context)
            val brightness = runCatching { Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS) }.getOrNull()
            return PublicSettingsStatus(
                wifiOn = wifiOn,
                ssid = if (wifiOn) DeviceControls.connectedSsidPublic(context) else null,
                wifiConnected = wifiOn && DeviceControls.wifiConnected(context),
                bluetoothOn = runCatching {
                    context.getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter?.isEnabled
                }.getOrNull(),
                brightnessPercent = brightness?.let { (it / 255f * 100).roundToInt() },
                ringerMode = context.getSystemService(AudioManager::class.java)?.ringerMode,
                batteryPercent = BatteryReader.read(context).levelPercent,
            )
        }
    }
}
