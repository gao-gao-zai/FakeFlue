package com.flue.launcher.surface.onboarding

import android.os.Looper
import com.flue.launcher.surface.SurfaceRuntime
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** 首次使用时欢迎页不能用返回关闭；从设置重新运行时可以（2026-11-29 实机反馈）。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class OnboardingWelcomeBackTest {

    private val state get() = SurfaceRuntime.get(RuntimeEnvironment.getApplication()).stateStore

    @After
    fun reset() {
        state.welcomeCompleted = false
    }

    private fun pressBackOnWelcome(): Boolean {
        val controller = Robolectric.buildActivity(SurfaceOnboardingActivity::class.java).setup().visible()
        shadowOf(Looper.getMainLooper()).idle()
        val activity = controller.get()
        activity.onBackPressedDispatcher.onBackPressed()
        shadowOf(Looper.getMainLooper()).idle()
        return activity.isFinishing
    }

    @Test
    fun firstRunWelcomeIgnoresBack() {
        state.welcomeCompleted = false
        assertFalse(pressBackOnWelcome())
    }

    @Test
    fun rerunFromSettingsCanBeLeftWithBack() {
        state.welcomeCompleted = true
        assertTrue(pressBackOnWelcome())
    }

    @Test
    fun rule() {
        assertFalse(OnboardingRules.welcomeClosable(welcomeCompleted = false))
        assertTrue(OnboardingRules.welcomeClosable(welcomeCompleted = true))
    }
}
