package com.paccotrack.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.paccotrack.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream

data class AppUpdateInfo(
    val versionName: String,
    val tagName: String,
    val releaseNotes: String,
    val apkDownloadUrl: String,
    val apkFileName: String,
    val apkSizeBytes: Long,
    val releaseHtmlUrl: String
)

sealed class UpdateCheckResult {
    data class UpdateAvailable(val info: AppUpdateInfo) : UpdateCheckResult()
    data class UpToDate(val currentVersion: String) : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

/**
 * Checks GitHub Releases for newer PaccoTrack APKs, downloads them with progress reporting,
 * and launches Android's Package Installer via FileProvider.
 */
class AppUpdateManager(
    private val context: Context,
    private val httpClient: OkHttpClient,
    private val repoOwner: String = "pdellibergoli",
    private val repoName: String = "order_tracking",
    private val json: Json = Json { ignoreUnknownKeys = true }
) {

    suspend fun checkForUpdate(
        currentVersionName: String = BuildConfig.VERSION_NAME
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url("https://api.github.com/repos/$repoOwner/$repoName/releases?per_page=8")
                .addHeader("Accept", "application/vnd.github+json")
                .addHeader("User-Agent", "PaccoTrack/${currentVersionName}")
                .get()
                .build()

            httpClient.newCall(req).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext UpdateCheckResult.Error(
                        "Controllo aggiornamenti non riuscito (HTTP ${response.code})."
                    )
                }
                val body = response.body?.string().orEmpty()
                parseLatestUpdate(body, currentVersionName, json)
            }
        } catch (e: Exception) {
            UpdateCheckResult.Error(
                "Impossibile verificare gli aggiornamenti: ${e.localizedMessage ?: "nessuna connessione"}"
            )
        }
    }

    suspend fun downloadApk(
        info: AppUpdateInfo,
        onProgress: (Float) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            // Clean previous cached APKs
            updatesDir.listFiles()?.forEach { it.delete() }

            val targetFile = File(updatesDir, info.apkFileName.ifBlank { "PaccoTrack-update.apk" })
            val req = Request.Builder()
                .url(info.apkDownloadUrl)
                .addHeader("User-Agent", "PaccoTrack/${BuildConfig.VERSION_NAME}")
                .get()
                .build()

            httpClient.newCall(req).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(
                        IllegalStateException("Download APK fallito (HTTP ${response.code})")
                    )
                }
                val body = response.body
                    ?: return@withContext Result.failure(IllegalStateException("Risposta vuota"))
                val totalBytes = body.contentLength().takeIf { it > 0L } ?: info.apkSizeBytes

                body.byteStream().use { input ->
                    FileOutputStream(targetFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var downloaded = 0L
                        var lastReported = -1
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (totalBytes > 0L) {
                                val pct = ((downloaded * 100) / totalBytes).toInt().coerceIn(0, 100)
                                if (pct != lastReported) {
                                    lastReported = pct
                                    onProgress(pct / 100f)
                                }
                            }
                        }
                        output.flush()
                    }
                }
            }

            onProgress(1f)
            Result.success(targetFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun canInstallPackages(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun buildInstallPermissionIntent(): Intent =
        Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun buildInstallApkIntent(apkFile: File): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    companion object {
        fun parseLatestUpdate(
            releasesJson: String,
            currentVersionName: String,
            json: Json = Json { ignoreUnknownKeys = true }
        ): UpdateCheckResult {
            val root = runCatching { json.parseToJsonElement(releasesJson) }.getOrNull()
            val releases = (root as? JsonArray)
                ?: return UpdateCheckResult.UpToDate(currentVersionName)

            var bestCandidate: AppUpdateInfo? = null
            var bestSemVer: List<Int>? = null

            for (elem in releases) {
                val obj = runCatching { elem.jsonObject }.getOrNull() ?: continue
                val isDraft = obj["draft"]?.jsonPrimitive?.booleanOrNull ?: false
                if (isDraft) continue

                val tagName = obj["tag_name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val version = extractSemVer(tagName) ?: continue

                val apkAsset = findApkAsset(obj) ?: continue
                val downloadUrl = apkAsset["browser_download_url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (downloadUrl.isBlank()) continue

                if (bestSemVer == null || compareVersions(version, bestSemVer) > 0) {
                    bestSemVer = version
                    bestCandidate = AppUpdateInfo(
                        versionName = version.joinToString("."),
                        tagName = tagName,
                        releaseNotes = obj["body"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty(),
                        apkDownloadUrl = downloadUrl,
                        apkFileName = apkAsset["name"]?.jsonPrimitive?.contentOrNull ?: "PaccoTrack-$tagName.apk",
                        apkSizeBytes = apkAsset["size"]?.jsonPrimitive?.longOrNull ?: 0L,
                        releaseHtmlUrl = obj["html_url"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    )
                }
            }

            val currentSemVer = extractSemVer(currentVersionName) ?: listOf(0, 0, 0)
            return if (bestCandidate != null && bestSemVer != null && compareVersions(bestSemVer, currentSemVer) > 0) {
                UpdateCheckResult.UpdateAvailable(bestCandidate)
            } else {
                UpdateCheckResult.UpToDate(currentVersionName)
            }
        }

        private fun findApkAsset(releaseObj: JsonObject): JsonObject? {
            val assets = releaseObj["assets"]?.jsonArray ?: return null
            return assets.mapNotNull { runCatching { it.jsonObject }.getOrNull() }
                .firstOrNull { asset ->
                    val name = asset["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    name.endsWith(".apk", ignoreCase = true)
                }
        }

        fun extractSemVer(raw: String): List<Int>? {
            val match = Regex("(\\d+)\\.(\\d+)(?:\\.(\\d+))?").find(raw) ?: return null
            val major = match.groupValues[1].toIntOrNull() ?: return null
            val minor = match.groupValues[2].toIntOrNull() ?: return null
            val patch = match.groupValues[3].toIntOrNull() ?: 0
            return listOf(major, minor, patch)
        }

        fun compareVersions(a: List<Int>, b: List<Int>): Int {
            val maxLen = maxOf(a.size, b.size)
            for (i in 0 until maxLen) {
                val va = a.getOrElse(i) { 0 }
                val vb = b.getOrElse(i) { 0 }
                if (va != vb) return va.compareTo(vb)
            }
            return 0
        }
    }
}
