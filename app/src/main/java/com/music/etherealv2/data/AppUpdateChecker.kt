package com.music.etherealv2.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import com.music.etherealv2.BuildConfig
import com.music.etherealv2.data.settings.AppSettings
import com.music.etherealv2.data.settings.UpdateInstallMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request
import java.io.File
import java.security.MessageDigest

object AppUpdateChecker {

    data class ReleaseEntry(
        val version: String,
        val title: String,
        val publishedDate: String?,
        val notes: String,
    )

    data class UpdateInfo(
        val version: String,
        val releaseUrl: String,
        val apkUrl: String?,

        val apkSha256: String? = null,
        val apkSize: Long? = null,

        val notes: String?,
    )

    internal data class UpdateAsset(
        val name: String,
        val url: String,
        val sha256: String?,
        val size: Long?,
    )

    private const val CACHE_SUBDIR = "updates"

    private const val LATEST_RELEASE_URL =
        "https://api.github.com/repos/lonerloop/Ethereal/releases/latest"

    private val json = Json { ignoreUnknownKeys = true }
    private val installScope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) }

    private val _available = MutableStateFlow<UpdateInfo?>(null)
    val available = _available.asStateFlow()

    sealed interface CheckState {
        data object Idle : CheckState
        data object Checking : CheckState
        data class UpToDate(val currentVersion: String) : CheckState
        data class UpdateReady(val info: UpdateInfo) : CheckState
        data class Failed(val message: String) : CheckState
    }

    private val _checkState = MutableStateFlow<CheckState>(CheckState.Idle)
    val checkState = _checkState.asStateFlow()

    sealed interface DownloadState {
        data object Idle : DownloadState
        data class Downloading(val fraction: Float) : DownloadState
        data class Ready(val file: File) : DownloadState
        data class Failed(val message: String) : DownloadState
    }

    private val _download = MutableStateFlow<DownloadState>(DownloadState.Idle)
    val download = _download.asStateFlow()

    @Volatile
    private var downloadCancelled = false

    const val RELEASES_PAGE_URL = "https://github.com/lonerloop/Ethereal/releases"

    private const val RELEASES_LIST_URL =
        "https://api.github.com/repos/lonerloop/Ethereal/releases"

    @Volatile
    private var cachedChangelog: List<ReleaseEntry>? = null

    suspend fun fetchChangelog(limit: Int = 15): Result<List<ReleaseEntry>> = withContext(Dispatchers.IO) {
        cachedChangelog?.let { return@withContext Result.success(it) }
        runCatching {
            val request = Request.Builder().url("$RELEASES_LIST_URL?per_page=$limit").build()
            val body = Http.client.newCall(request).execute().use { response ->
                check(response.isSuccessful) { "GitHub returned HTTP ${response.code}" }
                response.body?.string() ?: error("Empty response")
            }
            val array = json.parseToJsonElement(body).jsonArray
            array.mapNotNull { element ->
                val obj = element as? JsonObject ?: return@mapNotNull null
                val draft = obj["draft"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() == true
                if (draft) return@mapNotNull null
                val tag = obj["tag_name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val title = obj["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: tag
                val published = obj["published_at"]?.jsonPrimitive?.contentOrNull?.take(10)
                val notes = obj["body"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                ReleaseEntry(
                    version = tag,
                    title = title,
                    publishedDate = published,
                    notes = notes,
                )
            }.also { cachedChangelog = it }
        }
    }

    suspend fun checkOnLaunch() {
        val currentDownload = _download.value
        if (currentDownload is DownloadState.Downloading || currentDownload is DownloadState.Ready) return
        check()
    }

    suspend fun check() = withContext(Dispatchers.IO) {
        if (_checkState.value is CheckState.Checking) return@withContext
        _checkState.value = CheckState.Checking
        runCatching {
            val request = Request.Builder().url(LATEST_RELEASE_URL).build()
            val body = Http.client.newCall(request).execute().use { response ->
                check(response.isSuccessful) { "GitHub returned HTTP ${response.code}" }
                response.body?.string() ?: error("Empty response")
            }
            val release = json.parseToJsonElement(body) as? JsonObject ?: error("Invalid release payload")
            val tag = release["tag_name"]?.jsonPrimitive?.contentOrNull ?: error("Missing release tag")
            val url = release["html_url"]?.jsonPrimitive?.contentOrNull ?: RELEASES_PAGE_URL
            val asset = selectUpdateApk(release, Build.SUPPORTED_ABIS.toList(), BuildConfig.UPDATE_APK_PREFIX)
            val notes = release["body"]?.jsonPrimitive?.contentOrNull
            val latest = tag.removePrefix("v")
            if (isNewer(latest, BuildConfig.VERSION_NAME)) {
                val info = UpdateInfo(
                    version = latest,
                    releaseUrl = url,
                    apkUrl = asset?.url,
                    apkSha256 = asset?.sha256,
                    apkSize = asset?.size,
                    notes = notes,
                )
                _available.value = info
                _checkState.value = CheckState.UpdateReady(info)
            } else {
                _available.value = null
                _checkState.value = CheckState.UpToDate(BuildConfig.VERSION_NAME)
            }
        }.onFailure { error ->
            _checkState.value = CheckState.Failed(error.message ?: "Update check failed")
        }
    }

    suspend fun clearCache(context: Context) = withContext(Dispatchers.IO) {
        if (_download.value is DownloadState.Downloading || _download.value is DownloadState.Ready) return@withContext
        File(context.cacheDir, CACHE_SUBDIR).listFiles()?.forEach { it.delete() }
    }

    internal fun selectUpdateApk(
        release: JsonObject,
        supportedAbis: List<String>,
        prefix: String,
    ): UpdateAsset? {
        val apks = release["assets"]?.jsonArray
            ?.mapNotNull { it as? JsonObject }
            ?.mapNotNull { asset ->
                val name = asset["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val url = asset["browser_download_url"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val ours = name.startsWith(prefix, ignoreCase = true) &&
                    name.endsWith(".apk", ignoreCase = true) &&
                    asset["state"]?.jsonPrimitive?.contentOrNull == "uploaded"
                if (!ours) return@mapNotNull null
                val digest = asset["digest"]?.jsonPrimitive?.contentOrNull
                    ?.removePrefix("sha256:")
                    ?.takeIf { it.length == 64 }
                val size = asset["size"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                UpdateAsset(name, url, digest, size)
            }
            .orEmpty()

        supportedAbis.forEach { abi ->
            apks.firstOrNull { it.name.substringBeforeLast('.').endsWith("_$abi", ignoreCase = true) }
                ?.let { return it }
        }
        return apks.firstOrNull { asset ->
            asset.name.substringBeforeLast('.').substringAfter(prefix).none { it == '_' }
        }
    }

    suspend fun downloadApk(context: Context): Unit = withContext(Dispatchers.IO) {
        val info = _available.value ?: return@withContext
        val url = info.apkUrl ?: return@withContext
        downloadCancelled = false
        _download.value = DownloadState.Downloading(0f)

        runCatching {
            val dir = File(context.cacheDir, CACHE_SUBDIR).apply { mkdirs() }

            dir.listFiles()?.forEach { it.delete() }
            val target = File(dir, "ethereal-${info.version}.apk")

            val request = Request.Builder().url(url).build()
            val digest = MessageDigest.getInstance("SHA-256")
            var readTotal = 0L
            Http.client.newCall(request).execute().use { response ->
                check(response.isSuccessful) { "Download failed: HTTP ${response.code}" }
                val body = response.body ?: error("Empty download body")
                val total = body.contentLength().takeIf { it > 0 }

                body.byteStream().use { input ->
                    target.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            if (downloadCancelled) {
                                target.delete()
                                _download.value = DownloadState.Idle
                                return@withContext
                            }
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            readTotal += read
                            total?.let {
                                _download.value =
                                    DownloadState.Downloading((readTotal.toFloat() / it).coerceIn(0f, 1f))
                            }
                        }
                    }
                }
            }
            val actual = digest.digest().joinToString("") { "%02x".format(java.util.Locale.ROOT, it) }
            val expectedSize = info.apkSize
            val failure = when {
                expectedSize != null && readTotal != expectedSize -> "Downloaded APK size does not match the release"
                info.apkSha256 != null && !info.apkSha256.equals(actual, ignoreCase = true) ->
                    "Downloaded APK failed its SHA-256 check"
                else -> null
            }
            if (failure != null) {

                target.delete()
                error(failure)
            }
            _download.value = DownloadState.Ready(target)
        }.onFailure { error ->
            _download.value = if (downloadCancelled) {
                DownloadState.Idle
            } else {
                DownloadState.Failed(error.message ?: "Download failed")
            }
        }
    }

    fun cancelDownload() {
        downloadCancelled = true
    }

    fun resetDownload() {
        _download.value = DownloadState.Idle
    }

    fun installApk(context: Context, file: File) {

        val archive = runCatching { context.packageManager.getPackageArchiveInfo(file.absolutePath, 0) }.getOrNull()
        if (!isExpectedPackage(archive?.packageName, context.packageName)) {
            file.delete()
            _download.value = DownloadState.Failed("Downloaded APK is not ${context.packageName}")
            return
        }

        val appContext = context.applicationContext
        when (AppSettings.updateInstallMode.value) {
            UpdateInstallMode.ROOT -> installSilently(appContext, file, "Root", SilentApkInstaller::installWithRoot)
            UpdateInstallMode.SHIZUKU -> installSilently(appContext, file, "Shizuku", SilentApkInstaller::installWithShizuku)
            UpdateInstallMode.PACKAGE_INSTALLER -> launchPackageInstaller(appContext, file)
        }
    }

    private fun installSilently(
        appContext: Context,
        file: File,
        methodName: String,
        installer: suspend (File) -> SilentApkInstaller.Result,
    ) {
        Toast.makeText(appContext, "Installing update with $methodName...", Toast.LENGTH_SHORT).show()
        installScope.launch {
            when (val result = installer(file)) {
                SilentApkInstaller.Result.Success ->
                    Toast.makeText(appContext, "Update installed", Toast.LENGTH_SHORT).show()
                SilentApkInstaller.Result.PermissionRequested ->
                    Toast.makeText(appContext, "Grant $methodName permission, then tap Install again.", Toast.LENGTH_LONG).show()
                is SilentApkInstaller.Result.Failure -> {
                    Toast.makeText(
                        appContext,
                        "$methodName install failed (${result.reason}). Falling back to installer.",
                        Toast.LENGTH_LONG,
                    ).show()
                    launchPackageInstaller(appContext, file)
                }
            }
        }
    }

    private fun launchPackageInstaller(context: Context, file: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            val opened = runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                        .setData(Uri.parse("package:${context.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }.isSuccess
            if (opened) return
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        context.startActivity(
            Intent(Intent.ACTION_INSTALL_PACKAGE)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
                .putExtra(Intent.EXTRA_RETURN_RESULT, true)
                .addFlags(
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_ACTIVITY_NEW_TASK,
                ),
        )
    }

    internal fun isExpectedPackage(archivePackage: String?, ownPackage: String): Boolean =
        archivePackage != null && archivePackage == ownPackage

    private data class ParsedVersion(val parts: List<Int>, val isPreRelease: Boolean)

    private fun parseVersion(raw: String): ParsedVersion {
        val dash = raw.indexOf('-')
        val base = if (dash >= 0) raw.substring(0, dash) else raw
        return ParsedVersion(base.split(".").map { it.toIntOrNull() ?: 0 }, dash >= 0)
    }

    private fun isNewer(latest: String, current: String): Boolean {
        val l = parseVersion(latest)
        val c = parseVersion(current)
        for (i in 0 until maxOf(l.parts.size, c.parts.size)) {
            val a = l.parts.getOrElse(i) { 0 }
            val b = c.parts.getOrElse(i) { 0 }
            if (a != b) return a > b
        }
        return c.isPreRelease && !l.isPreRelease
    }
}
