package com.flue.launcher.surface.device

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import com.flue.launcher.R
import com.flue.launcher.surface.SurfaceRuntime
import com.flue.launcher.surface.mode.SurfaceMode
import com.flue.launcher.surface.publicsettings.PublicSettingsActivity
import com.flue.launcher.surface.publicsettings.PublicSettingsItem
import com.flue.launcher.surface.publicsettings.PublicSettingsNavigator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** 控制中心等伪装日常界面里的系统页请求被改成什么。 */
enum class DisguiseRedirect { PUBLIC_SETTINGS, NETWORK, BLUETOOTH, SOUND, NONE }

/**
 * 伪装模式下控制中心、通知中心、电源键等原版入口的系统页替代（R26、R27、R28）。
 *
 * 原版这些入口会打开系统设置首页、网络总览或授权页。伪装下一律不进完整系统设置：
 * 设置首页换成公开“设置”，网络、蓝牙、勿扰换成对应的公开设置项，授权页不打开。
 */
object DisguiseControls {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun active(context: Context): Boolean =
        SurfaceRuntime.get(context).controller.mode.value == SurfaceMode.DISGUISE

    /** 原版想打开的系统页 → 伪装下的去处。没列出的（授权页等）都不打开。 */
    fun redirectOf(action: String): DisguiseRedirect = when (action) {
        Settings.ACTION_SETTINGS -> DisguiseRedirect.PUBLIC_SETTINGS
        Settings.ACTION_WIFI_SETTINGS,
        Settings.ACTION_WIRELESS_SETTINGS,
        "android.settings.panel.action.INTERNET_CONNECTIVITY",
        "android.settings.panel.action.WIFI",
        -> DisguiseRedirect.NETWORK
        Settings.ACTION_BLUETOOTH_SETTINGS -> DisguiseRedirect.BLUETOOTH
        "android.settings.ZEN_MODE_SETTINGS",
        "android.settings.ZEN_MODE_PRIORITY_SETTINGS",
        Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS,
        -> DisguiseRedirect.SOUND
        else -> DisguiseRedirect.NONE
    }

    /**
     * 伪装下处理原版的系统页请求。返回 true 表示已经处理（打开了替代页，或按规则不打开），
     * 调用方不要再打开系统页；完整模式返回 false，照原样打开。
     */
    fun handleSystemPage(context: Context, action: String): Boolean {
        if (!active(context)) return false
        when (redirectOf(action)) {
            DisguiseRedirect.PUBLIC_SETTINGS -> openPublicSettings(context)
            DisguiseRedirect.NETWORK -> PublicSettingsNavigator.open(context, PublicSettingsItem.NETWORK)
            DisguiseRedirect.BLUETOOTH -> PublicSettingsNavigator.open(context, PublicSettingsItem.BLUETOOTH)
            DisguiseRedirect.SOUND -> PublicSettingsNavigator.open(context, PublicSettingsItem.SOUND)
            DisguiseRedirect.NONE -> Unit
        }
        return true
    }

    fun openPublicSettings(context: Context) {
        runCatching {
            context.startActivity(
                Intent(context, PublicSettingsActivity::class.java).apply {
                    if (context !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                },
            )
        }
    }

    /** 勿扰点按：没有勿扰权限时，伪装下有已确认的 Root 就用命令切换。 */
    fun toggleDndWithRoot(context: Context): Boolean {
        if (!active(context) || !RootShell.known(context)) return false
        val app = context.applicationContext
        scope.launch {
            if (!DeviceControls.setDnd(app, !DeviceControls.dndOn(app))) app.toastFailed()
        }
        return true
    }

    /** 电源键：伪装下不打开无障碍设置；有 Root 时直接打开系统电源菜单，否则只提示不可用。 */
    fun powerMenu(context: Context) {
        val app = context.applicationContext
        scope.launch { if (!DeviceControls.powerMenu(app)) unavailable(app) }
    }

    /** 熄屏手势：伪装下不打开无障碍或设备管理器授权；有 Root 时直接熄屏。 */
    fun sleep(context: Context) {
        val app = context.applicationContext
        scope.launch { if (!DeviceControls.sleep(app)) unavailable(app) }
    }

    private fun unavailable(context: Context) {
        Toast.makeText(context, R.string.device_unavailable, Toast.LENGTH_SHORT).show()
    }
}
