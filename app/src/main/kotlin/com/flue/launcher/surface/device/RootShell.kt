package com.flue.launcher.surface.device

import android.content.Context
import android.util.Log
import com.flue.launcher.surface.SurfaceRuntime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.BufferedWriter
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** Root 命令的结果；[output] 合并了标准输出和错误输出。 */
data class RootResult(val exitCode: Int, val output: String) {
    val ok: Boolean get() = exitCode == 0
}

/**
 * 内置设置页用的 Root 命令通道。
 *
 * 只有授权页检测过 Root（`rootConfirmed`）才会启动，日常点击不会因此弹出授权（R28）。
 * 整个进程共用一个长驻 `su` shell：命令从标准输入写入，不出现在 `su` 的启动参数里；
 * Root 管理器的“已授权”提示也只在第一次启动时出现。命令内容和输出都不写日志，
 * 因为里面可能有 Wi-Fi 密码。
 */
object RootShell {
    private const val TAG = "FflueRootShell"
    private const val END = "__FFLUE_END__"
    private const val TIMEOUT_MS = 15_000L

    private val mutex = Mutex()
    private var process: Process? = null
    private var writer: BufferedWriter? = null
    private val lines = LinkedBlockingQueue<String>()

    fun known(context: Context): Boolean = SurfaceRuntime.get(context).stateStore.rootConfirmed

    /** 没有已确认的 Root、shell 启动失败或超时都返回 null。 */
    suspend fun run(context: Context, command: String): RootResult? {
        if (!known(context)) return null
        return withContext(Dispatchers.IO) {
            mutex.withLock {
                runCatching { exec(command) }
                    .onFailure { Log.w(TAG, "root command failed: ${it.javaClass.simpleName}") }
                    .getOrNull()
                    ?: run {
                        close()
                        null
                    }
            }
        }
    }

    private fun exec(command: String): RootResult? {
        val out = ensureShell() ?: return null
        lines.clear()
        out.write("( $command ) </dev/null 2>&1; echo \"$END\$?\"")
        out.newLine()
        out.flush()
        val text = StringBuilder()
        val deadline = System.currentTimeMillis() + TIMEOUT_MS
        while (true) {
            val left = deadline - System.currentTimeMillis()
            if (left <= 0) return null
            val line = lines.poll(left, TimeUnit.MILLISECONDS) ?: return null
            val end = line.indexOf(END)
            if (end >= 0) {
                if (end > 0) text.append(line, 0, end).append('\n')
                val code = line.substring(end + END.length).trim().toIntOrNull() ?: return null
                return RootResult(code, text.toString().trimEnd())
            }
            text.append(line).append('\n')
        }
    }

    private fun ensureShell(): BufferedWriter? {
        if (process?.isAlive == true) writer?.let { return it }
        close()
        val started = runCatching { ProcessBuilder("su").redirectErrorStream(true).start() }.getOrNull() ?: return null
        process = started
        val reader: BufferedReader = started.inputStream.bufferedReader()
        Thread {
            runCatching { reader.forEachLine { lines.put(it) } }
        }.apply {
            isDaemon = true
            name = "fflue-root-shell"
        }.start()
        return started.outputStream.bufferedWriter().also { writer = it }
    }

    private fun close() {
        runCatching { writer?.close() }
        runCatching { process?.destroy() }
        writer = null
        process = null
    }

    /** 单引号包住参数，供拼进 shell 命令。 */
    fun quote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
}
