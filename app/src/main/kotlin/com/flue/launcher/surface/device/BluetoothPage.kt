package com.flue.launcher.surface.device

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import com.flue.launcher.R
import com.flue.launcher.surface.publicsettings.ControlState
import com.flue.launcher.surface.ui.FfluePageScaffold
import com.flue.launcher.surface.ui.rememberResumeTick
import com.flue.launcher.ui.settings.agent.AgentSettingsEntry
import com.flue.launcher.ui.style.FlueAlertDialog
import kotlinx.coroutines.launch

/** 蓝牙设备的显示信息。 */
internal data class BtDevice(val address: String, val name: String, val connected: Boolean)

/**
 * 蓝牙的公开 API 封装（Android 11 上普通应用可以开关蓝牙、配对和取消配对）。
 * 取消配对、读取连接状态是系统隐藏方法，只用反射调用，失败如实返回。
 */
@SuppressLint("MissingPermission")
internal object BluetoothControls {
    fun adapter(context: Context): BluetoothAdapter? = context.getSystemService(BluetoothManager::class.java)?.adapter

    fun enabled(context: Context): Boolean = runCatching { adapter(context)?.isEnabled == true }.getOrDefault(false)

    @Suppress("DEPRECATION")
    suspend fun setEnabled(context: Context, on: Boolean): Boolean {
        val adapter = adapter(context) ?: return false
        val asked = runCatching { if (on) adapter.enable() else adapter.disable() }.getOrDefault(false)
        if (!asked) RootShell.run(context, DeviceCommands.bluetooth(on)) ?: return false
        return DeviceControls.awaitTrue(8_000) { enabled(context) == on }
    }

    fun bonded(context: Context): List<BtDevice> = runCatching {
        adapter(context)?.bondedDevices.orEmpty().map { it.toBt() }.sortedWith(compareBy({ !it.connected }, { it.name }))
    }.getOrDefault(emptyList())

    /** Android 10–11 搜索需要精确位置权限；Android 12 起需要附近设备权限。日常页面不申请。 */
    fun canDiscover(context: Context): Boolean = DeviceControls.granted(
        context,
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Manifest.permission.BLUETOOTH_SCAN else Manifest.permission.ACCESS_FINE_LOCATION,
    )

    fun startDiscovery(context: Context): Boolean = runCatching {
        val adapter = adapter(context) ?: return false
        if (adapter.isDiscovering) adapter.cancelDiscovery()
        adapter.startDiscovery()
    }.getOrDefault(false)

    fun cancelDiscovery(context: Context) {
        runCatching { adapter(context)?.cancelDiscovery() }
    }

    fun device(context: Context, address: String): BluetoothDevice? =
        runCatching { adapter(context)?.getRemoteDevice(address) }.getOrNull()

    fun pair(context: Context, address: String): Boolean = runCatching { device(context, address)?.createBond() == true }.getOrDefault(false)

    fun unpair(context: Context, address: String): Boolean = runCatching {
        val device = device(context, address) ?: return false
        device.javaClass.getMethod("removeBond").invoke(device) as Boolean
    }.getOrDefault(false)

    fun isBonded(context: Context, address: String): Boolean =
        runCatching { device(context, address)?.bondState == BluetoothDevice.BOND_BONDED }.getOrDefault(false)

    fun BluetoothDevice.toBt(): BtDevice = BtDevice(
        address = address,
        // 没有名称时显示空字符串，由页面换成“未知设备”；不显示 MAC 地址。
        name = runCatching { name }.getOrNull()?.takeIf { it.isNotBlank() }.orEmpty(),
        connected = runCatching { javaClass.getMethod("isConnected").invoke(this) as Boolean }.getOrDefault(false),
    )
}

/** 蓝牙（R27）：开关、已配对设备、搜索与配对、取消配对。 */
@Composable
internal fun BluetoothPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val resume = rememberResumeTick()
    val readOnly = LocalDeviceReadOnly.current
    var tick by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var discovering by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<List<BtDevice>>(emptyList()) }
    var selected by remember { mutableStateOf<BtDevice?>(null) }
    val on = remember(resume, tick) { BluetoothControls.enabled(context) }
    val paired = remember(resume, tick, on) { if (on) BluetoothControls.bonded(context) else emptyList() }
    val canDiscover = remember(resume) { BluetoothControls.canDiscover(context) }
    val controllable = remember(resume) { DeviceControls.bluetoothUsable(context) || RootShell.known(context) }

    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            @SuppressLint("MissingPermission")
            override fun onReceive(c: Context, intent: Intent) {
                when (intent.action) {
                    BluetoothDevice.ACTION_FOUND -> {
                        @Suppress("DEPRECATION")
                        val device = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE) ?: return
                        if (runCatching { device.bondState }.getOrNull() == BluetoothDevice.BOND_BONDED) return
                        val bt = with(BluetoothControls) { device.toBt() }
                        found = (found.filter { it.address != bt.address } + bt)
                    }
                    BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> discovering = false
                    else -> tick++
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(BluetoothDevice.ACTION_FOUND)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
        }
        runCatching { ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED) }
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
            BluetoothControls.cancelDiscovery(context)
        }
    }

    val btSystem = remember { Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS) }
    val switchState = controlState(available = controllable, system = btSystem)
    val discoverState = controlState(available = canDiscover, hasState = false)
    val unknown = stringResource(R.string.device_bt_unknown)
    fun nameOf(device: BtDevice) = device.name.ifBlank { unknown }
    val switchRows = listOf(
        toggleRow(
            state = switchState,
            title = stringResource(R.string.public_settings_bluetooth),
            checked = on,
            busy = busy,
            system = btSystem,
            onToggle = { next ->
                if (!readOnly && !busy) {
                    busy = true
                    scope.launch {
                        if (!BluetoothControls.setEnabled(context, next)) context.toastFailed()
                        busy = false
                        found = emptyList()
                        tick++
                    }
                }
            },
        ),
    )
    val pairedRows = if (!on || switchState == ControlState.HIDDEN) emptyList() else paired.map { device ->
        entryRow(
            state = if (switchState == ControlState.ACTIVE) ControlState.ACTIVE else ControlState.READ_ONLY,
            title = nameOf(device),
            subtitle = stringResource(if (device.connected) R.string.device_bt_connected else R.string.device_bt_not_connected),
            onClick = { selected = device },
        )
    }
    val foundRows = if (!on || discoverState != ControlState.ACTIVE || switchState != ControlState.ACTIVE) emptyList() else buildList {
        val tapToPair = stringResource(R.string.device_bt_tap_to_pair)
        found.forEach { device ->
            add(
                entryRow(ControlState.ACTIVE, nameOf(device), tapToPair, onClick = {
                    BluetoothControls.cancelDiscovery(context)
                    // 配对确认由系统弹出（必要的系统界面）；结果通过配对状态广播读回。
                    if (!BluetoothControls.pair(context, device.address)) context.toastFailed()
                }),
            )
        }
        val searchTitle = stringResource(if (discovering) R.string.device_bt_searching else R.string.device_bt_search)
        add(
            PolicyRow(ControlState.ACTIVE) { _, last ->
                AgentSettingsEntry(
                    title = searchTitle,
                    enabled = !discovering,
                    onClick = if (readOnly || discovering) null else ({
                        found = emptyList()
                        discovering = BluetoothControls.startDiscovery(context)
                        if (!discovering) context.toastFailed()
                    }),
                    last = last,
                )
            },
        )
    }
    val pairedTitle = stringResource(R.string.device_bt_paired)
    val availableTitle = stringResource(R.string.device_bt_available)

    FfluePageScaffold(stateKey = "device_bluetooth", title = stringResource(R.string.public_settings_bluetooth), onBack = onBack) {
        policyGroup("bt_switch", null, switchRows)
        policyGroup("bt_paired", pairedTitle, pairedRows)
        policyGroup("bt_found", availableTitle, foundRows)
    }

    selected?.let { device ->
        FlueAlertDialog(
            onDismissRequest = { selected = null },
            title = device.name.ifBlank { stringResource(R.string.device_bt_unknown) },
            text = stringResource(R.string.device_bt_unpair_hint),
            confirmText = stringResource(R.string.device_bt_unpair),
            dangerous = true,
            dismissText = stringResource(R.string.device_cancel),
            onConfirm = {
                selected = null
                scope.launch {
                    val ok = BluetoothControls.unpair(context, device.address) &&
                        DeviceControls.awaitTrue(5_000) { !BluetoothControls.isBonded(context, device.address) }
                    if (!ok) context.toastFailed()
                    tick++
                }
            },
        )
    }
}
