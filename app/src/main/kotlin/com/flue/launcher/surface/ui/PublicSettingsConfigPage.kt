package com.flue.launcher.surface.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flue.launcher.R
import com.flue.launcher.surface.publicsettings.DeviceRouteChoice
import com.flue.launcher.surface.publicsettings.PublicPageRules
import com.flue.launcher.surface.publicsettings.PublicSettingsItem
import com.flue.launcher.surface.publicsettings.PublicSettingsNavigator
import com.flue.launcher.surface.publicsettings.UnavailablePolicy
import com.flue.launcher.ui.settings.agent.AgentSettingsEntry
import com.flue.launcher.ui.settings.agent.AgentSettingsGroup
import com.flue.launcher.ui.style.FlueAlertDialog
import com.flue.launcher.ui.style.FlueSwitchIndicator
import com.flue.launcher.ui.theme.LauncherTheme

internal fun UnavailablePolicy.labelRes(): Int = when (this) {
    UnavailablePolicy.HIDE -> R.string.public_page_fallback_hide
    UnavailablePolicy.READ_ONLY -> R.string.public_page_fallback_read_only
    UnavailablePolicy.SYSTEM -> R.string.public_page_fallback_system
}

/**
 * 管理中的“公开设置页面”（R26–R28）：每页是否在伪装“设置”中显示、设备页用哪种页面、
 * 本应用做不到的项目怎么显示。关于页始终显示（隐藏入口在里面）。
 */
@Composable
internal fun PublicPagesConfigGroup(resumeTick: Int) {
    val context = LocalContext.current
    var revision by remember { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf<PublicSettingsItem?>(null) }
    val hiddenLabel = stringResource(R.string.public_page_config_hidden)
    val alwaysLabel = stringResource(R.string.public_page_config_always)
    AgentSettingsGroup(stringResource(R.string.public_page_config_group)) {
        val items = PublicSettingsItem.entries
        items.forEachIndexed { index, item ->
            val config = remember(revision, resumeTick) { PublicSettingsNavigator.config(context, item) }
            val route = remember(revision, resumeTick) { item.devicePage?.let { PublicSettingsNavigator.choice(context, it) } }
            val subtitle = when {
                !PublicPageRules.canHide(item) -> alwaysLabel
                !config.visible -> hiddenLabel
                route == DeviceRouteChoice.SYSTEM -> stringResource(R.string.device_route_system)
                else -> stringResource(config.fallback.labelRes())
            }
            AgentSettingsEntry(
                title = stringResource(item.labelRes),
                subtitle = subtitle,
                onClick = if (PublicPageRules.canHide(item)) ({ editing = item }) else null,
                last = index == items.lastIndex,
            )
        }
    }
    editing?.let { item ->
        PublicPageDialog(item, revision, onChanged = { revision++ }, onDismiss = { editing = null })
    }
}

/** 一页的选项对话框。 */
@Composable
private fun PublicPageDialog(item: PublicSettingsItem, revision: Int, onChanged: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val config = remember(revision) { PublicSettingsNavigator.config(context, item) }
    val page = item.devicePage
    val route = remember(revision) { page?.let { PublicSettingsNavigator.choice(context, it) } }
    val useSystem = route == DeviceRouteChoice.SYSTEM
    FlueAlertDialog(
        onDismissRequest = onDismiss,
        title = stringResource(item.labelRes),
        confirmText = stringResource(R.string.device_close),
        onConfirm = onDismiss,
    ) {
        AgentSettingsEntry(
            title = stringResource(R.string.public_page_visible),
            onClick = {
                PublicSettingsNavigator.setVisible(context, item, !config.visible)
                onChanged()
            },
            trailing = { FlueSwitchIndicator(checked = config.visible) },
        )
        if (page != null) {
            AgentSettingsEntry(
                title = stringResource(R.string.public_page_open_with),
                subtitle = stringResource(if (useSystem) R.string.device_route_system else R.string.device_route_fflue),
                onClick = {
                    PublicSettingsNavigator.setChoice(context, page, if (useSystem) DeviceRouteChoice.FFLUE else DeviceRouteChoice.SYSTEM)
                    onChanged()
                },
            )
        }
        if (PublicPageRules.hasFallback(item) && !useSystem) {
            Text(
                text = stringResource(R.string.public_page_fallback),
                color = LauncherTheme.style.secondaryTextColor,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
            )
            val policies = UnavailablePolicy.entries
            policies.forEachIndexed { index, policy ->
                AgentSettingsEntry(
                    title = stringResource(policy.labelRes()),
                    onClick = {
                        PublicSettingsNavigator.setFallback(context, item, policy)
                        onChanged()
                    },
                    trailing = { FlueSwitchIndicator(checked = config.fallback == policy) },
                    last = index == policies.lastIndex,
                )
            }
        }
        if (useSystem || (PublicPageRules.hasFallback(item) && config.fallback == UnavailablePolicy.SYSTEM)) {
            Text(
                text = stringResource(R.string.public_page_system_warning),
                color = LauncherTheme.style.secondaryTextColor,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
            )
        }
    }
}
