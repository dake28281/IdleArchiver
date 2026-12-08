package com.idlearchiver.archive

import android.content.pm.PackageManager
import com.idlearchiver.ArchiveMode
import rikka.shizuku.Shizuku
import java.util.concurrent.TimeUnit

data class ShellResult(
    val exitCode: Int,
    val output: String
)

object ShellExecutor {
    fun isShizukuReady(): Boolean = runCatching {
        Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    fun shizukuStatus(): String = runCatching {
        when {
            !Shizuku.pingBinder() -> "未连接（请先启动 Shizuku）"
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED -> "已连接并授权"
            else -> "已连接，尚未授权"
        }
    }.getOrDefault("不可用")

    fun execute(command: String, mode: ArchiveMode): ShellResult {
        val process = when (mode) {
            ArchiveMode.SHIZUKU -> newShizukuProcess(command)
            ArchiveMode.ROOT -> ProcessBuilder("su", "-c", command).start()
            ArchiveMode.STANDARD -> return ShellResult(-1, "普通模式不支持 shell 命令")
        }
        val stdout = process.inputStream.bufferedReader().use { it.readText() }
        val stderr = process.errorStream.bufferedReader().use { it.readText() }
        if (!process.waitFor(30, TimeUnit.SECONDS)) {
            process.destroy()
            return ShellResult(-1, "命令执行超时")
        }
        return ShellResult(process.exitValue(), (stdout + stderr).trim().ifBlank { "无输出" })
    }

    private fun newShizukuProcess(command: String): Process {
        if (!isShizukuReady()) throw IllegalStateException("Shizuku 未连接或未授权")
        val method = Shizuku::class.java.getDeclaredMethod(
            "newProcess",
            Array<String>::class.java,
            Array<String>::class.java,
            String::class.java
        )
        method.isAccessible = true
        return method.invoke(null, arrayOf("sh", "-c", command), null, null) as Process
    }
}
