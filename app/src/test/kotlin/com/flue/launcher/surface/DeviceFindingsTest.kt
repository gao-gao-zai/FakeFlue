package com.flue.launcher.surface

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import com.flue.launcher.SettingsActivity
import com.flue.launcher.surface.setup.DisguiseSetupActivity
import com.flue.launcher.surface.system.RecentsDetection
import com.flue.launcher.surface.tutorial.TutorialActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 2026-11-29 实机发现的两个问题：教程被设置页清掉（R20）、伪装中多任务页没被拦（R29）。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class DeviceFindingsTest {

    private val context: Context get() = RuntimeEnvironment.getApplication()

    private fun affinity(cls: Class<*>): String? =
        context.packageManager.getActivityInfo(ComponentName(context, cls), 0).taskAffinity

    @Test
    fun setupAndTutorialLiveInTheirOwnTaskApartFromSettings() {
        val setup = affinity(DisguiseSetupActivity::class.java)
        assertEquals(setup, affinity(TutorialActivity::class.java))
        assertNotEquals(affinity(SettingsActivity::class.java), setup)
    }

    @Test
    fun setupAndTutorialIntentsAlwaysStartANewTask() {
        listOf(DisguiseSetupActivity.intent(context), TutorialActivity.intent(context)).forEach { intent ->
            assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        }
    }

    private val quickstep = ComponentName("com.android.launcher3", "com.android.quickstep.RecentsActivity")
    private val launcher = ComponentName("com.gaozai.surface", "com.flue.launcher.LauncherActivity")

    @Test
    fun recentsIsRecognisedByActivityTypeOrConfiguredComponent() {
        assertTrue(RecentsDetection.isRecents(RecentsDetection.ACTIVITY_TYPE_RECENTS, null, null))
        assertTrue(RecentsDetection.isRecents(1, quickstep, quickstep))
        assertTrue(RecentsDetection.isRecents(null, quickstep, null))
        // 实机：多任务页显示在 Quickstep 的桌面 Activity 里，类型是 HOME。
        assertTrue(RecentsDetection.isRecents(2, ComponentName("com.android.launcher3", "com.dot.launcher.CustomLauncher"), quickstep))
    }

    @Test
    fun ordinaryTasksAreNotRecents() {
        // 2 = ACTIVITY_TYPE_HOME，1 = 普通应用。
        assertFalse(RecentsDetection.isRecents(2, launcher, quickstep))
        assertFalse(RecentsDetection.isRecents(1, ComponentName("com.android.settings", "com.android.settings.SubSettings"), quickstep))
        assertFalse(RecentsDetection.isRecents(null, null, quickstep))
        // 系统明确告诉了类型时，不再靠类名猜。
        assertFalse(RecentsDetection.isRecents(1, ComponentName("com.example", "com.example.RecentsActivity"), quickstep))
    }
}
