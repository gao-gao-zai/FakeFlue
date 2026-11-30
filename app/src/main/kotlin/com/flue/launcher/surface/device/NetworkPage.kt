package com.flue.launcher.surface.device

import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.flue.launcher.R
import com.flue.launcher.surface.ui.FfluePageScaffold
import com.flue.launcher.surface.ui.rememberResumeTick
import com.flue.launcher.ui.settings.agent.AgentSettingsEntry
import com.flue.launcher.ui.settings.agent.AgentSettingsGroup
import com.flue.launcher.ui.style.FlueAlertDialog
import com.flue.launcher.ui.style.FlueTextField
import kotlinx.coroutines.launch

/** 网络（R27）：Wi-Fi、移动数据、飞行模式。全部操作靠已确认的 Root，状态都从系统读回。 */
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

    FfluePageScaffold(stateKey = "device_network", title = stringResource(R.string.public_settings_network), onBack = onBack) {
        item(key = "wifi") {
            AgentSettingsGroup(stringResource(R.string.device_wifi)) {
                DeviceToggle(
                    title = stringResource(R.string.device_wifi),
                    checked = wifiOn,
                    enabled = root && !busy,
                    onToggle = { on -> act { DeviceControls.setWifi(context, on) } },
                    last = !wifiOn || connected == null,
                )
                connected?.takeIf { wifiOn }?.let { ssid ->
                    AgentSettingsEntry(
                        title = ssid,
                        subtitle = stringResource(R.string.device_wifi_connected),
                        onClick = if (readOnly || !root) null else ({
                            selected = results.firstOrNull { it.ssid == ssid } ?: WifiScanResult(ssid, 0, WifiSecurity.WPA2)
                        }),
                        last = true,
                    )
                }
            }
        }
        if (wifiOn && root) {
            item(key = "wifi_nearby") {
                val nearby = results.filter { it.ssid != connected }
                AgentSettingsGroup(stringResource(R.string.device_wifi_nearby)) {
                    nearby.forEach { result ->
                        val isSaved = saved.any { it.ssid == result.ssid }
                        AgentSettingsEntry(
                            title = result.ssid,
                            subtitle = stringResource(
                                when {
                                    isSaved -> R.string.device_wifi_saved
                                    result.security == WifiSecurity.UNSUPPORTED -> R.string.device_wifi_unsupported
                                    result.security.needsPassword -> R.string.device_wifi_secured
                                    else -> R.string.device_wifi_open
                                },
                            ) + " · " + stringResource(R.string.device_wifi_signal, DeviceCommands.signalLevel(result.rssi)),
                            onClick = if (readOnly) null else ({ selected = result }),
                        )
                    }
                    AgentSettingsEntry(
                        title = stringResource(if (scanning) R.string.device_wifi_scanning else R.string.device_wifi_scan),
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
                        last = true,
                    )
                }
            }
        }
        if (telephony) {
            item(key = "mobile") {
                AgentSettingsGroup(stringResource(R.string.device_mobile_group)) {
                    DeviceToggle(
                        title = stringResource(R.string.device_mobile_data),
                        checked = dataOn,
                        enabled = root && !busy,
                        onToggle = { on -> act { DeviceControls.setMobileData(context, on) } },
                    )
                    DeviceToggle(
                        title = stringResource(R.string.device_airplane),
                        checked = airplane,
                        enabled = root && !busy,
                        onToggle = { on -> act { DeviceControls.setAirplane(context, on) } },
                        last = true,
                    )
                }
            }
        }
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
