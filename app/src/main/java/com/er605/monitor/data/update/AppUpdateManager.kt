package com.er605.monitor.data.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.er605.monitor.BuildConfig
import com.er605.monitor.data.api.Er605Json
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

data class AppReleaseInfo(
    val tagName: String,
    val versionName: String,
    val releaseNotes: String,
    val htmlUrl: String,
    val apkDownloadUrl: String?,
    val apkFileName: String?,
    val apkSizeBytes: Long,
    val isNewer: Boolean,
)

@Serializable
private data class GitHubReleaseDto(
    @SerialName("tag_name") val tagName: String = "",
    val name: String = "",
    val body: String = "",
    @SerialName("html_url") val htmlUrl: String = "",
    val assets: List<GitHubAssetDto> = emptyList(),
)

@Serializable
private data class GitHubAssetDto(
    val name: String = "",
    val size: Long = 0L,
    @SerialName("browser_download_url") val downloadUrl: String = "",
)

object SemVer {
    /**
     * Compares two version strings like `"0.2.0"` vs `"0.1.0"` or `"v1.0.1"` vs `"1.0.0"`.
     * Returns > 0 if [candidate] is newer than [current], 0 if equal, < 0 if older.
     */
    fun compare(candidate: String, current: String): Int {
        val a = parseParts(candidate)
        val b = parseParts(current)
        val maxLen = maxOf(a.size, b.size)
        for (i in 0 until maxLen) {
            val av = a.getOrElse(i) { 0 }
            val bv = b.getOrElse(i) { 0 }
            if (av != bv) return av.compareTo(bv)
        }
        return 0
    }

    fun normalize(raw: String): String =
        raw.trim().removePrefix("v").removePrefix("V")

    private fun parseParts(raw: String): List<Int> {
        val core = normalize(raw).substringBefore('-').substringBefore('+')
        return core.split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
    }
}

class AppUpdateManager(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build(),
    private val apiBaseUrl: String = "https://api.github.com",
) {
    /**
     * Checks GitHub Releases `/releases/latest` for [githubRepo] (e.g. `taras-hamkalo/er605-monitor`).
     */
    suspend fun checkLatestRelease(
        githubRepo: String = BuildConfig.GITHUB_REPO,
        currentVersion: String = BuildConfig.VERSION_NAME,
    ): AppReleaseInfo = withContext(Dispatchers.IO) {
        val cleanRepo = githubRepo.trim().trim('/')
        require(cleanRepo.contains('/')) {
            "Вкажіть репозиторій у форматі owner/repo"
        }
        val url = "${apiBaseUrl.trimEnd('/')}/repos/$cleanRepo/releases/latest"
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "ER605Monitor/${currentVersion}")
            .get()
            .build()

        httpClient.newCall(request).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (resp.code == 404) {
                throw IllegalStateException("Опублікованих релізів у $cleanRepo поки немає (404)")
            }
            if (!resp.isSuccessful) {
                throw IllegalStateException("Помилка перевірки оновлень: HTTP ${resp.code}")
            }

            val dto = Er605Json.decodeFromString(GitHubReleaseDto.serializer(), body)
            val version = SemVer.normalize(dto.tagName.ifBlank { dto.name })
            val apkAsset = dto.assets.firstOrNull { it.name.endsWith(".apk", ignoreCase = true) }

            AppReleaseInfo(
                tagName = dto.tagName.ifBlank { "v$version" },
                versionName = version,
                releaseNotes = dto.body.trim(),
                htmlUrl = dto.htmlUrl,
                apkDownloadUrl = apkAsset?.downloadUrl?.ifBlank { null },
                apkFileName = apkAsset?.name,
                apkSizeBytes = apkAsset?.size ?: 0L,
                isNewer = SemVer.compare(version, currentVersion) > 0,
            )
        }
    }

    /**
     * Downloads APK asset into `cacheDir/updates/` while reporting download progress (0f..1f).
     */
    suspend fun downloadApk(
        context: Context,
        downloadUrl: String,
        fileName: String = "er605-update.apk",
        onProgress: (Float) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        // Clean up older cached APKs before downloading
        updatesDir.listFiles()?.forEach { it.delete() }

        val safeName = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val targetFile = File(updatesDir, safeName.ifBlank { "er605-update.apk" })

        val request = Request.Builder()
            .url(downloadUrl)
            .header("User-Agent", "ER605Monitor/${BuildConfig.VERSION_NAME}")
            .get()
            .build()

        httpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("Не вдалося завантажити APK: HTTP ${resp.code}")
            }
            val body = resp.body ?: throw IllegalStateException("Порожня відповідь при завантаженні APK")
            val total = body.contentLength()
            var copied = 0L
            val buffer = ByteArray(16 * 1024)

            body.byteStream().use { input ->
                FileOutputStream(targetFile).use { output ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        copied += read
                        if (total > 0L) {
                            onProgress((copied.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                    output.flush()
                }
            }
        }
        onProgress(1f)
        targetFile
    }

    /**
     * Launches Android's system package installer for the downloaded APK.
     * Returns `false` if the user still needs to grant "Install unknown apps" permission first
     * (in which case it opens the exact system settings toggle for this app).
     */
    fun launchApkInstall(context: Context, apkFile: File): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            val settingsIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(settingsIntent)
            return false
        }

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile,
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(installIntent)
        return true
    }
}
