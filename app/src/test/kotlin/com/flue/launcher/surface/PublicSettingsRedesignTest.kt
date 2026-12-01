package com.flue.launcher.surface

import android.content.Context
import android.graphics.Bitmap
import android.provider.Settings
import androidx.compose.ui.graphics.asImageBitmap
import com.flue.launcher.data.model.AppInfo
import com.flue.launcher.data.model.AppListItemType
import com.flue.launcher.data.model.BUILTIN_SETTINGS_ENTRY_ACTIVITY
import com.flue.launcher.data.model.BUILTIN_SETTINGS_ENTRY_PACKAGE
import com.flue.launcher.surface.device.PublicAppsList
import com.flue.launcher.surface.mode.SurfaceStateStore
import com.flue.launcher.surface.publicsettings.ControlState
import com.flue.launcher.surface.publicsettings.KnownCapabilities
import com.flue.launcher.surface.publicsettings.PublicPageConfig
import com.flue.launcher.surface.publicsettings.PublicPageRules
import com.flue.launcher.surface.publicsettings.PublicSettingsItem
import com.flue.launcher.surface.publicsettings.PublicSettingsRouter
import com.flue.launcher.surface.publicsettings.UnavailablePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 伪装公开“设置”重新设计（2026-12-01 用户要求）：每页配置、做不到的项目、应用列表与公开菜单一致。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class PublicSettingsRedesignTest {

    private val own = "com.gaozai.surface"

    // ---- 做不到的项目 ----

    @Test
    fun availableControlsAlwaysWork() {
        UnavailablePolicy.entries.forEach {
            assertEquals(ControlState.ACTIVE, PublicPageRules.control(available = true, fallback = it, systemPage = false))
        }
    }

    @Test
    fun unavailableControlsFollowThePagesFallback() {
        assertEquals(ControlState.HIDDEN, PublicPageRules.control(false, UnavailablePolicy.HIDE, systemPage = true))
        assertEquals(ControlState.READ_ONLY, PublicPageRules.control(false, UnavailablePolicy.READ_ONLY, systemPage = true))
        assertEquals(ControlState.SYSTEM, PublicPageRules.control(false, UnavailablePolicy.SYSTEM, systemPage = true))
    }

    @Test
    fun fallbackDegradesToHiddenWhenThereIsNothingToShow() {
        // 没有系统子页时“系统页”等同于隐藏；没有状态可显示时“只读”也等同于隐藏（附近的网络、重启）。
        assertEquals(ControlState.HIDDEN, PublicPageRules.control(false, UnavailablePolicy.SYSTEM, systemPage = false))
        assertEquals(ControlState.HIDDEN, PublicPageRules.control(false, UnavailablePolicy.READ_ONLY, systemPage = true, hasState = false))
    }

    @Test
    fun fullSystemSettingsAreNeverAFallback() {
        PublicSettingsRouter.FULL_SETTINGS_ACTIONS.forEach { assertFalse(it, PublicPageRules.safeSystemAction(it)) }
        assertFalse(PublicPageRules.safeSystemAction(null))
        assertTrue(PublicPageRules.safeSystemAction(Settings.ACTION_WIFI_SETTINGS))
        assertTrue(PublicPageRules.safeSystemAction(Settings.ACTION_DATE_SETTINGS))
    }

    // ---- 每页配置 ----

    @Test
    fun aboutCanNeverBeHidden() {
        assertFalse(PublicPageRules.canHide(PublicSettingsItem.ABOUT))
        assertTrue(PublicPageRules.normalize(PublicSettingsItem.ABOUT, PublicPageConfig(visible = false)).visible)
        val shown = PublicPageRules.visibleItems(config = { PublicPageConfig(visible = false) }, hasContent = { _, _ -> false })
        assertEquals(listOf(PublicSettingsItem.ABOUT), shown)
    }

    @Test
    fun switchedOffAndEmptyPagesAreLeftOut() {
        val shown = PublicPageRules.visibleItems(
            config = { PublicPageConfig(visible = it != PublicSettingsItem.BATTERY) },
            hasContent = { item, _ -> item != PublicSettingsItem.NETWORK },
        )
        assertFalse(PublicSettingsItem.BATTERY in shown)
        assertFalse(PublicSettingsItem.NETWORK in shown)
        assertTrue(PublicSettingsItem.BLUETOOTH in shown)
        assertEquals(PublicSettingsItem.entries.filter { it in shown }, shown)
    }

    @Test
    fun pagesWithoutCapabilitiesAreEmptyOnlyWhenHidden() {
        val none = KnownCapabilities(root = false, writeSettings = false, bluetooth = false)
        assertFalse(PublicPageRules.hasContent(PublicSettingsItem.NETWORK, none, UnavailablePolicy.HIDE, canSetDnd = false))
        assertTrue(PublicPageRules.hasContent(PublicSettingsItem.NETWORK, none, UnavailablePolicy.READ_ONLY, canSetDnd = false))
        assertTrue(PublicPageRules.hasContent(PublicSettingsItem.NETWORK, none.copy(root = true), UnavailablePolicy.HIDE, canSetDnd = false))
        assertFalse(PublicPageRules.hasContent(PublicSettingsItem.DISPLAY, none, UnavailablePolicy.HIDE, canSetDnd = false))
        assertTrue(PublicPageRules.hasContent(PublicSettingsItem.SOUND, none, UnavailablePolicy.HIDE, canSetDnd = false))
        assertTrue(PublicPageRules.hasContent(PublicSettingsItem.APPS, none, UnavailablePolicy.HIDE, canSetDnd = false))
    }

    @Test
    fun pageConfigPersistsWithDefaults() {
        val context: Context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("public_page_test", Context.MODE_PRIVATE).apply { edit().clear().commit() }
        val store = SurfaceStateStore(prefs)
        assertTrue(store.publicPageVisible(PublicSettingsItem.NETWORK.name))
        assertNull(UnavailablePolicy.fromStored(store.publicPageFallback(PublicSettingsItem.NETWORK.name)))
        assertTrue(store.setPublicPageVisible(PublicSettingsItem.NETWORK.name, false))
        assertTrue(store.setPublicPageFallback(PublicSettingsItem.NETWORK.name, UnavailablePolicy.SYSTEM.name))
        assertFalse(store.publicPageVisible(PublicSettingsItem.NETWORK.name))
        assertEquals(UnavailablePolicy.SYSTEM, UnavailablePolicy.fromStored(store.publicPageFallback(PublicSettingsItem.NETWORK.name)))
        assertTrue(store.publicPageVisible(PublicSettingsItem.SOUND.name))
        assertNull(UnavailablePolicy.fromStored("garbage"))
    }

    // ---- 应用列表 ----

    private val icon by lazy { Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).asImageBitmap() }

    private fun app(label: String, pkg: String, activity: String, type: AppListItemType = AppListItemType.APP, settings: Boolean = false) =
        AppInfo(label, pkg, activity, icon, icon, isBuiltInSettingsEntry = settings, itemType = type)

    @Test
    fun appsListMatchesThePublicMenuIncludingBuiltIns() {
        val menu = listOf(
            app("音乐", "com.example.music", "com.example.music.Main"),
            app("闹钟", own, "com.flue.launcher.surface.tools.alarm.AlarmActivity"),
            app("设置", BUILTIN_SETTINGS_ENTRY_PACKAGE, BUILTIN_SETTINGS_ENTRY_ACTIVITY, settings = true),
            app("文件夹", "folder", "f1", type = AppListItemType.FOLDER),
            app("快捷方式", "com.example.music", "s1", type = AppListItemType.SHORTCUT),
            app("系统设置", "com.android.settings", "com.android.settings.Settings"),
            app("音乐", "com.example.music", "com.example.music.Main"),
        )
        val list = PublicAppsList.from(menu, own)
        assertEquals(setOf("音乐", "闹钟", "设置"), list.map { it.label }.toSet())
        assertEquals(3, list.size)
        assertTrue(list.first { it.label == "闹钟" }.builtIn)
        assertTrue(list.first { it.label == "设置" }.builtIn)
        assertFalse(list.first { it.label == "音乐" }.builtIn)
    }

    @Test
    fun appsListUsesPublicNamesAsGiven() {
        // 公开名称覆盖已经在公开菜单里套上了，设置里原样使用，不再读真实名称。
        val list = PublicAppsList.from(listOf(app("计算器 Pro", "com.example.calc", "com.example.calc.Main")), own)
        assertEquals("计算器 Pro", list.single().label)
    }
}
