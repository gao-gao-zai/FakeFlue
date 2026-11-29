package com.flue.launcher.surface.entry

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Build

/**
 * 从某个任务打开 singleTask 页面（教程第 2 关打开完整设置页，R20），关闭时回到原来的任务。
 *
 * singleTask 的设置页会被系统放进同亲和性的已有任务里，例如首次使用引导所在的任务；
 * 返回时就落在那个任务里（引导的“选择桌面模式”），教程被埋在后台再也回不去
 * （2026-11-29 实机发现）。所以打开时带上原任务号，关闭时明确把它调回前台。
 */
object ReturnToTask {
    const val EXTRA = "com.flue.launcher.extra.RETURN_TO_TASK"

    /** 给 [intent] 带上 [from] 所在的任务号；拿不到 Activity 时原样返回。 */
    fun attach(intent: Intent, from: Context): Intent {
        val activity = from.findActivity() ?: return intent
        return intent.putExtra(EXTRA, activity.taskId)
    }

    /** 读出要回去的任务号；没有或无效时为 null。 */
    fun read(intent: Intent?): Int? =
        intent?.getIntExtra(EXTRA, INVALID)?.takeIf { it != INVALID && it > 0 }

    /**
     * 把本应用的 [taskId] 调回前台。任务已经不在（教程已结束）时什么都不做。
     * 只操作本应用自己的任务，不需要额外权限。
     */
    fun bringToFront(context: Context, taskId: Int): Boolean = runCatching {
        val manager = context.getSystemService(ActivityManager::class.java) ?: return false
        val task = manager.appTasks.firstOrNull { it.taskInfo.idCompat() == taskId } ?: return false
        task.moveToFront()
        true
    }.getOrDefault(false)

    @Suppress("DEPRECATION")
    private fun ActivityManager.RecentTaskInfo.idCompat(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) taskId else persistentId

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

    private const val INVALID = -1
}
