package com.flue.launcher.surface.device

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flue.launcher.R
import com.flue.launcher.surface.SurfaceRuntime
import com.flue.launcher.surface.publicsettings.ControlState
import com.flue.launcher.surface.publicsettings.PublicPageRules
import com.flue.launcher.surface.publicsettings.UnavailablePolicy
import com.flue.launcher.surface.system.HandoffKind
import com.flue.launcher.ui.settings.agent.AgentSettingsGroup
import com.flue.launcher.ui.settings.agent.AgentSettingsEntry
import com.flue.launcher.ui.style.FlueSlider
import com.flue.launcher.ui.style.FlueSwitchIndicator
import com.flue.launcher.ui.theme.LauncherTheme

/**
 * 教程预览里的内置页只读（R27）：所有开关、滑条和跳转都不响应。
 */
internal val LocalDeviceReadOnly = compositionLocalOf { false }

/** 一行开关。[enabled] 为 false 表示缺少能力，只显示真实状态。 */
@Composable
internal fun DeviceToggle(
    title: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
    subtitle: String? = null,
    enabled: Boolean = true,
    last: Boolean = false,
) {
    val active = enabled && !LocalDeviceReadOnly.current
    AgentSettingsEntry(
        title = title,
        subtitle = subtitle,
        enabled = enabled,
        onClick = if (active) ({ onToggle(!checked) }) else null,
        trailing = { FlueSwitchIndicator(checked = checked, enabled = enabled) },
        last = last,
    )
}

/** 带标题和当前值的滑条，松手时才写入。 */
@Composable
internal fun DeviceSlider(
    title: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    onFinished: () -> Unit,
    valueText: String? = null,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    enabled: Boolean = true,
) {
    val style = LauncherTheme.style
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = style.titleColor, fontSize = 14.sp, modifier = Modifier.weight(1f))
            if (valueText != null) Text(valueText, color = style.secondaryTextColor, fontSize = 12.sp)
        }
        FlueSlider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            steps = steps,
            enabled = enabled && !LocalDeviceReadOnly.current,
            onValueChangeFinished = onFinished,
        )
    }
}

internal fun Context.toastFailed() {
    Toast.makeText(this, R.string.device_action_failed, Toast.LENGTH_SHORT).show()
}

/**
 * 打开一个单个系统子页（管理中把这一页的退路选成“系统页”时）。完整系统设置的入口一律不开。
 * 打开期间和设备页一样临时放行导航限制，回到本应用任一页面即恢复（R27、R29）。失败提示可重试。
 */
internal fun Context.openSystemPage(intent: Intent): Boolean {
    if (!PublicPageRules.safeSystemAction(intent.action)) {
        Toast.makeText(this, R.string.public_settings_open_failed, Toast.LENGTH_SHORT).show()
        return false
    }
    if (this !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val control = runCatching { SurfaceRuntime.get(this).systemControl }.getOrNull()
    control?.beginHandoff()
    val ok = try {
        startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
    if (!ok) {
        control?.endHandoff(HandoffKind.DEVICE_PAGE)
        Toast.makeText(this, R.string.public_settings_open_failed, Toast.LENGTH_SHORT).show()
    }
    return ok
}

// ---- 做不到的项目怎么显示（R26–R28）----

/** 当前页在管理中选的退路；教程预览和没有配置时为隐藏。 */
internal val LocalPageFallback = compositionLocalOf { UnavailablePolicy.HIDE }

/** 控件的显示方式：能做就正常显示，否则按这一页的退路。 */
@Composable
internal fun controlState(available: Boolean, system: Intent? = null, hasState: Boolean = true): ControlState =
    PublicPageRules.control(
        available = available,
        fallback = LocalPageFallback.current,
        systemPage = PublicPageRules.safeSystemAction(system?.action),
        hasState = hasState,
    )

/** 组里的一行：显示方式先算好，组才能知道最后一行是谁、整组是否为空。 */
internal class PolicyRow(
    val state: ControlState,
    val content: @Composable (state: ControlState, last: Boolean) -> Unit,
)

/** 只放显示出来的行；一行都没有时整组（连同标题）都不放，不显示“没有××”。 */
internal fun LazyListScope.policyGroup(key: String, title: String?, rows: List<PolicyRow>) {
    val shown = rows.filter { it.state != ControlState.HIDDEN }
    if (shown.isEmpty()) return
    item(key = key) {
        AgentSettingsGroup(title) {
            shown.forEachIndexed { index, row -> row.content(row.state, index == shown.lastIndex) }
        }
    }
}

/** 退到系统子页时的一行：标题、当前状态，点开系统页（教程预览不响应）。 */
@Composable
internal fun SystemEntry(title: String, subtitle: String?, system: Intent, last: Boolean) {
    val context = LocalContext.current
    val readOnly = LocalDeviceReadOnly.current
    AgentSettingsEntry(
        title = title,
        subtitle = subtitle,
        onClick = if (readOnly) null else ({ context.openSystemPage(Intent(system)) }),
        last = last,
    )
}

/** 开关行。 */
internal fun toggleRow(
    state: ControlState,
    title: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
    subtitle: String? = null,
    system: Intent? = null,
    busy: Boolean = false,
): PolicyRow = PolicyRow(state) { s, last ->
    if (s == ControlState.SYSTEM && system != null) {
        SystemEntry(title, subtitle ?: onOffLabel(checked), system, last)
    } else {
        DeviceToggle(title, checked, onToggle, subtitle, enabled = s == ControlState.ACTIVE && !busy, last = last)
    }
}

/** 滑条行；退到系统子页时显示成一行，副标题是当前值。 */
internal fun sliderRow(
    state: ControlState,
    title: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    onFinished: () -> Unit,
    valueText: String?,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    system: Intent? = null,
): PolicyRow = PolicyRow(state) { s, last ->
    if (s == ControlState.SYSTEM && system != null) {
        SystemEntry(title, valueText, system, last)
    } else {
        DeviceSlider(title, value, onValueChange, onFinished, valueText, valueRange, steps, enabled = s == ControlState.ACTIVE)
    }
}

/** 可点的一行（打开对话框等）；只读时只显示，退到系统子页时点开系统页。 */
internal fun entryRow(
    state: ControlState,
    title: String,
    subtitle: String? = null,
    onClick: () -> Unit,
    system: Intent? = null,
): PolicyRow = PolicyRow(state) { s, last ->
    when {
        s == ControlState.SYSTEM && system != null -> SystemEntry(title, subtitle, system, last)
        else -> AgentSettingsEntry(
            title = title,
            subtitle = subtitle,
            enabled = s == ControlState.ACTIVE,
            onClick = if (s == ControlState.ACTIVE && !LocalDeviceReadOnly.current) onClick else null,
            last = last,
        )
    }
}

/** 真实状态信息，始终显示；[system] 只在退路是系统页时让这一行可点。 */
internal fun infoRow(title: String, subtitle: String? = null, system: Intent? = null, state: ControlState = ControlState.READ_ONLY): PolicyRow =
    PolicyRow(if (state == ControlState.HIDDEN) ControlState.READ_ONLY else state) { s, last ->
        if (s == ControlState.SYSTEM && system != null) {
            SystemEntry(title, subtitle, system, last)
        } else {
            AgentSettingsEntry(title = title, subtitle = subtitle, last = last)
        }
    }

@Composable
internal fun onOffLabel(on: Boolean): String = stringResource(if (on) R.string.device_state_on else R.string.device_state_off)
