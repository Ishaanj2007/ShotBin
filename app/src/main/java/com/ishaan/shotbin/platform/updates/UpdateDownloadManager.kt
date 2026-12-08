package com.ishaan.shotbin.platform.updates

import android.content.Context
import com.ishaan.shotbin.BuildConfig
import com.ishaan.shotbin.data.updates.AppLinks
import com.ishaan.shotbin.data.updates.UpdateAsset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import javax.net.ssl.HttpsURLConnection

sealed interface ApkDownloadOutcome {
    data class Downloaded(val file: File) : ApkDownloadOutcome
    data class Failed(val reason: String) : ApkDownloadOutcome
    data object Cancelled : ApkDownloadOutcome
}

/**
 * Downloads verified release APK assets exclusively from trusted GitHub release hosts into
 * a confined cache directory (`cacheDir/updates/`), enforcing HTTPS redirects, size caps,
 * cancellation cleanup, and progress reporting.
 */
class UpdateDownloadManager(
    private val context: Context
) {
    companion object {
        private const val UPDATES_SUBDIR = "updates"
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 30_000
        private const val MAX_REDIRECTS = 5
        private const val MAX_APK_BYTES = 150L * 1024L * 1024L // 150 MiB ceiling
    }

    fun updatesDirectory(): File {
        val dir = File(context.cacheDir, UPDATES_SUBDIR)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    /**
     * Resolves a strictly confined destination path inside `cacheDir/updates/`.
     */
    internal fun resolveSafeDestinationFile(tagName: String): File {
        val dir = updatesDirectory().canonicalFile
        val safeTag = tagName.replace(Regex("[^A-Za-z0-9._-]"), "_").take(32).ifBlank { "latest" }
        val candidate = File(dir, "shotbin-update-$safeTag.apk").canonicalFile
        val boundaryPrefix = dir.path + File.separator
        require(candidate.path.startsWith(boundaryPrefix)) {
            "Resolved download path escaped confined updates directory."
        }
        return candidate
    }

    suspend fun downloadReleaseApk(
        tagName: String,
        asset: UpdateAsset,
        onProgress: (bytesDownloaded: Long, totalBytes: Long) -> Unit
    ): ApkDownloadOutcome = withContext(Dispatchers.IO) {
        if (!AppLinks.isTrustedGitHubDownloadUrl(asset.downloadUrl)) {
            return@withContext ApkDownloadOutcome.Failed(
                "Release download URL is not from a trusted GitHub host."
            )
        }

        val targetFile = runCatching { resolveSafeDestinationFile(tagName) }
            .getOrElse {
                return@withContext ApkDownloadOutcome.Failed("Could not prepare safe download destination.")
            }
        val tempFile = File(targetFile.parentFile, "${targetFile.name}.part")

        var connection: HttpsURLConnection? = null
        try {
            connection = openValidatedHttpsConnection(asset.downloadUrl)
                ?: return@withContext ApkDownloadOutcome.Failed(
                    "Download redirect pointed outside trusted GitHub release hosts."
                )

            val responseCode = connection.responseCode
            if (responseCode != HttpURLConnection.HTTP_OK) {
                return@withContext ApkDownloadOutcome.Failed(
                    "Download failed with HTTP $responseCode."
                )
            }

            val declaredLength = connection.contentLengthLong
            val expectedTotal = if (declaredLength > 0L) declaredLength else asset.sizeBytes
            if (expectedTotal > MAX_APK_BYTES) {
                return@withContext ApkDownloadOutcome.Failed(
                    "Release APK exceeds maximum supported download size."
                )
            }

            if (tempFile.exists()) tempFile.delete()

            var downloaded = 0L
            val buffer = ByteArray(16_384)
            connection.inputStream.use { input ->
                FileOutputStream(tempFile).use { output ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        downloaded += read
                        if (downloaded > MAX_APK_BYTES) {
                            throw IOException("APK download exceeded maximum size limit.")
                        }
                        output.write(buffer, 0, read)
                        onProgress(downloaded, expectedTotal)
                    }
                    output.fd.sync()
                }
            }

            if (targetFile.exists()) targetFile.delete()
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }

            ApkDownloadOutcome.Downloaded(targetFile)
        } catch (e: CancellationException) {
            tempFile.delete()
            throw e
        } catch (_: IOException) {
            tempFile.delete()
            ApkDownloadOutcome.Failed("Network error while downloading the update.")
        } catch (_: Exception) {
            tempFile.delete()
            ApkDownloadOutcome.Failed("Could not complete update download.")
        } finally {
            connection?.disconnect()
        }
    }

    fun clearCachedApks() {
        runCatching {
            updatesDirectory().listFiles()?.forEach { it.delete() }
        }
    }

    private fun openValidatedHttpsConnection(initialUrl: String): HttpsURLConnection? {
        var currentUrl = initialUrl
        repeat(MAX_REDIRECTS + 1) {
            if (!AppLinks.isTrustedGitHubDownloadUrl(currentUrl)) return null
            val conn = (URL(currentUrl).openConnection() as? HttpsURLConnection) ?: return null
            conn.requestMethod = "GET"
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = READ_TIMEOUT_MS
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("Accept", "application/octet-stream")
            conn.setRequestProperty("User-Agent", "ShotBin-Android/${BuildConfig.VERSION_NAME}")

            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                code == HttpURLConnection.HTTP_MOVED_TEMP ||
                code == HttpURLConnection.HTTP_SEE_OTHER ||
                code == 307 || code == 308
            ) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) return null
                currentUrl = URL(URL(currentUrl), location).toString()
            } else {
                return conn
            }
        }
        return null
    }
}
