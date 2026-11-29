package com.flue.launcher.surface.device

/** Wi-Fi 安全类型，对应 `cmd wifi connect-network` 的参数。[UNSUPPORTED] 是企业网络、WEP 等本页不能连接的类型。 */
enum class WifiSecurity(val arg: String?) {
    OPEN("open"),
    OWE("owe"),
    WPA2("wpa2"),
    WPA3("wpa3"),
    UNSUPPORTED(null),
    ;

    val needsPassword: Boolean get() = this == WPA2 || this == WPA3
}

data class WifiScanResult(val ssid: String, val rssi: Int, val security: WifiSecurity)

data class WifiSavedNetwork(val id: Int, val ssid: String)

/**
 * Root 下的设备命令与输出解析（Android 11 的 `cmd wifi`、`svc`、`settings` 等）。
 * 这里只拼命令、解析文本，不执行；执行由 [RootShell] 负责。
 */
object DeviceCommands {

    fun wifiEnabled(on: Boolean) = "cmd wifi set-wifi-enabled ${if (on) "enabled" else "disabled"}"
    const val WIFI_STATUS = "cmd wifi status"
    const val WIFI_START_SCAN = "cmd wifi start-scan"
    const val WIFI_SCAN_RESULTS = "cmd wifi list-scan-results"
    const val WIFI_LIST_NETWORKS = "cmd wifi list-networks"
    fun wifiForget(id: Int) = "cmd wifi forget-network $id"

    /** 返回 null 表示这种安全类型不能连接，或需要密码却没有给。 */
    fun wifiConnect(ssid: String, security: WifiSecurity, password: String?): String? {
        val arg = security.arg ?: return null
        if (security.needsPassword && password.isNullOrEmpty()) return null
        val base = "cmd wifi connect-network ${RootShell.quote(ssid)} $arg"
        return if (security.needsPassword) "$base ${RootShell.quote(password!!)}" else base
    }

    fun mobileData(on: Boolean) = "svc data ${if (on) "enable" else "disable"}"
    fun airplane(on: Boolean) = "cmd connectivity airplane-mode ${if (on) "enable" else "disable"}"
    fun bluetooth(on: Boolean) = "svc bluetooth ${if (on) "enable" else "disable"}"
    fun dnd(on: Boolean) = "cmd notification set_dnd ${if (on) "priority" else "off"}"
    fun batterySaver(on: Boolean) = "cmd power set-mode ${if (on) 1 else 0}"
    fun forceStop(packageName: String) = "am force-stop ${RootShell.quote(packageName)}"
    const val REBOOT = "svc power reboot"
    const val SHUTDOWN = "svc power shutdown"
    const val POWER_MENU = "input keyevent --longpress 26"
    const val SLEEP = "input keyevent 223"

    /** `settings put` 只接受固定的命名空间和键名，值只允许整数，避免拼出任意命令。 */
    fun putSetting(namespace: String, key: String, value: Int): String {
        require(namespace in setOf("system", "global", "secure"))
        require(key.matches(Regex("[a-z0-9_]+")))
        return "settings put $namespace $key $value"
    }

    /** `cmd wifi status` 里当前连接的网络名；没有连接返回 null。 */
    fun parseConnectedSsid(status: String): String? =
        Regex("""Wifi is connected to "(.*)"""").find(status)?.groupValues?.get(1)?.takeIf { it.isNotEmpty() }

    /**
     * `cmd wifi list-scan-results`：BSSID、频率、RSSI、时长、SSID、标记。SSID 可能含空格或为空（隐藏网络，略过）。
     * 同名网络只留信号最强的一条，按信号从强到弱排。
     */
    fun parseScanResults(text: String): List<WifiScanResult> {
        val row = Regex("""^\s*([0-9a-fA-F]{2}(?::[0-9a-fA-F]{2}){5})\s+\d+\s+(-?\d+)\s+[\d.]+\s+(.*?)\s*((?:\[[^\]]*\])*)\s*$""")
        return text.lineSequence()
            .mapNotNull { line -> row.find(line) }
            .mapNotNull { m ->
                val ssid = m.groupValues[3].trim()
                if (ssid.isEmpty()) return@mapNotNull null
                WifiScanResult(ssid, m.groupValues[2].toInt(), securityOf(m.groupValues[4]))
            }
            .groupBy { it.ssid }
            .map { (_, same) -> same.maxBy { it.rssi } }
            .sortedByDescending { it.rssi }
    }

    /** `cmd wifi list-networks`：编号、SSID、安全类型。 */
    fun parseSavedNetworks(text: String): List<WifiSavedNetwork> {
        val row = Regex("""^\s*(\d+)\s+(.*?)\s+(\S+)\s*$""")
        return text.lineSequence()
            .mapNotNull { row.find(it) }
            .map { WifiSavedNetwork(it.groupValues[1].toInt(), it.groupValues[2].trim()) }
            .filter { it.ssid.isNotEmpty() }
            .toList()
    }

    fun securityOf(flags: String): WifiSecurity = when {
        flags.contains("EAP") -> WifiSecurity.UNSUPPORTED
        flags.contains("SAE") -> WifiSecurity.WPA3
        flags.contains("PSK") -> WifiSecurity.WPA2
        flags.contains("OWE") -> WifiSecurity.OWE
        flags.contains("WEP") -> WifiSecurity.UNSUPPORTED
        else -> WifiSecurity.OPEN
    }

    /** 0–4 格信号。 */
    fun signalLevel(rssi: Int): Int = when {
        rssi >= -55 -> 4
        rssi >= -67 -> 3
        rssi >= -78 -> 2
        rssi >= -89 -> 1
        else -> 0
    }
}
