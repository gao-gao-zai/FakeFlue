package com.flue.launcher.surface.device

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.flue.launcher.i18n.FlueComponentActivity
import com.flue.launcher.surface.publicsettings.BuiltInPage
import com.flue.launcher.surface.publicsettings.PublicSettingsItem
import com.flue.launcher.surface.publicsettings.PublicSettingsNavigator
import com.flue.launcher.ui.theme.ProvideGlobalUiScale
import com.flue.launcher.ui.theme.WatchLauncherTheme
import com.flue.launcher.viewmodel.LauncherViewModel

/** 按页面显示内置设置页。教程预览直接调用这里（外面包一层 [LocalDeviceReadOnly]）。 */
@Composable
internal fun BuiltInPageContent(page: BuiltInPage, onBack: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val item = remember(page) { PublicSettingsItem.entries.first { it.builtIn == page } }
    val fallback = remember(item) { PublicSettingsNavigator.config(context, item).fallback }
    CompositionLocalProvider(LocalPageFallback provides fallback) { PageBody(page, onBack) }
}

@Composable
private fun PageBody(page: BuiltInPage, onBack: () -> Unit) {
    when (page) {
        BuiltInPage.NETWORK -> NetworkPage(onBack)
        BuiltInPage.BLUETOOTH -> BluetoothPage(onBack)
        BuiltInPage.DISPLAY -> DisplayPage(onBack)
        BuiltInPage.SOUND -> SoundPage(onBack)
        BuiltInPage.NOTIFICATIONS -> NotificationsPage(onBack)
        BuiltInPage.BATTERY -> BatteryPage(onBack)
        BuiltInPage.APPS -> AppsPage(onBack)
        BuiltInPage.SECURITY -> SecurityPage(onBack)
        BuiltInPage.SYSTEM -> SystemPage(onBack)
    }
}

/**
 * 公开设置和控制中心打开的 FFlue 内置设置页（R26、R27）。不导出，只由本应用启动；返回即关闭。
 */
class DeviceSettingsActivity : FlueComponentActivity() {

    private val vm: LauncherViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = BuiltInPage.entries.firstOrNull { it.name == intent.getStringExtra(EXTRA_PAGE) }
        if (page == null) {
            finish()
            return
        }
        setContent {
            val themeMode by vm.themeMode.collectAsStateWithLifecycle()
            val uiStyle by vm.uiStyle.collectAsStateWithLifecycle()
            val globalUiScalePercent by vm.globalUiScalePercent.collectAsStateWithLifecycle()
            val screenShape by vm.screenShapeOverride.collectAsStateWithLifecycle()
            WatchLauncherTheme(themeMode = themeMode, uiStyle = uiStyle, screenShape = screenShape) {
                ProvideGlobalUiScale(globalUiScalePercent) {
                    BuiltInPageContent(page, onBack = ::finish)
                }
            }
        }
    }

    companion object {
        private const val EXTRA_PAGE = "com.flue.launcher.surface.device.PAGE"

        fun intent(context: Context, page: BuiltInPage): Intent =
            Intent(context, DeviceSettingsActivity::class.java).putExtra(EXTRA_PAGE, page.name).apply {
                if (context !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
    }
}
