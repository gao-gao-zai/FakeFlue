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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flue.launcher.R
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

/** 打开一个必要的单个系统页；失败提示可重试。 */
internal fun Context.openSystemPage(intent: Intent): Boolean {
    if (this !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val ok = try {
        startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
    if (!ok) Toast.makeText(this, R.string.public_settings_open_failed, Toast.LENGTH_SHORT).show()
    return ok
}
