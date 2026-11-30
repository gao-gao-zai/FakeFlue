package com.flue.launcher.surface.publicsettings

import android.provider.Settings
import com.flue.launcher.R

/** R27：可以选择 FFlue 内置页或系统设置的四个设备页。 */
enum class DevicePage { NETWORK, BLUETOOTH, DISPLAY, SOUND }

enum class DeviceRouteChoice {
    SYSTEM,
    FFLUE,
    ;

    companion object {
        fun fromStored(raw: String?): DeviceRouteChoice? = entries.firstOrNull { it.name == raw }
    }
}

/** 公开设置里由 FFlue 自己实现的页面。 */
enum class BuiltInPage { NETWORK, BLUETOOTH, DISPLAY, SOUND, NOTIFICATIONS, BATTERY, APPS, SECURITY, SYSTEM }

/**
 * 已知能力：只读已经保存的结果或本地权限状态（Root 只认授权页检测过的 `rootConfirmed`），
 * 不运行 Root 命令、不探测权限（R27）。内置页据此决定控件能不能操作。
 */
data class KnownCapabilities(
    val root: Boolean,
    /** 本应用可以修改系统设置（`Settings.System.canWrite`）。 */
    val writeSettings: Boolean,
    /** 本应用可以用公开 API 开关蓝牙、读取已配对设备。 */
    val bluetooth: Boolean,
)

/**
 * 设备页路由（R27）。伪装公开设置里只有在管理中明确选了系统，才打开对应的单个系统子页；
 * 其余情况都进 FFlue 内置页。
 *
 * 缺少能力时也不打开系统子页：真机上这些子页（Android 11 的显示、Wi-Fi、蓝牙、声音、日期）
 * 工具栏都有“搜索设置”，能搜到任意系统设置。内置页此时只显示真实状态，控件不可操作。
 */
object DeviceRouter {
    fun route(choice: DeviceRouteChoice?): DeviceRouteChoice =
        if (choice == DeviceRouteChoice.SYSTEM) DeviceRouteChoice.SYSTEM else DeviceRouteChoice.FFLUE

    /**
     * 内置页能否真正操作：网络开关和连接只能靠 Root（目标 SDK 不允许普通应用开关 Wi-Fi）；
     * 显示要能写系统设置或有 Root；蓝牙用公开 API；声音的音量调节总是可用。
     */
    fun controllable(page: DevicePage, caps: KnownCapabilities): Boolean = when (page) {
        DevicePage.NETWORK -> caps.root
        DevicePage.BLUETOOTH -> caps.bluetooth || caps.root
        DevicePage.DISPLAY -> caps.writeSettings || caps.root
        DevicePage.SOUND -> true
    }
}

/** 公开设置项点开后去哪里。 */
sealed interface PublicRoute {
    data class BuiltIn(val page: BuiltInPage) : PublicRoute

    /** 单个系统子页（只在管理中明确选了系统时），按顺序尝试；全部失败由页面提示重试。 */
    data class System(val actions: List<String>) : PublicRoute

    data object About : PublicRoute
}

/**
 * 伪装公开设置页的项目（R26）：只放普通手表会有的设置。不放安装卸载、切换桌面、隐藏应用管理和高级调试。
 *
 * [systemActions] 只在管理中把设备页明确选为系统时使用，而且只列单个系统子页。
 * 不允许出现系统设置首页、网络总览、应用列表、安全总览这类能走到完整系统设置的页面。
 */
enum class PublicSettingsItem(
    val labelRes: Int,
    val builtIn: BuiltInPage?,
    val systemActions: List<String> = emptyList(),
    val devicePage: DevicePage? = null,
) {
    NETWORK(R.string.public_settings_network, BuiltInPage.NETWORK, listOf(Settings.ACTION_WIFI_SETTINGS), DevicePage.NETWORK),
    BLUETOOTH(R.string.public_settings_bluetooth, BuiltInPage.BLUETOOTH, listOf(Settings.ACTION_BLUETOOTH_SETTINGS), DevicePage.BLUETOOTH),
    DISPLAY(R.string.public_settings_display, BuiltInPage.DISPLAY, listOf(Settings.ACTION_DISPLAY_SETTINGS), DevicePage.DISPLAY),
    SOUND(R.string.public_settings_sound, BuiltInPage.SOUND, listOf(Settings.ACTION_SOUND_SETTINGS), DevicePage.SOUND),
    NOTIFICATIONS(R.string.public_settings_notifications, BuiltInPage.NOTIFICATIONS),
    BATTERY(R.string.public_settings_battery, BuiltInPage.BATTERY),
    APPS(R.string.public_settings_apps, BuiltInPage.APPS),
    SECURITY(R.string.public_settings_security, BuiltInPage.SECURITY),
    SYSTEM(R.string.public_settings_system, BuiltInPage.SYSTEM),

    /** 关于是内部页面，不跳系统。 */
    ABOUT(R.string.public_settings_about, null),
}

object PublicSettingsRouter {

    /**
     * 能走到完整系统设置的入口：系统设置首页和各类总览页。公开设置、控制中心等伪装日常界面都不能打开。
     */
    val FULL_SETTINGS_ACTIONS: Set<String> = setOf(
        Settings.ACTION_SETTINGS,
        Settings.ACTION_WIRELESS_SETTINGS,
        Settings.ACTION_APPLICATION_SETTINGS,
        Settings.ACTION_MANAGE_ALL_APPLICATIONS_SETTINGS,
        Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS,
        Settings.ACTION_SECURITY_SETTINGS,
        Settings.ACTION_DEVICE_INFO_SETTINGS,
        "android.settings.NOTIFICATION_SETTINGS",
    )

    /** 只看保存的选择，不读能力、不探测权限（R27）。 */
    fun route(item: PublicSettingsItem, choice: DeviceRouteChoice?): PublicRoute {
        val page = item.builtIn ?: return PublicRoute.About
        if (item.devicePage == null) return PublicRoute.BuiltIn(page)
        return when (DeviceRouter.route(choice)) {
            DeviceRouteChoice.FFLUE -> PublicRoute.BuiltIn(page)
            DeviceRouteChoice.SYSTEM -> PublicRoute.System(item.systemActions)
        }
    }
}
