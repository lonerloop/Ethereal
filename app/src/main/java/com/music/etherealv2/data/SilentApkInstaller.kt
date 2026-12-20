package com.music.etherealv2.data

import android.content.pm.PackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import java.io.File
import java.lang.reflect.Method

/**
 * Installs a verified APK silently through Root (`su`) or Shizuku.
 * Streams the APK to `pm install -r -S <size>` stdin so no copy is written to `/data/local/tmp`.
 */
object SilentApkInstaller {

    private const val SHIZUKU_REQUEST_CODE = 0x5E21

    // shortcut: reflection calls private Shizuku.newProcess in api 13.x; switch to UserService if Shizuku removes it.
    private val shizukuNewProcess: Method? by lazy {
        runCatching {
            Shizuku::class.java.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java,
            ).apply { isAccessible = true }
        }.getOrNull()
    }

    sealed interface Result {
        data object Success : Result
        data object PermissionRequested : Result
        data class Failure(val reason: String) : Result
    }

    fun isShizukuAvailable(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    fun hasShizukuPermission(): Boolean = runCatching {
        Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    fun requestShizukuPermission() {
        runCatching {
            if (Shizuku.pingBinder() && !Shizuku.isPreV11()) {
                Shizuku.requestPermission(SHIZUKU_REQUEST_CODE)
            }
        }
    }

    suspend fun installWithRoot(file: File): Result = withContext(Dispatchers.IO) {
        val size = validApkSize(file) ?: return@withContext Result.Failure("APK file missing or empty")
        runCatching {
            val proc = Runtime.getRuntime().exec(arrayOf("su", "-c", "pm install -r -S $size"))
            streamAndAwait(proc, file)
        }.getOrElse { error ->
            Result.Failure(error.message ?: "Root install failed")
        }
    }

    suspend fun installWithShizuku(file: File): Result = withContext(Dispatchers.IO) {
        val size = validApkSize(file) ?: return@withContext Result.Failure("APK file missing or empty")
        if (!isShizukuAvailable()) return@withContext Result.Failure("Shizuku is not running")
        if (runCatching { Shizuku.isPreV11() }.getOrDefault(true)) {
            return@withContext Result.Failure("Shizuku version is too old")
        }
        if (!hasShizukuPermission()) {
            requestShizukuPermission()
            return@withContext Result.PermissionRequested
        }
        val method = shizukuNewProcess
            ?: return@withContext Result.Failure("Shizuku process API is unavailable")
        runCatching {
            val cmd = arrayOf("pm", "install", "-r", "-S", size.toString())
            val proc = method.invoke(null, cmd, null, null) as? Process
                ?: return@withContext Result.Failure("Could not start Shizuku installer process")
            streamAndAwait(proc, file)
        }.getOrElse { error ->
            Result.Failure(error.cause?.message ?: error.message ?: "Shizuku install failed")
        }
    }

    private fun validApkSize(file: File): Long? =
        if (file.exists() && file.length() > 0L) file.length() else null

    private fun streamAndAwait(proc: Process, file: File): Result {
        // Drain stderr concurrently so verbose pm errors cannot fill the pipe and deadlock stdout.
        var stderr = ""
        val errReader = Thread({
            stderr = runCatching { proc.errorStream.bufferedReader().readText().trim() }.getOrDefault("")
        }, "Ethereal-pm-stderr").apply {
            isDaemon = true
            start()
        }
        file.inputStream().buffered().use { input ->
            proc.outputStream.buffered().use { output ->
                input.copyTo(output)
                output.flush()
            }
        }
        val stdout = proc.inputStream.bufferedReader().readText().trim()
        errReader.join(2_000L)
        val code = proc.waitFor()
        return if (code == 0 && stdout.contains("Success", ignoreCase = true)) {
            Result.Success
        } else {
            Result.Failure(stderr.ifBlank { stdout }.ifBlank { "exit code $code" })
        }
    }
}
