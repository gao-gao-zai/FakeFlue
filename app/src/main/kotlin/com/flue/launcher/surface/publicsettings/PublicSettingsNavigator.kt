package com.flue.launcher.surface.publicsettings

import android.content.Context
import android.widget.Toast
import com.flue.launcher.R
import com.flue.launcher.surface.SurfaceRuntime
import com.flue.launcher.surface.device.DeviceControls
import com.flue.launcher.surface.device.DeviceSettingsActivity

/**
 * 打开公开设置项（R26、R27）。路由只读已保存的选择和已知能力；内置页直接打开，
 * 系统子页打开前临时放行导航限制，回到本应用任一页面即结束（R29）。
 */
object PublicSettingsNavigator {

    fun choice(context: Context, page: DevicePage): DeviceRouteChoice? =
        DeviceRouteChoice.fromStored(SurfaceRuntime.get(context).stateStore.deviceRoute(page.name))

    fun setChoice(context: Context, page: DevicePage, choice: DeviceRouteChoice): Boolean =
        SurfaceRuntime.get(context).stateStore.setDeviceRoute(page.name, choice.name)

    fun route(context: Context, item: PublicSettingsItem): PublicRoute =
        PublicSettingsRouter.route(
            item,
            item.devicePage?.let { choice(context, it) },
            DeviceControls.capabilities(context),
        )

    /** 打开内置页或系统子页；关于页由调用方自己处理，返回 false。 */
    fun open(context: Context, item: PublicSettingsItem): Boolean = when (val route = route(context, item)) {
        PublicRoute.About -> false
        is PublicRoute.BuiltIn -> openBuiltIn(context, route.page)
        is PublicRoute.System -> openSystem(context, route.actions, deviceHandoff = item.devicePage != null)
    }

    fun openBuiltIn(context: Context, page: BuiltInPage): Boolean =
        runCatching { context.startActivity(DeviceSettingsActivity.intent(context, page)) }.isSuccess

    fun openSystem(context: Context, actions: List<String>, deviceHandoff: Boolean): Boolean {
        val safe = actions.filterNot { it in PublicSettingsRouter.FULL_SETTINGS_ACTIONS }
        val control = SurfaceRuntime.get(context).systemControl
        if (deviceHandoff) control.beginHandoff()
        if (safe.isNotEmpty() && context.openSystemSettings(safe)) return true
        control.endHandoff()
        Toast.makeText(context, R.string.public_settings_open_failed, Toast.LENGTH_SHORT).show()
        return false
    }
}
