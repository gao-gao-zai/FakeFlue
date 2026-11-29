package com.flue.launcher.surface.device

import android.app.KeyguardManager
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.flue.launcher.R
import com.flue.launcher.surface.SurfaceRuntime
import com.flue.launcher.surface.apps.PublicAppRules
import com.flue.launcher.surface.tools.battery.BatteryToolScreen
import com.flue.launcher.surface.ui.FfluePageScaffold
import com.flue.launcher.surface.ui.rememberResumeTick
import com.flue.launcher.ui.settings.agent.AgentSettingsEntry
import com.flue.launcher.ui.settings.agent.AgentSettingsGroup
import com.flue.launcher.ui.style.FlueAlertDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Date

/** 公开应用的显示信息。 */
internal data class PublicAppInfo(val packageName: String, val label: String, val version: String?)

/**
 * 伪装公开设置里能看到的应用：只有已公开的第三方应用（R10、R26）。
 * 隐藏应用、本应用和系统设置应用都不出现。
 */
internal object PublicAppsList {
    fun packagesOf(entries: Set<String>, ownPackage: String): List<String> = entries
        .map { it.substringBefore('/') }
        .filter { it.isNotBlank() && it != ownPackage && !PublicAppRules.isSystemSettings(it) }
        .distinct()

    suspend fun load(context: Context): List<PublicAppInfo> {
        val entries = SurfaceRuntime.get(context).disguisePublicApps()
        return withContext(Dispatchers.IO) {
            val pm = context.packageManager
            packagesOf(entries, context.packageName).mapNotNull { pkg ->
                runCatching {
                    @Suppress("DEPRECATION")
                    val info = pm.getPackageInfo(pkg, 0)
                    PublicAppInfo(pkg, info.applicationInfo?.loadLabel(pm)?.toString() ?: pkg, info.versionName)
                }.getOrNull()
            }.sortedBy { it.label }
        }
    }
}

private fun appNotificationIntent(packageName: String): Intent =
    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)

/** 通知（R26）：勿扰，以及每个公开应用自己的系统通知页（应用级）。 */
@Composable
internal fun NotificationsPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val resume = rememberResumeTick()
    var tick by remember { mutableIntStateOf(0) }
    val readOnly = LocalDeviceReadOnly.current
    val apps by produceState(emptyList<PublicAppInfo>(), resume) { value = PublicAppsList.load(context) }
    FfluePageScaffold(stateKey = "device_notifications", title = stringResource(R.string.public_settings_notifications), onBack = onBack) {
        item(key = "dnd") { DndGroup(tick + resume) { tick++ } }
        item(key = "apps") {
            AgentSettingsGroup(stringResource(R.string.device_notifications_apps)) {
                if (apps.isEmpty()) AgentSettingsEntry(title = stringResource(R.string.device_apps_none), last = true)
                apps.forEachIndexed { index, app ->
                    AgentSettingsEntry(
                        title = app.label,
                        onClick = if (readOnly) null else ({ context.openSystemPage(appNotificationIntent(app.packageName)) }),
                        last = index == apps.lastIndex,
                    )
                }
            }
        }
    }
}

/** 电池（R26、R31）：真实电池信息，加上省电模式。 */
@Composable
internal fun BatteryPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val resume = rememberResumeTick()
    var tick by remember { mutableIntStateOf(0) }
    val saver = remember(resume, tick) { DeviceControls.powerSaveOn(context) }
    val root = remember(resume) { RootShell.known(context) }
    BatteryToolScreen(onBack = onBack) {
        item(key = "saver") {
            AgentSettingsGroup {
                DeviceToggle(
                    title = stringResource(R.string.device_battery_saver),
                    checked = saver,
                    enabled = root,
                    onToggle = { on ->
                        scope.launch {
                            if (!DeviceControls.setPowerSave(context, on)) context.toastFailed()
                            tick++
                        }
                    },
                    last = true,
                )
            }
        }
    }
}

/** 应用（R26）：只列公开应用的名称和版本；应用级的通知设置；有 Root 时可强行停止。不提供卸载。 */
@Composable
internal fun AppsPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val resume = rememberResumeTick()
    val readOnly = LocalDeviceReadOnly.current
    val root = remember(resume) { RootShell.known(context) }
    val apps by produceState(emptyList<PublicAppInfo>(), resume) { value = PublicAppsList.load(context) }
    var selected by remember { mutableStateOf<PublicAppInfo?>(null) }
    FfluePageScaffold(stateKey = "device_apps", title = stringResource(R.string.public_settings_apps), onBack = onBack) {
        item(key = "apps") {
            AgentSettingsGroup {
                if (apps.isEmpty()) AgentSettingsEntry(title = stringResource(R.string.device_apps_none), last = true)
                apps.forEachIndexed { index, app ->
                    AgentSettingsEntry(
                        title = app.label,
                        subtitle = app.version?.let { stringResource(R.string.device_app_version, it) },
                        onClick = if (readOnly) null else ({ selected = app }),
                        last = index == apps.lastIndex,
                    )
                }
            }
        }
    }
    selected?.let { app ->
        FlueAlertDialog(
            onDismissRequest = { selected = null },
            title = app.label,
            text = app.version?.let { stringResource(R.string.device_app_version, it) },
            confirmText = stringResource(R.string.device_close),
            onConfirm = { selected = null },
        ) {
            AgentSettingsEntry(
                title = stringResource(R.string.public_settings_notifications),
                onClick = {
                    selected = null
                    context.openSystemPage(appNotificationIntent(app.packageName))
                },
                last = !root,
            )
            if (root) {
                AgentSettingsEntry(
                    title = stringResource(R.string.device_app_force_stop),
                    onClick = {
                        selected = null
                        scope.launch { if (!DeviceControls.forceStop(context, app.packageName)) context.toastFailed() }
                    },
                    last = true,
                )
            }
        }
    }
}

/** 安全（R26）：屏幕锁定状态；更改屏幕锁定只走系统设锁流程（必要的系统页，进入前要验证原锁屏）。 */
@Composable
internal fun SecurityPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val resume = rememberResumeTick()
    val readOnly = LocalDeviceReadOnly.current
    val secure = remember(resume) { context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true }
    FfluePageScaffold(stateKey = "device_security", title = stringResource(R.string.public_settings_security), onBack = onBack) {
        item(key = "lock") {
            AgentSettingsGroup {
                AgentSettingsEntry(
                    title = stringResource(R.string.device_screen_lock),
                    subtitle = stringResource(if (secure) R.string.device_screen_lock_on else R.string.device_screen_lock_off),
                    onClick = if (readOnly) null else ({ context.openSystemPage(Intent(DevicePolicyManager.ACTION_SET_NEW_PASSWORD)) }),
                    last = true,
                )
            }
        }
    }
}

/** 系统（R26）：日期和时间、语言、重启和关机。 */
@Composable
internal fun SystemPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val resume = rememberResumeTick()
    val readOnly = LocalDeviceReadOnly.current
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

    FfluePageScaffold(stateKey = "device_system", title = stringResource(R.string.public_settings_system), onBack = onBack) {
        item(key = "time") {
            AgentSettingsGroup(stringResource(R.string.device_date_time)) {
                AgentSettingsEntry(
                    title = DateFormat.getTimeFormat(context).format(now),
                    subtitle = DateFormat.getLongDateFormat(context).format(now),
                )
                DeviceToggle(
                    title = stringResource(R.string.device_auto_time),
                    checked = autoTime,
                    enabled = root,
                    onToggle = { putGlobal(Settings.Global.AUTO_TIME, it) },
                )
                DeviceToggle(
                    title = stringResource(R.string.device_auto_zone),
                    checked = autoZone,
                    enabled = root,
                    onToggle = { putGlobal(Settings.Global.AUTO_TIME_ZONE, it) },
                )
                DeviceToggle(
                    title = stringResource(R.string.device_24_hour),
                    checked = is24,
                    enabled = canWrite,
                    onToggle = { on ->
                        scope.launch {
                            if (!DeviceControls.putSystemInt(context, Settings.System.TIME_12_24, if (on) 24 else 12)) context.toastFailed()
                            tick++
                        }
                    },
                    last = root,
                )
                if (!root) {
                    // 没有 Root 时手动改时间只能交给系统的日期和时间子页。
                    AgentSettingsEntry(
                        title = stringResource(R.string.device_date_time_more),
                        onClick = if (readOnly) null else ({ context.openSystemPage(Intent(Settings.ACTION_DATE_SETTINGS)) }),
                        last = true,
                    )
                }
            }
        }
        item(key = "language") {
            AgentSettingsGroup {
                AgentSettingsEntry(
                    title = stringResource(R.string.device_language),
                    subtitle = context.resources.configuration.locales[0].displayName,
                    onClick = if (readOnly) null else ({ context.openSystemPage(Intent(Settings.ACTION_LOCALE_SETTINGS)) }),
                    last = true,
                )
            }
        }
        if (root) {
            item(key = "power") {
                AgentSettingsGroup {
                    AgentSettingsEntry(
                        title = stringResource(R.string.device_reboot),
                        onClick = if (readOnly) null else ({ confirm = true }),
                    )
                    AgentSettingsEntry(
                        title = stringResource(R.string.device_shutdown),
                        onClick = if (readOnly) null else ({ confirm = false }),
                        last = true,
                    )
                }
            }
        }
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

