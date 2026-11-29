package com.flue.launcher.surface.onboarding

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 首次使用时欢迎页不能用返回关闭；从设置重新运行时可以（2026-11-29 实机反馈）。
 *
 * 不在 Robolectric 里启动整个引导页：页面的 LauncherViewModel 会在后台加载应用列表，
 * 测试结束后这段加载还在跑，会和下一个测试类的应用初始化互相等锁而卡死。
 * 页面行为已在实机上验证（返回键、右滑、左上角均无效）。
 */
class OnboardingWelcomeBackTest {

    @Test
    fun firstRunWelcomeCannotBeClosed() {
        assertFalse(OnboardingRules.welcomeClosable(welcomeCompleted = false))
    }

    @Test
    fun rerunFromSettingsCanBeClosed() {
        assertTrue(OnboardingRules.welcomeClosable(welcomeCompleted = true))
    }
}
