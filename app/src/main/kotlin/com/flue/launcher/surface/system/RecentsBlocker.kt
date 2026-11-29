package com.flue.launcher.surface.system

import android.content.ComponentName
import android.content.res.Resources
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/**
 * 多任务兜底（R29）：`DISABLE_RECENT` 只隐藏导航栏的多任务按钮，Android 11 起由 Quickstep 提供的
 * 多任务页（多任务键、无障碍“最近任务”动作、部分 ROM 的手势）并不理会它。2026-11-29 实机上，
 * 伪装中能打开多任务页并切到非公开应用。
 *
 * 守护进程（root）向系统注册任务栈监听；限制里含多任务时，一旦多任务页到了前台，立即回到伪装桌面。
 * 只在任务栈变化时检查，不轮询；注册失败才退回每秒检查一次。
 */
internal class RecentsBlocker(
    private val blocking: () -> Boolean,
    private val bounce: () -> Unit,
) {
    private val signals = Semaphore(0)
    private val recentsComponent: ComponentName? = runCatching {
        val id = Resources.getSystem().getIdentifier("config_recentsComponentName", "string", "android")
        if (id == 0) null else ComponentName.unflattenFromString(Resources.getSystem().getString(id))
    }.getOrNull()

    private val taskService: Any? by lazy {
        runCatching {
            Class.forName("android.app.ActivityTaskManager").getMethod("getService").invoke(null)
        }.getOrNull() ?: runCatching {
            Class.forName("android.app.ActivityManager").getMethod("getService").invoke(null)
        }.getOrNull()
    }

    /** 系统回调我们的 Binder：任何一次任务栈变化都只是“该检查了”的信号，不解析具体参数。 */
    private val listener = object : Binder() {
        init {
            attachInterface(null, LISTENER_DESCRIPTOR)
        }

        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code in FIRST_CALL_TRANSACTION..LAST_CALL_TRANSACTION) {
                signal()
                return true
            }
            return super.onTransact(code, data, reply, flags)
        }
    }

    fun start() {
        val registered = register()
        Log.i(TAG, "recents blocker ready (${if (registered) "task listener" else "polling"}, recents=${recentsComponent?.flattenToShortString()})")
        Thread({ loop(polling = !registered) }, "fflue-recents").apply { isDaemon = true }.start()
    }

    private fun register(): Boolean = runCatching {
        val service = taskService ?: return false
        val proxy = Class.forName("$LISTENER_DESCRIPTOR\$Stub")
            .getMethod("asInterface", IBinder::class.java)
            .invoke(null, listener)
        val type = Class.forName(LISTENER_DESCRIPTOR)
        service.javaClass.getMethod("registerTaskStackListener", type).invoke(service, proxy)
        true
    }.getOrElse {
        Log.w(TAG, "task stack listener unavailable, polling: ${(it.cause ?: it).javaClass.simpleName}")
        false
    }

    private fun signal() {
        if (signals.availablePermits() == 0) signals.release()
    }

    private fun loop(polling: Boolean) {
        while (true) {
            if (polling) signals.tryAcquire(POLL_MS, TimeUnit.MILLISECONDS) else signals.acquire()
            signals.drainPermits()
            if (!blocking()) continue
            // 多任务页的进入动画结束后才成为顶层任务，稍等再看。
            SystemClock.sleep(SETTLE_MS)
            if (blocking() && recentsOnTop()) {
                Log.i(TAG, "recents shown while restricted, returning to launcher")
                bounce()
                SystemClock.sleep(COOLDOWN_MS)
            }
        }
    }

    private fun recentsOnTop(): Boolean {
        val task = topTask() ?: return false
        val type = runCatching { task.javaClass.getField("topActivityType").getInt(task) }.getOrNull()
            ?: runCatching {
                val config = task.javaClass.getField("configuration").get(task)!!
                val window = config.javaClass.getField("windowConfiguration").get(config)!!
                window.javaClass.getMethod("getActivityType").invoke(window) as Int
            }.getOrNull()
        val top = runCatching { task.javaClass.getField("topActivity").get(task) as? ComponentName }.getOrNull()
        return RecentsDetection.isRecents(type, top, recentsComponent)
    }

    /** `getTasks` 的参数各版本不同（11：maxNum；12：再加两个布尔；13 起再加 displayId），按类型填。 */
    private fun topTask(): Any? = runCatching {
        val service = taskService ?: return null
        val method = service.javaClass.methods
            .filter { it.name == "getTasks" && it.parameterTypes.firstOrNull() == Int::class.javaPrimitiveType }
            .minByOrNull { it.parameterTypes.size } ?: return null
        val args: List<Any?> = method.parameterTypes.mapIndexed { index, param ->
            when {
                index == 0 -> 1
                param == Boolean::class.javaPrimitiveType -> false
                param == Int::class.javaPrimitiveType -> INVALID_DISPLAY
                else -> null
            }
        }
        (method.invoke(service, *args.toTypedArray()) as? List<*>)?.firstOrNull()
    }.getOrNull()

    private companion object {
        const val TAG = "FflueGuard"
        const val LISTENER_DESCRIPTOR = "android.app.ITaskStackListener"
        const val POLL_MS = 1_000L
        const val SETTLE_MS = 150L
        const val COOLDOWN_MS = 800L
        const val INVALID_DISPLAY = -1
    }
}

/** 判断顶层任务是不是系统多任务页（或提供它的桌面）；纯函数，便于单元测试。 */
object RecentsDetection {
    /** `WindowConfiguration.ACTIVITY_TYPE_RECENTS`。 */
    const val ACTIVITY_TYPE_RECENTS = 3

    fun isRecents(activityType: Int?, top: ComponentName?, recentsComponent: ComponentName?): Boolean {
        if (activityType == ACTIVITY_TYPE_RECENTS) return true
        if (top == null) return false
        // Quickstep 常把多任务页放在自己的桌面 Activity 里（类型是 HOME，2026-11-29 实机即如此），
        // 所以多任务组件所在的整个包都算：伪装中本就不该露出别的桌面。
        if (recentsComponent != null && top.packageName == recentsComponent.packageName) return true
        // 系统没告诉我们类型和组件时（旧版本），只认系统多任务页的惯用类名。
        return activityType == null && top.className.endsWith(".RecentsActivity")
    }
}
