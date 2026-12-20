package com.music.etherealv2.data

import android.content.pm.PackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import java.io.File

/**
 * Installs a verified APK silently using either Root (`su`) or Shizuku's
 * granted ADB-level binder permission. Streams the APK directly into
 * `pm install -r -S <size>` stdin so no world-readable copy is needed.
 */
object SilentApkInstaller {

    private const val SHIZUKU_REQUEST_CODE = 0x5E21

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

    suspend fun isRootAvailable(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val proc = Runtime.getRuntime().exec(arrayOf("su", "-c", "id"))
            val out = proc.inputStream.bufferedReader().readText()
            proc.waitFor() == 0 && out.contains("uid=0")
        }.getOrDefault(false)
    }

    suspend fun installWithRoot(file: File): Result = withContext(Dispatchers.IO) {
        if (!file.exists()) return@withContext Result.Failure("APK file missing")
        val size = file.length()
        if (size <= 0L) return@withContext Result.Failure("APK file is empty")
        runCatching {
            val proc = Runtime.getRuntime().exec(arrayOf("su", "-c", "pm install -r -S $size"))
            streamAndAwait(proc, file)
        }.getOrElse { error ->
            Result.Failure(error.message ?: "Root install failed")
        }
    }

    suspend fun installWithShizuku(file: File): Result = withContext(Dispatchers.IO) {
        if (!file.exists()) return@withContext Result.Failure("APK file missing")
        val size = file.length()
        if (size <= 0L) return@withContext Result.Failure("APK file is empty")
        if (!isShizukuAvailable()) {
            return@withContext Result.Failure("Shizuku is not running")
        }
        if (runCatching { Shizuku.isPreV11() }.getOrDefault(true)) {
            return@withContext Result.Failure("Shizuku version is too old")
        }
        if (!hasShizukuPermission()) {
            requestShizukuPermission()
            return@withContext Result.PermissionRequested
        }
        runCatching {
            // Shizuku.newProcess is package/private in api 13.x; invoke reflectively
            // so we can stream directly to `pm install -r -S <size>`.
            val newProcess = Shizuku::class.java.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java,
            ).apply { isAccessible = true }
            val cmd = arrayOf("pm", "install", "-r", "-S", size.toString())
            val proc = newProcess.invoke(null, cmd, null, null) as? Process
                ?: return@withContext Result.Failure("Could not start Shizuku installer process")
            streamAndAwait(proc, file)
        }.getOrElse { error ->
            Result.Failure(error.cause?.message ?: error.message ?: "Shizuku install failed")
        }
    }

    private fun streamAndAwait(proc: Process, file: File): Result {
        file.inputStream().buffered().use { input ->
            proc.outputStream.buffered().use { output ->
                input.copyTo(output)
                output.flush()
            }
        }
        val stdout = proc.inputStream.bufferedReader().readText().trim()
        val stderr = proc.errorStream.bufferedReader().readText().trim()
        val code = proc.waitFor()
        return if (code == 0 && stdout.contains("Success", ignoreCase = true)) {
            Result.Success
        } else {
            val detail = stderr.ifBlank { stdout }.ifBlank { "exit code $code" }
            Result.Failure(detail)
        }
    }
}
