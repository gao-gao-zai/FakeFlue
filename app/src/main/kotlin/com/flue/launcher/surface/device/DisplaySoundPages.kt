package com.flue.launcher.surface.device

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.flue.launcher.R
import com.flue.launcher.surface.publicsettings.ControlState
import com.flue.launcher.surface.ui.FfluePageScaffold
import com.flue.launcher.surface.ui.rememberResumeTick
import com.flue.launcher.ui.settings.agent.AgentSettingsEntry
import com.flue.launcher.ui.settings.agent.AgentSettingsGroup
import com.flue.launcher.ui.style.FlueAlertDialog
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** 触摸振动开关（`Settings.System.HAPTIC_FEEDBACK_ENABLED` 已标记过时，系统仍在用这个键）。 */
private const val HAPTIC_FEEDBACK_KEY = "haptic_feedback_enabled"

/** 屏幕超时可选值（毫秒）。 */
internal val SCREEN_TIMEOUTS = listOf(15_000, 30_000, 60_000, 120_000, 300_000, 600_000)

internal fun Context.durationLabel(ms: Int): String =
    if (ms < 60_000) getString(R.string.device_seconds, ms / 1000) else getString(R.string.device_minutes, ms / 60_000)

/** 显示（R27）：亮度、自动亮度、屏幕超时。写系统设置靠“修改系统设置”或已确认的 Root；都没有时按退路显示。 */
@Composable
internal fun DisplayPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val resume = rememberResumeTick()
    var tick by remember { mutableIntStateOf(0) }
    val canWrite = remember(resume) { DeviceControls.canWriteSystem(context) }
    val hasLightSensor = remember { context.packageManager.hasSystemFeature(PackageManager.FEATURE_SENSOR_LIGHT) }
    var brightness by remember { mutableFloatStateOf(0f) }
    var auto by remember { mutableStateOf(false) }
    var timeout by remember { mutableIntStateOf(0) }
    var picking by remember { mutableStateOf(false) }
    LaunchedEffect(resume, tick) {
        brightness = DeviceControls.systemInt(context, Settings.System.SCREEN_BRIGHTNESS, 128).toFloat()
        auto = DeviceControls.systemInt(context, Settings.System.SCREEN_BRIGHTNESS_MODE, 0) ==
            Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
        timeout = DeviceControls.systemInt(context, Settings.System.SCREEN_OFF_TIMEOUT, 30_000)
    }

    fun put(key: String, value: Int) {
        scope.launch {
            if (!DeviceControls.putSystemInt(context, key, value)) context.toastFailed()
            tick++
        }
    }

    val displaySystem = remember { Intent(Settings.ACTION_DISPLAY_SETTINGS) }
    val state = controlState(available = canWrite, system = displaySystem)
    val timeoutLabel = context.durationLabel(timeout)
    val brightnessRows = buildList {
        add(
            sliderRow(
                state = state,
                title = stringResource(R.string.device_brightness),
                value = brightness,
                valueRange = 1f..255f,
                valueText = "${(brightness / 255f * 100).roundToInt()}%",
                system = displaySystem,
                onValueChange = { brightness = it },
                onFinished = { put(Settings.System.SCREEN_BRIGHTNESS, brightness.roundToInt()) },
            ),
        )
        if (hasLightSensor) {
            add(
                toggleRow(
                    state = state,
                    title = stringResource(R.string.device_auto_brightness),
                    checked = auto,
                    system = displaySystem,
                    onToggle = { on ->
                        put(
                            Settings.System.SCREEN_BRIGHTNESS_MODE,
                            if (on) Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC else Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
                        )
                    },
                ),
            )
        }
    }
    val timeoutRows = listOf(
        entryRow(state, stringResource(R.string.device_screen_timeout), timeoutLabel, onClick = { picking = true }, system = displaySystem),
    )

    FfluePageScaffold(stateKey = "device_display", title = stringResource(R.string.public_settings_display), onBack = onBack) {
        policyGroup("brightness", null, brightnessRows)
        policyGroup("timeout", null, timeoutRows)
    }

    if (picking) {
        ChoiceDialog(
            title = stringResource(R.string.device_screen_timeout),
            options = SCREEN_TIMEOUTS.map { it to context.durationLabel(it) },
            selected = timeout,
            onDismiss = { picking = false },
            onPick = {
                picking = false
                put(Settings.System.SCREEN_OFF_TIMEOUT, it)
            },
        )
    }
}

@Composable
internal fun <T> ChoiceDialog(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onDismiss: () -> Unit,
    onPick: (T) -> Unit,
) {
    FlueAlertDialog(
        onDismissRequest = onDismiss,
        title = title,
        confirmText = stringResource(R.string.device_cancel),
        onConfirm = onDismiss,
    ) {
        options.forEachIndexed { index, (value, label) ->
            AgentSettingsEntry(
                title = label,
                subtitle = if (value == selected) stringResource(R.string.device_current) else null,
                onClick = { onPick(value) },
                last = index == options.lastIndex,
            )
        }
    }
}

/** 一个音量流的显示信息。 */
private data class VolumeStream(val stream: Int, val labelRes: Int)

private val VOLUME_STREAMS = listOf(
    VolumeStream(AudioManager.STREAM_MUSIC, R.string.device_volume_media),
    VolumeStream(AudioManager.STREAM_RING, R.string.device_volume_ring),
    VolumeStream(AudioManager.STREAM_NOTIFICATION, R.string.device_volume_notification),
    VolumeStream(AudioManager.STREAM_ALARM, R.string.device_volume_alarm),
)

/** 音量滑条；松手后读回系统实际音量（勿扰、静音时系统可能拒绝修改）。 */
@Composable
private fun VolumeSlider(audio: AudioManager?, stream: Int, labelRes: Int, tick: Int, onChanged: () -> Unit) {
    val context = LocalContext.current
    val max = remember(audio, stream) { audio?.getStreamMaxVolume(stream)?.coerceAtLeast(1) ?: 1 }
    var value by remember(tick) { mutableFloatStateOf(audio?.getStreamVolume(stream)?.toFloat() ?: 0f) }
    DeviceSlider(
        title = stringResource(labelRes),
        value = value,
        valueRange = 0f..max.toFloat(),
        steps = (max - 1).coerceAtLeast(0),
        valueText = "${value.roundToInt()}/$max",
        enabled = audio != null,
        onValueChange = { value = it },
        onFinished = {
            val target = value.roundToInt()
            runCatching { audio?.setStreamVolume(stream, target, 0) }
            if (audio?.getStreamVolume(stream) != target) context.toastFailed()
            onChanged()
        },
    )
}

/** 声音（R27）：各音量、响铃方式、触摸振动、勿扰。音量用公开 API，总是可用。 */
@Composable
internal fun SoundPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val audio = remember { context.getSystemService(AudioManager::class.java) }
    val resume = rememberResumeTick()
    var tick by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val ringer = remember(resume, tick) { audio?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL }
    val canWrite = remember(resume) { DeviceControls.canWriteSystem(context) }
    val haptic = remember(resume, tick) { DeviceControls.systemInt(context, HAPTIC_FEEDBACK_KEY, 1) == 1 }
    val readOnly = LocalDeviceReadOnly.current

    fun setRinger(mode: Int) {
        if (readOnly) return
        runCatching { audio?.ringerMode = mode }
        if (audio?.ringerMode != mode) context.toastFailed()
        tick++
    }

    val soundSystem = remember { Intent(Settings.ACTION_SOUND_SETTINGS) }
    val hapticState = controlState(available = canWrite, system = soundSystem)
    val ringerRows = listOf(
        toggleRow(
            state = ControlState.ACTIVE,
            title = stringResource(R.string.device_ringer_vibrate),
            checked = ringer == AudioManager.RINGER_MODE_VIBRATE,
            onToggle = { on -> setRinger(if (on) AudioManager.RINGER_MODE_VIBRATE else AudioManager.RINGER_MODE_NORMAL) },
        ),
        toggleRow(
            state = hapticState,
            title = stringResource(R.string.device_touch_vibration),
            checked = haptic,
            system = soundSystem,
            onToggle = { on ->
                scope.launch {
                    if (!DeviceControls.putSystemInt(context, HAPTIC_FEEDBACK_KEY, if (on) 1 else 0)) {
                        context.toastFailed()
                    }
                    tick++
                }
            },
        ),
    )
    val ringerTitle = stringResource(R.string.device_ringer_group)
    val dndRows = dndRows(tick + resume) { tick++ }

    FfluePageScaffold(stateKey = "device_sound", title = stringResource(R.string.public_settings_sound), onBack = onBack) {
        item(key = "volumes") {
            AgentSettingsGroup(stringResource(R.string.device_volume_group)) {
                VOLUME_STREAMS.forEach { VolumeSlider(audio, it.stream, it.labelRes, tick + resume) { tick++ } }
            }
        }
        policyGroup("ringer", ringerTitle, ringerRows)
        policyGroup("dnd", null, dndRows)
    }
}

/** 勿扰开关：有勿扰权限用公开 API，否则用已确认的 Root；都没有时按这一页的退路显示。 */
@Composable
internal fun dndRows(tick: Int, onChanged: () -> Unit): List<PolicyRow> {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val on = remember(tick) { DeviceControls.dndOn(context) }
    val canSet = remember(tick) { DeviceControls.canSetDnd(context) }
    val system = remember { Intent("android.settings.ZEN_MODE_SETTINGS") }
    return listOf(
        toggleRow(
            state = controlState(available = canSet, system = system),
            title = stringResource(R.string.device_dnd),
            subtitle = stringResource(R.string.device_dnd_sub),
            checked = on,
            system = system,
            onToggle = { next ->
                scope.launch {
                    if (!DeviceControls.setDnd(context, next)) context.toastFailed()
                    onChanged()
                }
            },
        ),
    )
}
