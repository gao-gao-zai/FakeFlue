package com.flue.launcher.surface.publicsettings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalViewConfiguration
import com.flue.launcher.surface.secret.BackDragResult
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flue.launcher.R
import com.flue.launcher.surface.ui.FfluePageScaffold
import com.flue.launcher.surface.ui.rememberResumeTick
import com.flue.launcher.ui.settings.agent.AgentSettingsEntry
import com.flue.launcher.ui.settings.agent.AgentSettingsGroup
import com.flue.launcher.ui.style.FlueButton
import com.flue.launcher.ui.theme.LauncherTheme
import com.flue.launcher.ui.style.FlueOutlinedButton
import com.flue.launcher.ui.style.FlueTextField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 依次尝试打开系统设置页（R27）：不先查询系统状态或探测权限，直接启动，失败再试下一个。
 * 全部失败返回 false，由页面提示可重试；不改变模式或任何资格。
 */
internal fun Context.openSystemSettings(actions: List<String>): Boolean {
    for (action in actions) {
        val intent = Intent(action)
        if (this !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            startActivity(intent)
            return true
        } catch (_: ActivityNotFoundException) {
        } catch (_: SecurityException) {
        }
    }
    return false
}

/**
 * 伪装公开的“设置”（R26）。
 *
 * @param onOpenItem 教程预览接管点击，只打开内部只读页（R27）；为 null 时按路由打开内置页或系统子页。
 */
@Composable
internal fun PublicSettingsListPage(
    onBack: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenItem: ((PublicSettingsItem) -> Unit)? = null,
) {
    val context = LocalContext.current
    fun open(item: PublicSettingsItem) {
        when {
            item == PublicSettingsItem.ABOUT -> onOpenAbout()
            onOpenItem != null -> onOpenItem(item)
            else -> PublicSettingsNavigator.open(context, item)
        }
    }
    val resume = rememberResumeTick()
    val items = remember(resume) { PublicSettingsNavigator.visibleItems(context) }
    val status = remember(resume) { PublicSettingsStatus.read(context) }
    FfluePageScaffold(
        stateKey = "public_settings",
        title = stringResource(R.string.public_settings_title),
        onBack = onBack,
    ) {
        item(key = "public_settings_items") {
            AgentSettingsGroup {
                items.forEachIndexed { index, item ->
                    AgentSettingsEntry(
                        title = stringResource(item.labelRes),
                        subtitle = status.line(context, item),
                        leading = {
                            Icon(
                                imageVector = item.icon(),
                                contentDescription = null,
                                tint = LauncherTheme.style.accentColor,
                                modifier = Modifier.size(24.dp),
                            )
                        },
                        onClick = { open(item) },
                        last = index == items.lastIndex,
                    )
                }
            }
        }
    }
}

/**
 * 关于（R26）：系统、设备、存储、内存、电池五组真实信息，按覆盖显示。
 *
 * @param onBuildNumberTap 点系统版本号时调用（公开页用来接 R17 重置计数）。显示覆盖不改变这一项的身份。
 * @param onBackAreaDrag 返回区域按住 2 秒后拖动的结果（R15、R17）；null 时返回按钮是普通按钮。
 * @param resetCounting R17 重置计数进行中：整页只有系统版本号和返回按钮能点，滑动全部吞掉
 *   （不滚动、不右滑返回、不清零计数），返回按钮只当普通按钮。页面被“锁住”本身就是起手成功的提示。
 * @param extra 额外条目（完整设置在这里放“关于 FFlue”）。
 */
@Composable
internal fun DeviceAboutPage(
    onBack: () -> Unit,
    onBuildNumberTap: (() -> Unit)? = null,
    onBackAreaDrag: ((BackDragResult) -> Unit)? = null,
    resetCounting: Boolean = false,
    extra: (LazyListScope.() -> Unit)? = null,
) {
    val context = LocalContext.current
    val resumeTick = rememberResumeTick()
    val real by produceState<Map<AboutField, String?>>(emptyMap(), resumeTick) {
        value = withContext(Dispatchers.IO) { DeviceInfoReader.read(context) }
    }
    val overrides = remember(resumeTick) { AboutOverrides.read(context) }
    val unknown = stringResource(R.string.about_unknown)
    Box(Modifier.fillMaxSize().swallowSwipes(resetCounting)) {
    FfluePageScaffold(
        stateKey = "device_about",
        title = stringResource(R.string.public_settings_about),
        onBack = onBack,
        swipeBackEnabled = !resetCounting,
        onBackAreaDrag = if (resetCounting) null else onBackAreaDrag,
    ) {
        AboutGroup.entries.forEach { group ->
            item(key = "about_${group.name}") {
                AgentSettingsGroup(stringResource(group.titleRes)) {
                    val fields = AboutField.entries.filter { it.group == group }
                    fields.forEachIndexed { index, field ->
                        AgentSettingsEntry(
                            title = stringResource(field.labelRes),
                            subtitle = AboutFormat.display(real[field], overrides[field]) ?: unknown,
                            onClick = if (field == AboutField.BUILD_NUMBER) onBuildNumberTap else null,
                            last = index == fields.lastIndex,
                        )
                    }
                }
            }
        }
        extra?.invoke(this)
    }
    }
}

/**
 * [enabled] 时吞掉页面上的滑动（R17 重置计数中）：一旦移动超过触摸容差，这一手势的所有事件都在
 * Initial 阶段消费掉，列表不滚动、右滑返回不触发、按钮也不会当成点击。没超过容差的点击照常交给按钮。
 */
internal fun Modifier.swallowSwipes(enabled: Boolean): Modifier = if (!enabled) this else composed {
    val touchSlop = LocalViewConfiguration.current.touchSlop
    pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var swiping = false
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!swiping && (change.position - down.position).getDistance() > touchSlop) swiping = true
                if (swiping) event.changes.forEach { it.consume() }
                if (!change.pressed) break
            }
        }
    }
}

/** 完整设置里的关于页显示覆盖（R26）。逐项填写，留空恢复真实值；只有保存才写入。 */
@Composable
internal fun AboutOverridesPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val real by produceState<Map<AboutField, String?>>(emptyMap()) {
        value = withContext(Dispatchers.IO) { DeviceInfoReader.read(context) }
    }
    var draft by remember { mutableStateOf(AboutOverrides.read(context)) }
    val unknown = stringResource(R.string.about_unknown)
    FfluePageScaffold(
        stateKey = "about_overrides",
        title = stringResource(R.string.about_overrides_title),
        subtitle = stringResource(R.string.about_overrides_subtitle),
        onBack = onBack,
        bottomBar = {
            FlueOutlinedButton(onClick = onBack, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.display_cancel), fontSize = 13.sp)
            }
            FlueButton(
                onClick = {
                    if (AboutOverrides.save(context, draft)) {
                        onBack()
                    } else {
                        Toast.makeText(context, R.string.display_save_failed, Toast.LENGTH_SHORT).show()
                    }
                },
                modifier = Modifier.weight(1f),
            ) { Text(stringResource(R.string.display_save), fontSize = 13.sp) }
        },
    ) {
        AboutGroup.entries.forEach { group ->
            item(key = "override_${group.name}") {
                AgentSettingsGroup(stringResource(group.titleRes)) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        AboutField.entries.filter { it.group == group }.forEach { field ->
                            FlueTextField(
                                value = draft[field].orEmpty(),
                                onValueChange = { text -> draft = draft + (field to text) },
                                modifier = Modifier.fillMaxWidth(),
                                label = stringResource(field.labelRes),
                                placeholder = real[field] ?: unknown,
                            )
                        }
                    }
                }
            }
        }
    }
}

