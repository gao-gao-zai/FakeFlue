package com.flue.launcher.surface.entry

import android.app.Activity
import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 教程打开的设置页关闭时回到教程任务（R20，2026-11-29 实机发现）。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class ReturnToTaskTest {

    @Test
    fun intentCarriesTheOpeningActivitysTask() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val intent = ReturnToTask.attach(Intent(), activity)
        // Robolectric 的任务号是 0（真机上恒为正数），所以这里直接看附带的值。
        assertEquals(activity.taskId, intent.getIntExtra(ReturnToTask.EXTRA, -1))
        assertEquals(42, ReturnToTask.read(Intent().putExtra(ReturnToTask.EXTRA, 42)))
    }

    @Test
    fun withoutAnActivityNothingIsAttached() {
        val intent = ReturnToTask.attach(Intent(), RuntimeEnvironment.getApplication())
        assertNull(ReturnToTask.read(intent))
    }

    @Test
    fun ordinaryOrInvalidIntentsDoNotReturnAnywhere() {
        assertNull(ReturnToTask.read(null))
        assertNull(ReturnToTask.read(Intent()))
        assertNull(ReturnToTask.read(Intent().putExtra(ReturnToTask.EXTRA, -1)))
        assertNull(ReturnToTask.read(Intent().putExtra(ReturnToTask.EXTRA, 0)))
    }

    @Test
    fun missingTaskIsIgnored() {
        assertFalse(ReturnToTask.bringToFront(RuntimeEnvironment.getApplication(), 987_654))
    }
}
