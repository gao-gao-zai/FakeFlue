package com.flue.launcher.surface.device

import android.app.KeyguardManager
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.provider.Settings
import android.text.format.DateFormat
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.flue.launcher.R
import com.flue.launcher.data.model.AppInfo
import com.flue.launcher.data.model.AppListItemType
import com.flue.launcher.surface.apps.PublicAppRules
import com.flue.launcher.surface.apps.SelfModules
import com.flue.launcher.surface.publicsettings.ControlState
import com.flue.launcher.surface.tools.ToolReadout
import com.flue.launcher.surface.tools.battery.BatteryReader
import com.flue.launcher.surface.ui.FfluePageScaffold
import com.flue.launcher.surface.ui.rememberResumeTick
import com.flue.launcher.ui.settings.agent.AgentSettingsEntry
import com.flue.launcher.ui.style.FlueAlertDialog
import com.flue.launcher.viewmodel.LauncherViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Collator
import java.util.Date

/** 公开设置里的一个应用。[builtIn] 为 true 的是本应用的内置工具、电话短信和“设置”本身。 */
internal data class PublicAppInfo(
    val key: String,
    val packageName: String,
    val label: String,
    val icon: ImageBitmap?,
    val builtIn: Boolean,
)

/**
 * 伪装公开设置里能看到的应用：和伪装桌面的公开菜单完全一致（R10、R26）——内置工具、电话短信、
 * “设置”，加上已公开的第三方应用；名称、图标用公开覆盖后的样子。隐藏应用和系统设置应用不出现。
 */
internal object PublicAppsList {
    fun from(apps: List<AppInfo>, ownPackage: String): List<PublicAppInfo> {
        val collator = Collator.getInstance()
        return apps
            .filter { it.itemType == AppListItemType.APP && !PublicAppRules.isSystemSettings(it.packageName) }
            .distinctBy { it.componentKey }
            .map { app ->
                PublicAppInfo(
                    key = app.componentKey,
                    packageName = app.packageName,
                    label = app.label,
                    icon = app.cachedPlainIcon ?: app.cachedIcon,
                    builtIn = app.isBuiltInSettingsEntry || SelfModules.isModule(app, ownPackage),
                )
            }
            .sortedWith { a, b -> collator.compare(a.label, b.label) }
    }
}

@Composable
private fun rememberPublicApps(): List<PublicAppInfo> {
    val context = LocalContext.current
    val vm: LauncherViewModel = viewModel()
    val apps by vm.allSelectableApps.collectAsStateWithLifecycle()
    return remember(apps) { PublicAppsList.from(apps, context.packageName) }
}

private fun appNotificationIntent(packageName: String): Intent =
    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)

private fun appDetailsIntent(packageName: String): Intent =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))

@Composable
private fun AppIcon(icon: ImageBitmap?) {
    if (icon != null) Image(bitmap = icon, contentDescription = null, modifier = Modifier.size(28.dp))
}

/**
 * 通知（R26）：勿扰，以及公开第三方应用的系统通知页。本应用不能直接改别的应用的通知，
 * 所以应用通知只在这一页的退路是“系统页”时出现；内置应用不列。
 */
@Composable
internal fun NotificationsPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val resume = rememberResumeTick()
    var tick by remember { mutableIntStateOf(0) }
    val apps = rememberPublicApps()
    val dnd = dndRows(tick + resume) { tick++ }
    val appRows = apps.filterNot { it.builtIn }.map { app ->
        val system = appNotificationIntent(app.packageName)
        val state = controlState(available = false, system = system, hasState = false)
        PolicyRow(state) { s, last ->
            if (s == ControlState.SYSTEM) {
                val readOnly = LocalDeviceReadOnly.current
                AgentSettingsEntry(
                    title = app.label,
                    leading = { AppIcon(app.icon) },
                    onClick = if (readOnly) null else ({ context.openSystemPage(Intent(system)) }),
                    last = last,
                )
            }
        }
    }
    val appsTitle = stringResource(R.string.device_notifications_apps)
    FfluePageScaffold(stateKey = "device_notifications", title = stringResource(R.string.public_settings_notifications), onBack = onBack) {
        policyGroup("dnd", null, dnd)
        policyGroup("apps", appsTitle, appRows)
    }
}

/** 电池（R26）：电量、充电状态、电池健康和省电模式。读不到的项目不显示。 */
@Composable
internal fun BatteryPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val resume = rememberResumeTick()
    var tick by remember { mutableIntStateOf(0) }
    var info by remember { mutableStateOf(BatteryReader.read(context)) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                info = BatteryReader.from(c, intent)
            }
        }
        val sticky = runCatching {
            ContextCompat.registerReceiver(context, receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
        }.getOrNull()
        if (sticky != null) info = BatteryReader.from(context, sticky)
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }
    val saver = remember(resume, tick) { DeviceControls.powerSaveOn(context) }
    val root = remember(resume) { RootShell.known(context) }
    val saverSystem = remember { Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS) }
    val status = info.statusRes?.let { stringResource(it) }
    val infoRows = buildList {
        status?.let { add(infoRow(stringResource(R.string.surface_tool_battery_status), it)) }
        info.chargeTimeRemainingMs?.let { ms ->
            val minutes = (ms + 59_999) / 60_000
            add(
                infoRow(
                    stringResource(R.string.surface_tool_battery_full_in),
                    stringResource(R.string.surface_tool_battery_hours_minutes, minutes / 60, minutes % 60),
                ),
            )
        }
        info.healthRes?.let { add(infoRow(stringResource(R.string.surface_tool_battery_health), stringResource(it))) }
    }
    val saverRows = listOf(
        toggleRow(
            state = controlState(available = root, system = saverSystem),
            title = stringResource(R.string.device_battery_saver),
            checked = saver,
            system = saverSystem,
            onToggle = { on ->
                scope.launch {
                    if (!DeviceControls.setPowerSave(context, on)) context.toastFailed()
                    tick++
                }
            },
        ),
    )
    val level = info.levelPercent
    FfluePageScaffold(stateKey = "device_battery", title = stringResource(R.string.public_settings_battery), onBack = onBack) {
        if (level != null) item(key = "readout") { ToolReadout(text = "$level%", caption = status.orEmpty()) }
        policyGroup("details", null, infoRows)
        policyGroup("saver", null, saverRows)
    }
}

/**
 * 应用（R26）：和公开菜单一致的应用列表。内置应用显示为系统应用；第三方应用显示版本，
 * 通知、强行停止按这一页的退路显示。不提供卸载。
 */
@Composable
internal fun AppsPage(onBack: () -> Unit) {
    val readOnly = LocalDeviceReadOnly.current
    val apps = rememberPublicApps()
    var selected by remember { mutableStateOf<PublicAppInfo?>(null) }
    val systemApp = stringResource(R.string.device_app_system)
    val rows = apps.map { app ->
        PolicyRow(ControlState.ACTIVE) { _, last ->
            AgentSettingsEntry(
                title = app.label,
                subtitle = if (app.builtIn) systemApp else null,
                leading = { AppIcon(app.icon) },
                onClick = if (readOnly) null else ({ selected = app }),
                last = last,
            )
        }
    }
    FfluePageScaffold(stateKey = "device_apps", title = stringResource(R.string.public_settings_apps), onBack = onBack) {
        policyGroup("apps", null, rows)
    }
    selected?.let { app -> AppDialog(app) { selected = null } }
}

@Composable
private fun AppDialog(app: PublicAppInfo, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val root = remember { RootShell.known(context) }
    val version by produceState<String?>(null, app.packageName) {
        value = if (app.builtIn) null else withContext(Dispatchers.IO) {
            runCatching {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(app.packageName, 0).versionName
            }.getOrNull()
        }
    }
    val notifySystem = remember(app) { appNotificationIntent(app.packageName) }
    val detailsSystem = remember(app) { appDetailsIntent(app.packageName) }
    val notifyState = controlState(available = false, system = notifySystem, hasState = false)
    val stopState = controlState(available = root, system = detailsSystem, hasState = false)
    val actions = if (app.builtIn) emptyList() else listOf(
        PolicyRow(notifyState) { _, last ->
            SystemEntry(stringResource(R.string.public_settings_notifications), null, notifySystem, last)
        },
        entryRow(stopState, stringResource(R.string.device_app_force_stop), onClick = {
            onDismiss()
            scope.launch { if (!DeviceControls.forceStop(context, app.packageName)) context.toastFailed() }
        }, system = detailsSystem),
    ).filter { it.state != ControlState.HIDDEN }
    FlueAlertDialog(
        onDismissRequest = onDismiss,
        title = app.label,
        text = if (app.builtIn) stringResource(R.string.device_app_system) else version?.let { stringResource(R.string.device_app_version, it) },
        confirmText = stringResource(R.string.device_close),
        onConfirm = onDismiss,
    ) {
        actions.forEachIndexed { index, row -> row.content(row.state, index == actions.lastIndex) }
    }
}

/** 安全（R26）：屏幕锁定状态；更改屏幕锁定只能走系统设锁流程，所以只在退路是“系统页”时可点。 */
@Composable
internal fun SecurityPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val resume = rememberResumeTick()
    val secure = remember(resume) { context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true }
    val system = remember { Intent(DevicePolicyManager.ACTION_SET_NEW_PASSWORD) }
    val rows = listOf(
        infoRow(
            title = stringResource(R.string.device_screen_lock),
            subtitle = stringResource(if (secure) R.string.device_screen_lock_on else R.string.device_screen_lock_off),
            system = system,
            state = controlState(available = false, system = system),
        ),
    )
    FfluePageScaffold(stateKey = "device_security", title = stringResource(R.string.public_settings_security), onBack = onBack) {
        policyGroup("lock", null, rows)
    }
}

/** 系统（R26）：日期和时间、语言、重启和关机。 */
@Composable
internal fun SystemPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val resume = rememberResumeTick()
    var tick by remember { mutableIntStateOf(0) }
    val root = remember(resume) { RootShell.known(context) }
    val canWrite = remember(resume) { DeviceControls.canWriteSystem(context) }
    val autoTime = remember(resume, tick) { DeviceControls.globalInt(context, Settings.Global.AUTO_TIME, 1) == 1 }
    val autoZone = remember(resume, tick) { DeviceControls.globalInt(context, Settings.Global.AUTO_TIME_ZONE, 1) == 1 }
    val is24 = remember(resume, tick) { DateFormat.is24HourFormat(context) }
    var now by remember { mutableStateOf(Date()) }
    var confirm by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            now = Date()
            delay(1_000)
        }
    }

    fun putGlobal(key: String, on: Boolean) {
        scope.launch {
            if (!DeviceControls.putGlobalInt(context, key, if (on) 1 else 0)) context.toastFailed()
            tick++
        }
    }

    val dateSystem = remember { Intent(Settings.ACTION_DATE_SETTINGS) }
    val localeSystem = remember { Intent(Settings.ACTION_LOCALE_SETTINGS) }
    val rootState = controlState(available = root, system = dateSystem)
    val writeState = controlState(available = canWrite, system = dateSystem)
    val timeRows = listOf(
        infoRow(DateFormat.getTimeFormat(context).format(now), DateFormat.getLongDateFormat(context).format(now)),
        toggleRow(rootState, stringResource(R.string.device_auto_time), autoTime, { putGlobal(Settings.Global.AUTO_TIME, it) }, system = dateSystem),
        toggleRow(rootState, stringResource(R.string.device_auto_zone), autoZone, { putGlobal(Settings.Global.AUTO_TIME_ZONE, it) }, system = dateSystem),
        toggleRow(writeState, stringResource(R.string.device_24_hour), is24, { on ->
            scope.launch {
                if (!DeviceControls.putSystemInt(context, Settings.System.TIME_12_24, if (on) 24 else 12)) context.toastFailed()
                tick++
            }
        }, system = dateSystem),
    )
    val languageRows = listOf(
        infoRow(
            title = stringResource(R.string.device_language),
            subtitle = context.resources.configuration.locales[0].displayName,
            system = localeSystem,
            state = controlState(available = false, system = localeSystem),
        ),
    )
    val powerState = controlState(available = root, hasState = false)
    val powerRows = listOf(
        entryRow(powerState, stringResource(R.string.device_reboot), onClick = { confirm = true }),
        entryRow(powerState, stringResource(R.string.device_shutdown), onClick = { confirm = false }),
    )
    val timeTitle = stringResource(R.string.device_date_time)

    FfluePageScaffold(stateKey = "device_system", title = stringResource(R.string.public_settings_system), onBack = onBack) {
        policyGroup("time", timeTitle, timeRows)
        policyGroup("language", null, languageRows)
        policyGroup("power", null, powerRows)
    }

    confirm?.let { reboot ->
        FlueAlertDialog(
            onDismissRequest = { confirm = null },
            title = stringResource(if (reboot) R.string.device_reboot else R.string.device_shutdown),
            text = stringResource(if (reboot) R.string.device_reboot_confirm else R.string.device_shutdown_confirm),
            confirmText = stringResource(if (reboot) R.string.device_reboot else R.string.device_shutdown),
            dangerous = true,
            dismissText = stringResource(R.string.device_cancel),
            onConfirm = {
                confirm = null
                scope.launch {
                    val ok = if (reboot) DeviceControls.reboot(context) else DeviceControls.shutdown(context)
                    if (!ok) context.toastFailed()
                }
            },
        )
    }
}
