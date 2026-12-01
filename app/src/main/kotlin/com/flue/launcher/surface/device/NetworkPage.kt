package com.flue.launcher.surface.device

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.NetworkWifi1Bar
import androidx.compose.material.icons.rounded.NetworkWifi2Bar
import androidx.compose.material.icons.rounded.NetworkWifi3Bar
import androidx.compose.material.icons.rounded.SignalWifi0Bar
import androidx.compose.material.icons.rounded.SignalWifi4Bar
import androidx.compose.material3.Icon
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.flue.launcher.R
import com.flue.launcher.surface.publicsettings.ControlState
import com.flue.launcher.ui.theme.LauncherTheme
import com.flue.launcher.surface.ui.FfluePageScaffold
import com.flue.launcher.surface.ui.rememberResumeTick
import com.flue.launcher.ui.settings.agent.AgentSettingsEntry
import com.flue.launcher.ui.style.FlueAlertDialog
import com.flue.launcher.ui.style.FlueTextField
import kotlinx.coroutines.launch

/**
 * 网络（R27）：Wi-Fi、移动数据、飞行模式。全部操作靠已确认的 Root，状态都从系统读回。
 * 没有 Root 时按这一页的退路显示（隐藏／只读／系统子页）。
 */
@Composable
internal fun NetworkPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val resume = rememberResumeTick()
    val readOnly = LocalDeviceReadOnly.current
    var refresh by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var wifiOn by remember { mutableStateOf(DeviceControls.wifiEnabled(context)) }
    var connected by remember { mutableStateOf<String?>(null) }
    var results by remember { mutableStateOf<List<WifiScanResult>>(emptyList()) }
    var saved by remember { mutableStateOf<List<WifiSavedNetwork>>(emptyList()) }
    var scanning by remember { mutableStateOf(false) }
    var dataOn by remember { mutableStateOf(DeviceControls.mobileDataEnabled(context)) }
    var airplane by remember { mutableStateOf(DeviceControls.airplaneOn(context)) }
    var selected by remember { mutableStateOf<WifiScanResult?>(null) }
    val telephony = remember { DeviceControls.hasTelephony(context) }
    // 没有已确认的 Root 时只显示真实状态，开关不可操作（目标 SDK 不允许普通应用开关 Wi-Fi）。
    val root = remember(resume) { RootShell.known(context) }

    LaunchedEffect(resume, refresh) {
        wifiOn = DeviceControls.wifiEnabled(context)
        dataOn = DeviceControls.mobileDataEnabled(context)
        airplane = DeviceControls.airplaneOn(context)
        if (!wifiOn) {
            connected = null
            results = emptyList()
            saved = emptyList()
            return@LaunchedEffect
        }
        if (readOnly || !root) {
            connected = DeviceControls.connectedSsidPublic(context)
            return@LaunchedEffect
        }
        connected = DeviceControls.connectedSsid(context)
        saved = DeviceControls.savedNetworks(context)
        results = DeviceControls.scan(context, refresh = false)
    }

    fun act(block: suspend () -> Boolean) {
        if (busy || readOnly) return
        busy = true
        scope.launch {
            if (!block()) context.toastFailed()
            busy = false
            refresh++
        }
    }

    val wifiSystem = remember { Intent(Settings.ACTION_WIFI_SETTINGS) }
    val dataSystem = remember { Intent(Settings.ACTION_DATA_ROAMING_SETTINGS) }
    val wifiState = controlState(available = root, system = wifiSystem)
    val nearbyState = controlState(available = root, hasState = false)
    val mobileState = controlState(available = root, system = dataSystem)
    // 飞行模式的系统入口在多数机型上是网络总览，不作为退路。
    val airplaneState = controlState(available = root)
    val wifiTitle = stringResource(R.string.device_wifi)
    val connectedLabel = stringResource(R.string.device_wifi_connected)
    val wifiRows = buildList {
        add(toggleRow(wifiState, wifiTitle, wifiOn, onToggle = { on -> act { DeviceControls.setWifi(context, on) } }, system = wifiSystem, busy = busy))
        val ssid = connected?.takeIf { wifiOn }
        if (ssid != null && wifiState != ControlState.HIDDEN) {
            add(
                entryRow(
                    state = if (wifiState == ControlState.ACTIVE) ControlState.ACTIVE else ControlState.READ_ONLY,
                    title = ssid,
                    subtitle = connectedLabel,
                    onClick = { selected = results.firstOrNull { it.ssid == ssid } ?: WifiScanResult(ssid, 0, WifiSecurity.WPA2) },
                ),
            )
        }
    }
    val nearby = if (wifiOn && nearbyState == ControlState.ACTIVE) results.filter { it.ssid != connected } else emptyList()
    val nearbyRows = if (!wifiOn || nearbyState != ControlState.ACTIVE) emptyList() else buildList {
        nearby.forEach { result ->
            val isSaved = saved.any { it.ssid == result.ssid }
            val label = stringResource(
                when {
                    isSaved -> R.string.device_wifi_saved
                    result.security == WifiSecurity.UNSUPPORTED -> R.string.device_wifi_unsupported
                    result.security.needsPassword -> R.string.device_wifi_secured
                    else -> R.string.device_wifi_open
                },
            )
            add(PolicyRow(ControlState.ACTIVE) { _, last -> WifiResultEntry(result, label, readOnly, last) { selected = result } })
        }
        val scanTitle = stringResource(if (scanning) R.string.device_wifi_scanning else R.string.device_wifi_scan)
        add(
            PolicyRow(ControlState.ACTIVE) { _, last ->
                AgentSettingsEntry(
                    title = scanTitle,
                    enabled = !scanning,
                    onClick = if (readOnly || scanning) null else ({
                        scanning = true
                        scope.launch {
                            results = DeviceControls.scan(context, refresh = true)
                            kotlinx.coroutines.delay(3_000)
                            results = DeviceControls.scan(context, refresh = false)
                            scanning = false
                        }
                    }),
                    last = last,
                )
            },
        )
    }
    val mobileRows = if (!telephony) emptyList() else listOf(
        toggleRow(mobileState, stringResource(R.string.device_mobile_data), dataOn, { on -> act { DeviceControls.setMobileData(context, on) } }, system = dataSystem, busy = busy),
        toggleRow(airplaneState, stringResource(R.string.device_airplane), airplane, { on -> act { DeviceControls.setAirplane(context, on) } }, busy = busy),
    )
    val nearbyTitle = stringResource(R.string.device_wifi_nearby)
    val mobileTitle = stringResource(R.string.device_mobile_group)

    FfluePageScaffold(stateKey = "device_network", title = stringResource(R.string.public_settings_network), onBack = onBack) {
        policyGroup("wifi", null, wifiRows)
        policyGroup("wifi_nearby", nearbyTitle, nearbyRows)
        policyGroup("mobile", mobileTitle, mobileRows)
    }

    selected?.let { network ->
        val savedEntry = saved.firstOrNull { it.ssid == network.ssid }
        WifiNetworkDialog(
            network = network,
            isConnected = network.ssid == connected,
            savedNetwork = savedEntry,
            onDismiss = { selected = null },
            onConnect = { password ->
                selected = null
                act { DeviceControls.connect(context, network.ssid, network.security, password) }
            },
            onForget = { entry ->
                selected = null
                act { DeviceControls.forget(context, entry) }
            },
        )
    }
}

@Composable
private fun WifiNetworkDialog(
    network: WifiScanResult,
    isConnected: Boolean,
    savedNetwork: WifiSavedNetwork?,
    onDismiss: () -> Unit,
    onConnect: (String?) -> Unit,
    onForget: (WifiSavedNetwork) -> Unit,
) {
    var password by remember { mutableStateOf("") }
    val canConnect = !isConnected && network.security != WifiSecurity.UNSUPPORTED
    val needsPassword = canConnect && network.security.needsPassword
    if (!canConnect && savedNetwork == null) {
        FlueAlertDialog(
            onDismissRequest = onDismiss,
            title = network.ssid,
            text = stringResource(
                if (isConnected) R.string.device_wifi_connected else R.string.device_wifi_unsupported,
            ),
            confirmText = stringResource(R.string.device_close),
            onConfirm = onDismiss,
        )
        return
    }
    FlueAlertDialog(
        onDismissRequest = onDismiss,
        title = network.ssid,
        confirmText = stringResource(if (canConnect) R.string.device_wifi_connect else R.string.device_wifi_forget),
        confirmEnabled = !needsPassword || password.length >= 8,
        dangerous = !canConnect,
        onConfirm = {
            if (canConnect) onConnect(password.takeIf { needsPassword }) else savedNetwork?.let(onForget)
        },
        dismissText = stringResource(R.string.device_cancel),
        text = if (canConnect && savedNetwork != null) stringResource(R.string.device_wifi_saved_hint) else null,
    ) {
        if (needsPassword) {
            FlueTextField(
                value = password,
                onValueChange = { password = it },
                modifier = Modifier.fillMaxWidth(),
                label = stringResource(R.string.device_wifi_password),
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            )
        }
        if (canConnect && savedNetwork != null) {
            AgentSettingsEntry(
                title = stringResource(R.string.device_wifi_forget),
                onClick = { onForget(savedNetwork) },
                last = true,
            )
        }
    }
}

/** 附近网络的一行：名称、是否加密，右侧信号格（普通手表的样子，不显示“信号 n/4”）。 */
@Composable
private fun WifiResultEntry(result: WifiScanResult, label: String, readOnly: Boolean, last: Boolean, onClick: () -> Unit) {
    val style = LauncherTheme.style
    AgentSettingsEntry(
        title = result.ssid,
        subtitle = label,
        onClick = if (readOnly) null else onClick,
        trailing = {
            Icon(
                imageVector = wifiSignalIcon(DeviceCommands.signalLevel(result.rssi)),
                contentDescription = null,
                tint = style.secondaryTextColor,
                modifier = Modifier.size(20.dp),
            )
        },
        last = last,
    )
}

internal fun wifiSignalIcon(level: Int): ImageVector = when (level) {
    0 -> Icons.Rounded.SignalWifi0Bar
    1 -> Icons.Rounded.NetworkWifi1Bar
    2 -> Icons.Rounded.NetworkWifi2Bar
    3 -> Icons.Rounded.NetworkWifi3Bar
    else -> Icons.Rounded.SignalWifi4Bar
}
