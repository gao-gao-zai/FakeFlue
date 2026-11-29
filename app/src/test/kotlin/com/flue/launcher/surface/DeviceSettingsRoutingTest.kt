package com.flue.launcher.surface

import android.content.Context
import android.provider.Settings
import com.flue.launcher.surface.apps.PublicAppRules
import com.flue.launcher.surface.device.DeviceCommands
import com.flue.launcher.surface.device.DisguiseControls
import com.flue.launcher.surface.device.DisguiseRedirect
import com.flue.launcher.surface.device.PublicAppsList
import com.flue.launcher.surface.device.WifiSavedNetwork
import com.flue.launcher.surface.device.WifiScanResult
import com.flue.launcher.surface.device.WifiSecurity
import com.flue.launcher.surface.mode.SurfaceStateStore
import com.flue.launcher.surface.publicsettings.BuiltInPage
import com.flue.launcher.surface.publicsettings.DevicePage
import com.flue.launcher.surface.publicsettings.DeviceRouteChoice
import com.flue.launcher.surface.publicsettings.DeviceRouter
import com.flue.launcher.surface.publicsettings.KnownCapabilities
import com.flue.launcher.surface.publicsettings.PublicRoute
import com.flue.launcher.surface.publicsettings.PublicSettingsItem
import com.flue.launcher.surface.publicsettings.PublicSettingsRouter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 伪装模式不进完整系统设置：公开设置路由、控制中心替代、系统设置应用不能公开、Root 命令解析。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class DeviceSettingsRoutingTest {

    private val none = KnownCapabilities(root = false, writeSettings = false, bluetooth = false)
    private val root = KnownCapabilities(root = true, writeSettings = false, bluetooth = false)
    private val write = KnownCapabilities(root = false, writeSettings = true, bluetooth = true)

    @Test
    fun builtInNeedsOnlyKnownCapabilities() {
        assertFalse(DeviceRouter.builtInAvailable(DevicePage.NETWORK, write))
        assertTrue(DeviceRouter.builtInAvailable(DevicePage.NETWORK, root))
        assertTrue(DeviceRouter.builtInAvailable(DevicePage.BLUETOOTH, write))
        assertTrue(DeviceRouter.builtInAvailable(DevicePage.BLUETOOTH, root))
        assertFalse(DeviceRouter.builtInAvailable(DevicePage.BLUETOOTH, none))
        assertTrue(DeviceRouter.builtInAvailable(DevicePage.DISPLAY, write))
        assertTrue(DeviceRouter.builtInAvailable(DevicePage.DISPLAY, root))
        assertFalse(DeviceRouter.builtInAvailable(DevicePage.DISPLAY, none))
        // 音量调节只用公开 API。
        assertTrue(DeviceRouter.builtInAvailable(DevicePage.SOUND, none))
    }

    @Test
    fun devicePagesPreferBuiltInAndFallBackToSingleSystemPage() {
        assertEquals(PublicRoute.BuiltIn(BuiltInPage.NETWORK), PublicSettingsRouter.route(PublicSettingsItem.NETWORK, null, root))
        assertEquals(
            PublicRoute.System(listOf(Settings.ACTION_WIFI_SETTINGS)),
            PublicSettingsRouter.route(PublicSettingsItem.NETWORK, null, none),
        )
        assertEquals(
            PublicRoute.System(listOf(Settings.ACTION_WIFI_SETTINGS)),
            PublicSettingsRouter.route(PublicSettingsItem.NETWORK, DeviceRouteChoice.SYSTEM, root),
        )
        assertEquals(
            PublicRoute.System(listOf(Settings.ACTION_DISPLAY_SETTINGS)),
            PublicSettingsRouter.route(PublicSettingsItem.DISPLAY, DeviceRouteChoice.FFLUE, none),
        )
        assertEquals(PublicRoute.BuiltIn(BuiltInPage.SOUND), PublicSettingsRouter.route(PublicSettingsItem.SOUND, null, none))
        assertEquals(PublicRoute.About, PublicSettingsRouter.route(PublicSettingsItem.ABOUT, null, root))
    }

    @Test
    fun otherItemsAlwaysOpenBuiltInEvenWithoutCapabilities() {
        listOf(
            PublicSettingsItem.NOTIFICATIONS to BuiltInPage.NOTIFICATIONS,
            PublicSettingsItem.BATTERY to BuiltInPage.BATTERY,
            PublicSettingsItem.APPS to BuiltInPage.APPS,
            PublicSettingsItem.SECURITY to BuiltInPage.SECURITY,
            PublicSettingsItem.SYSTEM to BuiltInPage.SYSTEM,
        ).forEach { (item, page) ->
            assertEquals(PublicRoute.BuiltIn(page), PublicSettingsRouter.route(item, null, none))
            assertEquals(PublicRoute.BuiltIn(page), PublicSettingsRouter.route(item, DeviceRouteChoice.SYSTEM, root))
        }
    }

    @Test
    fun noPublicItemCanReachFullSystemSettings() {
        val full = PublicSettingsRouter.FULL_SETTINGS_ACTIONS
        assertTrue(Settings.ACTION_SETTINGS in full)
        assertTrue(Settings.ACTION_APPLICATION_SETTINGS in full)
        assertTrue(Settings.ACTION_SECURITY_SETTINGS in full)
        assertTrue(Settings.ACTION_WIRELESS_SETTINGS in full)
        PublicSettingsItem.entries.forEach { item ->
            item.systemActions.forEach { assertFalse("${item.name} -> $it", it in full) }
        }
    }

    @Test
    fun controlCenterRequestsNeverOpenFullSettingsOrPermissionPages() {
        assertEquals(DisguiseRedirect.PUBLIC_SETTINGS, DisguiseControls.redirectOf(Settings.ACTION_SETTINGS))
        assertEquals(DisguiseRedirect.NETWORK, DisguiseControls.redirectOf(Settings.ACTION_WIFI_SETTINGS))
        assertEquals(DisguiseRedirect.NETWORK, DisguiseControls.redirectOf(Settings.ACTION_WIRELESS_SETTINGS))
        assertEquals(DisguiseRedirect.NETWORK, DisguiseControls.redirectOf("android.settings.panel.action.INTERNET_CONNECTIVITY"))
        assertEquals(DisguiseRedirect.BLUETOOTH, DisguiseControls.redirectOf(Settings.ACTION_BLUETOOTH_SETTINGS))
        assertEquals(DisguiseRedirect.SOUND, DisguiseControls.redirectOf("android.settings.ZEN_MODE_SETTINGS"))
        assertEquals(DisguiseRedirect.SOUND, DisguiseControls.redirectOf(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
        listOf(
            Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS,
            Settings.ACTION_MANAGE_WRITE_SETTINGS,
            Settings.ACTION_ACCESSIBILITY_SETTINGS,
            Settings.ACTION_APPLICATION_SETTINGS,
            Settings.ACTION_SECURITY_SETTINGS,
            "android.settings.SOMETHING_NEW",
        ).forEach { assertEquals(it, DisguiseRedirect.NONE, DisguiseControls.redirectOf(it)) }
    }

    @Test
    fun systemSettingsAppCanNeverBePublic() {
        val whitelist = setOf("com.android.settings", "com.android.settings/.Settings", "com.example.music")
        assertFalse(PublicAppRules.isPublic("com.android.settings/.Settings", "com.android.settings", builtIn = false, whitelist = whitelist))
        assertTrue(PublicAppRules.isPublic("com.example.music/.Main", "com.example.music", builtIn = false, whitelist = whitelist))
        assertFalse(PublicAppRules.isPackagePublic("com.android.settings", whitelist, ownPackage = "com.gaozai.surface"))
        // 完整模式不限制。
        assertTrue(PublicAppRules.isPackagePublic("com.android.settings", null, ownPackage = "com.gaozai.surface"))
        assertEquals(
            listOf("com.example.music", "com.example.chat"),
            PublicAppsList.packagesOf(
                linkedSetOf("com.example.music/.Main", "com.android.settings", "com.gaozai.surface/.Tool", "com.example.chat", "com.example.music"),
                ownPackage = "com.gaozai.surface",
            ),
        )
    }

    @Test
    fun deviceRouteChoicePersistsPerPage() {
        val context: Context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("device_route_test", Context.MODE_PRIVATE).apply { edit().clear().commit() }
        val store = SurfaceStateStore(prefs)
        assertNull(DeviceRouteChoice.fromStored(store.deviceRoute(DevicePage.NETWORK.name)))
        assertTrue(store.setDeviceRoute(DevicePage.NETWORK.name, DeviceRouteChoice.SYSTEM.name))
        assertEquals(DeviceRouteChoice.SYSTEM, DeviceRouteChoice.fromStored(store.deviceRoute(DevicePage.NETWORK.name)))
        assertNull(DeviceRouteChoice.fromStored(store.deviceRoute(DevicePage.SOUND.name)))
        assertNull(DeviceRouteChoice.fromStored("garbage"))
    }

    @Test
    fun parsesWifiScanResults() {
        val text = """
                BSSID              Frequency      RSSI           Age(sec)     SSID                                 Flags
              e0:b6:68:36:34:71       2417        -50            320.490    贝贝佳-4G                            [WPA2-PSK-CCMP][RSN-PSK-CCMP][WPA-PSK-CCMP][ESS][WPS]
              38:37:8b:26:50:40       2472        -52            322.399    贝贝佳                               [WPA2-PSK-CCMP][RSN-PSK-CCMP][ESS][WPS]
              38:37:8b:26:50:45       2472        -53            322.303                                      [WPA2-PSK-CCMP][RSN-PSK-CCMP][ESS]
              e0:b6:68:36:34:72       5240        -64            321.772    贝贝佳-5G                            [WPA2-PSK-CCMP][RSN-PSK-CCMP][WPA-PSK-CCMP][ESS][WPS]
              aa:bb:cc:dd:ee:01       2412        -70            1.0        Cafe Free WiFi                       [ESS]
              aa:bb:cc:dd:ee:02       2412        -40            1.0        Cafe Free WiFi                       [ESS]
              aa:bb:cc:dd:ee:03       5180        -60            1.0        Home 6                               [RSN-SAE-CCMP][ESS]
              aa:bb:cc:dd:ee:04       5180        -80            1.0        Office                               [WPA2-EAP-CCMP][ESS]
        """.trimIndent()
        assertEquals(
            listOf(
                WifiScanResult("Cafe Free WiFi", -40, WifiSecurity.OPEN),
                WifiScanResult("贝贝佳-4G", -50, WifiSecurity.WPA2),
                WifiScanResult("贝贝佳", -52, WifiSecurity.WPA2),
                WifiScanResult("Home 6", -60, WifiSecurity.WPA3),
                WifiScanResult("贝贝佳-5G", -64, WifiSecurity.WPA2),
                WifiScanResult("Office", -80, WifiSecurity.UNSUPPORTED),
            ),
            DeviceCommands.parseScanResults(text),
        )
        assertTrue(DeviceCommands.parseScanResults("Wifi scanning is only available when wifi is enabled").isEmpty())
    }

    @Test
    fun parsesSavedNetworksAndStatus() {
        val text = """
            Network Id      SSID                         Security type
            0            157******76的Mate 30 5G           wpa2
            4            Hanming                          open
            12           贝贝佳-4G                           wpa2
        """.trimIndent()
        assertEquals(
            listOf(WifiSavedNetwork(0, "157******76的Mate 30 5G"), WifiSavedNetwork(4, "Hanming"), WifiSavedNetwork(12, "贝贝佳-4G")),
            DeviceCommands.parseSavedNetworks(text),
        )
        assertEquals("贝贝佳-4G", DeviceCommands.parseConnectedSsid("Wifi is enabled\nWifi is connected to \"贝贝佳-4G\"\nWifiInfo: ..."))
        assertNull(DeviceCommands.parseConnectedSsid("Wifi is enabled\nWifi is not connected"))
    }

    @Test
    fun commandsQuoteUserTextAndRejectUnsafeSettings() {
        assertEquals("cmd wifi connect-network 'Cafe Free WiFi' open", DeviceCommands.wifiConnect("Cafe Free WiFi", WifiSecurity.OPEN, null))
        assertEquals(
            "cmd wifi connect-network 'it'\\''s' wpa2 'p\$w; rm -rf /'",
            DeviceCommands.wifiConnect("it's", WifiSecurity.WPA2, "p\$w; rm -rf /"),
        )
        assertNull(DeviceCommands.wifiConnect("Home", WifiSecurity.WPA2, ""))
        assertNull(DeviceCommands.wifiConnect("Office", WifiSecurity.UNSUPPORTED, "x"))
        assertEquals("settings put system screen_brightness 120", DeviceCommands.putSetting("system", "screen_brightness", 120))
        assertThrows { DeviceCommands.putSetting("system", "x; reboot", 1) }
        assertThrows { DeviceCommands.putSetting("vendor", "auto_time", 1) }
        assertEquals("am force-stop 'com.example.music'", DeviceCommands.forceStop("com.example.music"))
    }

    private fun assertThrows(block: () -> Unit) {
        val thrown = runCatching(block).exceptionOrNull()
        assertTrue(thrown is IllegalArgumentException)
    }
}
