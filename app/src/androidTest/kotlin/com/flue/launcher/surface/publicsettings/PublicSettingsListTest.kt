package com.flue.launcher.surface.publicsettings

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.flue.launcher.surface.SurfaceRuntime
import com.flue.launcher.ui.theme.WatchLauncherTheme
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 伪装公开“设置”：管理中关掉的页不出现在列表里，关于页始终在（2026-12-01 重新设计）。 */
@RunWith(AndroidJUnit4::class)
class PublicSettingsListTest {
    @get:Rule
    val compose = createComposeRule()

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val store get() = SurfaceRuntime.get(context).stateStore

    @After
    fun restore() {
        store.setPublicPageVisible(PublicSettingsItem.BATTERY.name, true)
    }

    @Test
    fun switchedOffPageIsNotListedButAboutAlwaysIs() {
        store.setPublicPageVisible(PublicSettingsItem.BATTERY.name, false)
        compose.setContent {
            WatchLauncherTheme { PublicSettingsListPage(onBack = {}, onOpenAbout = {}) }
        }
        compose.onNodeWithText(context.getString(PublicSettingsItem.BATTERY.labelRes)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(PublicSettingsItem.ABOUT.labelRes)).assertExists()
        compose.onNodeWithText(context.getString(PublicSettingsItem.APPS.labelRes)).assertExists()
    }
}
