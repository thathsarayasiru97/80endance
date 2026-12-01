package com.example.system

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import com.example.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

sealed class ApkDownloadState {
    data object Idle : ApkDownloadState()
    data class Downloading(
        val progress: Float,
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : ApkDownloadState()
    data class Completed(val apkFile: File) : ApkDownloadState()
    data class RequiresInstallPermission(val apkFile: File) : ApkDownloadState()
    data class Error(val message: String) : ApkDownloadState()
}

/**
 * Self-updating engine powered by GitHub Releases API:
 * - Checks `https://api.github.com/repos/thathsarayasiru97/80endance/releases/latest`
 *   (with fallback to `80endence` if redirected or 404).
 * - Compares remote `tag_name` (stripping leading `v`) against `BuildConfig.VERSION_NAME` using semantic versioning.
 * - Extracts the `.apk` asset `browser_download_url` and release `body` (changelog).
 * - Downloads the APK into `File(context.cacheDir, "update.apk")` using `HttpURLConnection`,
 *   emitting real-time progress (`0f..1f`) via [downloadProgress] and rich state via [downloadState].
 * - Verifies `packageManager.canRequestPackageInstalls()` on Android 8.0+ before launching the
 *   package installer via `FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)`.
 * - Cleans up stale `update.apk` files in `cacheDir` on app startup when the installed version matches or exceeds the cached APK.
 */
object AppUpdater {
    private const val TAG = "AppUpdater"
    const val CACHE_APK_FILENAME = "update.apk"
    private const val CACHE_APK_VERSION_META = "update.apk.version"
    private const val DOWNLOAD_CONNECT_TIMEOUT_MS = 15_000
    private const val DOWNLOAD_READ_TIMEOUT_MS = 30_000
    private const val BUFFER_SIZE = 16 * 1024

    const val GITHUB_LATEST_RELEASE_API =
        "https://api.github.com/repos/thathsarayasiru97/80endance/releases/latest"
    const val GITHUB_FALLBACK_LATEST_RELEASE_API =
        "https://api.github.com/repos/thathsarayasiru97/80endence/releases/latest"

    private val _downloadProgress = MutableStateFlow(0f)
    val downloadProgress: StateFlow<Float> = _downloadProgress.asStateFlow()

    private val _downloadState = MutableStateFlow<ApkDownloadState>(ApkDownloadState.Idle)
    val downloadState: StateFlow<ApkDownloadState> = _downloadState.asStateFlow()

    fun getCachedApkFile(context: Context): File =
        File(context.applicationContext.cacheDir, CACHE_APK_FILENAME)

    private fun getCachedApkMetaFile(context: Context): File =
        File(context.applicationContext.cacheDir, CACHE_APK_VERSION_META)

    fun resetDownloadState() {
        _downloadProgress.value = 0f
        _downloadState.value = ApkDownloadState.Idle
    }

    /**
     * Checks GitHub Releases API for a newer version than [currentVersion] (`BuildConfig.VERSION_NAME` by default).
     */
    suspend fun checkForUpdate(
        context: Context,
        currentVersion: String = BuildConfig.VERSION_NAME
    ): UpdateCheckResult {
        return AppUpdateChecker.checkForUpdate(context, currentVersion)
    }

    /**
     * Compares [remoteTag] (stripping leading 'v'/'V', e.g., "v1.2.0" -> "1.2.0") with [currentVersion]
     * using semantic versioning.
     */
    fun isNewerSemanticVersion(
        remoteTag: String,
        currentVersion: String = BuildConfig.VERSION_NAME
    ): Boolean {
        val cleanRemote = remoteTag.trim().removePrefix("v").removePrefix("V")
        val cleanCurrent = currentVersion.trim().removePrefix("v").removePrefix("V")
        return AppUpdateChecker.isNewerVersion(cleanRemote, cleanCurrent)
    }

    /**
     * Cleans up any old `update.apk` file in `cacheDir` on app startup if the current installed
     * version matches or exceeds the cached APK's version (or if the cached APK is invalid/unreadable).
     */
    suspend fun cleanupOldCachedApkOnStartup(
        context: Context,
        installedVersion: String = BuildConfig.VERSION_NAME
    ) = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val apkFile = getCachedApkFile(appContext)
        val metaFile = getCachedApkMetaFile(appContext)
        val tmpFile = File(appContext.cacheDir, "$CACHE_APK_FILENAME.tmp")
        if (tmpFile.exists()) {
            runCatching { tmpFile.delete() }
        }
        if (!apkFile.exists()) {
            if (metaFile.exists()) runCatching { metaFile.delete() }
            return@withContext
        }

        val archiveVersion = runCatching {
            val pm = appContext.packageManager
            val archiveInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(apkFile.absolutePath, 0)
            }
            archiveInfo?.versionName?.trim()?.takeIf { it.isNotEmpty() }
        }.getOrNull()

        val metaVersion = runCatching {
            if (metaFile.exists()) metaFile.readText().trim().takeIf { it.isNotEmpty() } else null
        }.getOrNull()

        val cachedVersion = archiveVersion ?: metaVersion
        val shouldDelete = cachedVersion == null ||
            !isNewerSemanticVersion(remoteTag = cachedVersion, currentVersion = installedVersion)

        if (shouldDelete) {
            Log.d(TAG, "Cleaning up cached update.apk (cached=$cachedVersion, installed=$installedVersion)")
            runCatching { apkFile.delete() }
            runCatching { metaFile.delete() }
        }
    }

    /**
     * Downloads the APK from [apkUrl] into `File(context.cacheDir, "update.apk")` while emitting
     * real-time progress (`0f` to `1f`) to [downloadProgress] and [downloadState].
     * Once 100% downloaded, automatically triggers [installApk] (or requests install permission if required).
     */
    suspend fun downloadAndInstallApk(
        context: Context,
        apkUrl: String,
        targetVersion: String? = null,
        expectedSizeBytes: Long? = null
    ): Result<File> = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val cleanUrl = apkUrl.trim()
        if (!cleanUrl.startsWith("https://", ignoreCase = true)) {
            val err = IllegalArgumentException("Invalid APK download URL.")
            _downloadState.value = ApkDownloadState.Error(err.message ?: "Invalid URL")
            return@withContext Result.failure(err)
        }

        val destFile = getCachedApkFile(appContext)
        val tempFile = File(appContext.cacheDir, "$CACHE_APK_FILENAME.tmp")
        val metaFile = getCachedApkMetaFile(appContext)

        _downloadProgress.value = 0f
        _downloadState.value = ApkDownloadState.Downloading(
            progress = 0f,
            downloadedBytes = 0L,
            totalBytes = expectedSizeBytes?.takeIf { it > 0L } ?: -1L
        )

        var connection: HttpURLConnection? = null
        try {
            if (tempFile.exists()) tempFile.delete()

            var currentUrl = cleanUrl
            var redirectCount = 0
            while (redirectCount < 6) {
                val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    instanceFollowRedirects = true
                    connectTimeout = DOWNLOAD_CONNECT_TIMEOUT_MS
                    readTimeout = DOWNLOAD_READ_TIMEOUT_MS
                    setRequestProperty("Accept", "application/octet-stream, application/vnd.android.package-archive, */*")
                    setRequestProperty("User-Agent", "80endance-Android/${BuildConfig.VERSION_NAME}")
                }
                val code = conn.responseCode
                if (code in 300..399) {
                    val location = conn.getHeaderField("Location")
                    conn.disconnect()
                    if (location.isNullOrBlank()) {
                        throw IOException("Redirect missing Location header (HTTP $code)")
                    }
                    currentUrl = URL(URL(currentUrl), location).toString()
                    redirectCount++
                } else {
                    connection = conn
                    break
                }
            }

            val activeConn = connection ?: throw IOException("Too many redirects while downloading APK.")
            val responseCode = activeConn.responseCode
            if (responseCode !in 200..299) {
                throw IOException("Download server returned HTTP $responseCode.")
            }

            val headerLength = activeConn.contentLengthLong.takeIf { it > 0L }
            val totalBytes = headerLength ?: expectedSizeBytes?.takeIf { it > 0L } ?: -1L

            activeConn.inputStream.use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    var downloaded = 0L
                    var lastEmittedProgress = -1f
                    var lastEmitTimeMs = 0L
                    var bytesRead: Int
                    while (input.read(buffer).also { bytesRead = it } != -1) {
                        coroutineContext.ensureActive()
                        output.write(buffer, 0, bytesRead)
                        downloaded += bytesRead
                        val progress = if (totalBytes > 0L) {
                            (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                        } else {
                            // Smooth indeterminate progression curve up to 0.95f when Content-Length is omitted
                            val approxMb = downloaded.toFloat() / (15f * 1024f * 1024f)
                            approxMb.coerceIn(0.02f, 0.95f)
                        }
                        val nowMs = System.currentTimeMillis()
                        val isCompleteChunk = totalBytes > 0L && downloaded >= totalBytes
                        if (isCompleteChunk ||
                            lastEmittedProgress < 0f ||
                            (progress - lastEmittedProgress) >= 0.005f ||
                            (nowMs - lastEmitTimeMs) >= 40L
                        ) {
                            lastEmittedProgress = progress
                            lastEmitTimeMs = nowMs
                            _downloadProgress.value = progress
                            _downloadState.value = ApkDownloadState.Downloading(
                                progress = progress,
                                downloadedBytes = downloaded,
                                totalBytes = totalBytes
                            )
                        }
                    }
                    output.flush()
                }
            }

            if (destFile.exists()) {
                destFile.delete()
            }
            if (!tempFile.renameTo(destFile)) {
                tempFile.copyTo(destFile, overwrite = true)
                tempFile.delete()
            }

            if (!targetVersion.isNullOrBlank()) {
                runCatching { metaFile.writeText(targetVersion.trim()) }
            }

            _downloadProgress.value = 1f
            _downloadState.value = ApkDownloadState.Completed(destFile)

            withContext(Dispatchers.Main) {
                if (canRequestPackageInstalls(appContext)) {
                    installApk(context, destFile)
                } else {
                    _downloadState.value = ApkDownloadState.RequiresInstallPermission(destFile)
                    openUnknownAppSourcesSettings(context)
                }
            }

            Result.success(destFile)
        } catch (e: CancellationException) {
            runCatching { tempFile.delete() }
            resetDownloadState()
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Error downloading update APK: ${e.message}", e)
            runCatching { tempFile.delete() }
            val message = e.localizedMessage?.takeIf { it.isNotBlank() } ?: "Failed to download update APK."
            _downloadState.value = ApkDownloadState.Error(message)
            Result.failure(e)
        } finally {
            connection?.disconnect()
        }
    }

    /**
     * Checks `context.packageManager.canRequestPackageInstalls()` on Android 8.0+ (API 26+).
     */
    fun canRequestPackageInstalls(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                context.packageManager.canRequestPackageInstalls()
            }.getOrDefault(false)
        } else {
            true
        }
    }

    /**
     * Builds the intent for `Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES` targeting this package.
     */
    fun buildManageUnknownAppSourcesIntent(context: Context): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    /**
     * Redirects the user to `Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES` for this package.
     */
    fun openUnknownAppSourcesSettings(context: Context): Boolean {
        return runCatching {
            context.startActivity(buildManageUnknownAppSourcesIntent(context))
            true
        }.getOrElse {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_SECURITY_SETTINGS).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
                true
            }.getOrDefault(false)
        }
    }

    /**
     * Launches the Android system package installer for [apkFile] using `FileProvider`.
     * Before launching, checks `canRequestPackageInstalls()` on Android 8.0+ and redirects to
     * `Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES` if not yet granted.
     */
    fun installApk(
        context: Context,
        apkFile: File = getCachedApkFile(context)
    ): Boolean {
        if (!apkFile.exists() || apkFile.length() <= 0L) {
            _downloadState.value = ApkDownloadState.Error("Downloaded APK file not found in cache.")
            return false
        }

        if (!canRequestPackageInstalls(context)) {
            _downloadState.value = ApkDownloadState.RequiresInstallPermission(apkFile)
            openUnknownAppSourcesSettings(context)
            return false
        }

        return try {
            val authority = "${context.packageName}.fileprovider"
            val contentUri = FileProvider.getUriForFile(context, authority, apkFile)
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
            _downloadState.value = ApkDownloadState.Completed(apkFile)
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to launch APK installer: ${e.message}", e)
            _downloadState.value = ApkDownloadState.Error(
                "Could not launch package installer: ${e.localizedMessage ?: "Unknown error"}"
            )
            false
        }
    }

    fun formatMegabytesProgress(downloadedBytes: Long, totalBytes: Long): String {
        val downMb = downloadedBytes.toDouble() / (1024.0 * 1024.0)
        return if (totalBytes > 0L) {
            val totalMb = totalBytes.toDouble() / (1024.0 * 1024.0)
            String.format(Locale.US, "%.1f MB / %.1f MB", downMb, totalMb)
        } else {
            String.format(Locale.US, "%.1f MB", downMb)
        }
    }
}
