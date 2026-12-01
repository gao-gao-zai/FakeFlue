package com.flue.launcher.surface.publicsettings

/**
 * 伪装公开设置里本应用做不到的项目怎么显示（管理中按页选择，R26–R28）。
 *
 * 只管控件（开关、滑条、可点的操作）；电量、锁屏状态、当前时间这类真实状态信息始终显示。
 */
enum class UnavailablePolicy {
    /** 不显示这一项（默认）。普通手表上很少有点不动的开关。 */
    HIDE,

    /** 显示真实状态，控件不可操作。 */
    READ_ONLY,

    /** 显示成一行，点开对应的单个系统子页（打开期间临时放行导航限制）。没有安全的系统子页时等同于隐藏。 */
    SYSTEM,
    ;

    companion object {
        fun fromStored(raw: String?): UnavailablePolicy? = entries.firstOrNull { it.name == raw }
    }
}

/** 一个公开设置页的管理选项。 */
data class PublicPageConfig(
    val visible: Boolean = true,
    val fallback: UnavailablePolicy = UnavailablePolicy.HIDE,
)

/** 一个控件最终怎么显示。 */
enum class ControlState { ACTIVE, READ_ONLY, SYSTEM, HIDDEN }

/** 公开设置页的显示规则，纯逻辑，便于测试。 */
object PublicPageRules {

    /** 关于页里有进入管理的隐藏入口，不能关掉。 */
    fun canHide(item: PublicSettingsItem): Boolean = item != PublicSettingsItem.ABOUT

    /** 只有内置页有“做不到的项目”。 */
    fun hasFallback(item: PublicSettingsItem): Boolean = item.builtIn != null

    fun normalize(item: PublicSettingsItem, config: PublicPageConfig): PublicPageConfig =
        if (canHide(item)) config else config.copy(visible = true)

    /**
     * 控件的显示方式。
     *
     * @param available 本应用现在能不能做这件事（只看已知能力，不探测）。
     * @param systemPage 有没有可以打开的单个系统子页（已排除完整系统设置入口）。
     * @param hasState 不可操作时还有没有真实状态可显示（附近的网络、重启这类没有）。
     */
    fun control(
        available: Boolean,
        fallback: UnavailablePolicy,
        systemPage: Boolean,
        hasState: Boolean = true,
    ): ControlState = when {
        available -> ControlState.ACTIVE
        fallback == UnavailablePolicy.SYSTEM && systemPage -> ControlState.SYSTEM
        fallback == UnavailablePolicy.READ_ONLY && hasState -> ControlState.READ_ONLY
        else -> ControlState.HIDDEN
    }

    /** 系统子页能不能作为退路：完整系统设置的入口永远不行。 */
    fun safeSystemAction(action: String?): Boolean =
        !action.isNullOrBlank() && action !in PublicSettingsRouter.FULL_SETTINGS_ACTIONS

    /**
     * 这一页在当前能力和选项下还有没有内容。没有内容的页不出现在列表里，避免点进去是空页。
     * 声音（音量）、通知以外的信息页、电池、应用、安全、系统、关于总有真实信息可显示。
     */
    fun hasContent(item: PublicSettingsItem, caps: KnownCapabilities, fallback: UnavailablePolicy, canSetDnd: Boolean): Boolean {
        if (fallback != UnavailablePolicy.HIDE) return true
        return when (item) {
            PublicSettingsItem.NETWORK -> caps.root
            PublicSettingsItem.BLUETOOTH -> caps.bluetooth || caps.root
            PublicSettingsItem.DISPLAY -> caps.writeSettings || caps.root
            PublicSettingsItem.NOTIFICATIONS -> canSetDnd
            else -> true
        }
    }

    /** 列表里显示哪些页，按固定顺序。 */
    fun visibleItems(
        config: (PublicSettingsItem) -> PublicPageConfig,
        hasContent: (PublicSettingsItem, PublicPageConfig) -> Boolean,
    ): List<PublicSettingsItem> = PublicSettingsItem.entries.filter { item ->
        val c = normalize(item, config(item))
        c.visible && (!canHide(item) || hasContent(item, c))
    }
}
