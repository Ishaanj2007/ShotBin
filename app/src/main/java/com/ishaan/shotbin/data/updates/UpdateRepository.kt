package com.ishaan.shotbin.data.updates

import com.ishaan.shotbin.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import javax.net.ssl.HttpsURLConnection

sealed interface GitHubApiResponse {
    data class Success(val release: GitHubReleaseDto) : GitHubApiResponse
    data object NoReleaseFound : GitHubApiResponse
    data class RateLimited(val resetEpochSeconds: Long?) : GitHubApiResponse
    data class ParseError(val reason: String) : GitHubApiResponse
    data class NetworkError(val reason: String) : GitHubApiResponse
}

interface GitHubReleaseService {
    suspend fun fetchLatestRelease(apiUrl: String): GitHubApiResponse
}

/**
 * Lightweight, zero-token HTTPS client for GitHub's public Releases REST API.
 * Strictly communicates only with `https://api.github.com` and sends zero user data.
 */
class HttpGitHubReleaseService : GitHubReleaseService {

    companion object {
        private const val CONNECT_TIMEOUT_MS = 12_000
        private const val READ_TIMEOUT_MS = 15_000
        private const val MAX_JSON_BYTES = 1_048_576 // 1 MiB ceiling
    }

    override suspend fun fetchLatestRelease(apiUrl: String): GitHubApiResponse =
        withContext(Dispatchers.IO) {
            if (!AppLinks.isTrustedGitHubApiUrl(apiUrl)) {
                return@withContext GitHubApiResponse.NetworkError(
                    "Invalid or untrusted update endpoint."
                )
            }

            var connection: HttpURLConnection? = null
            try {
                val url = URL(apiUrl)
                val conn = (url.openConnection() as? HttpsURLConnection)
                    ?: return@withContext GitHubApiResponse.NetworkError("HTTPS connection required.")
                connection = conn
                conn.requestMethod = "GET"
                conn.connectTimeout = CONNECT_TIMEOUT_MS
                conn.readTimeout = READ_TIMEOUT_MS
                conn.instanceFollowRedirects = false
                conn.setRequestProperty("Accept", "application/vnd.github+json")
                conn.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                conn.setRequestProperty("User-Agent", "ShotBin-Android/${BuildConfig.VERSION_NAME}")

                val statusCode = conn.responseCode
                when {
                    statusCode == HttpURLConnection.HTTP_OK -> {
                        val body = readBoundedBody(conn)
                            ?: return@withContext GitHubApiResponse.ParseError(
                                "Release response exceeded expected size."
                            )
                        val dto = GitHubReleaseParser.parse(body)
                            ?: return@withContext GitHubApiResponse.ParseError(
                                "Could not parse GitHub release metadata."
                            )
                        GitHubApiResponse.Success(dto)
                    }
                    statusCode == HttpURLConnection.HTTP_NOT_FOUND -> {
                        GitHubApiResponse.NoReleaseFound
                    }
                    statusCode == HttpURLConnection.HTTP_FORBIDDEN || statusCode == 429 -> {
                        val remaining = conn.getHeaderField("X-RateLimit-Remaining")
                        val reset = conn.getHeaderField("X-RateLimit-Reset")?.toLongOrNull()
                        if (statusCode == 429 || remaining == "0") {
                            GitHubApiResponse.RateLimited(reset)
                        } else {
                            GitHubApiResponse.NetworkError("GitHub API access temporarily unavailable ($statusCode).")
                        }
                    }
                    else -> {
                        GitHubApiResponse.NetworkError("Unexpected response from GitHub ($statusCode).")
                    }
                }
            } catch (_: IOException) {
                GitHubApiResponse.NetworkError("Could not reach GitHub. Check your internet connection.")
            } catch (_: Exception) {
                GitHubApiResponse.NetworkError("Unable to check for updates right now.")
            } finally {
                connection?.disconnect()
            }
        }

    private fun readBoundedBody(conn: HttpURLConnection): String? {
        BufferedInputStream(conn.inputStream).use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8_192)
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                total += read
                if (total > MAX_JSON_BYTES) return null
                out.write(buffer, 0, read)
            }
            return out.toString(StandardCharsets.UTF_8.name())
        }
    }
}

class UpdateRepository(
    private val service: GitHubReleaseService,
    private val preferences: UpdatePreferences,
    private val linksConfig: AppLinksConfig = AppLinks.defaultConfig
) {
    val config: AppLinksConfig get() = linksConfig

    val storedStateFlow = preferences.stateFlow

    suspend fun getStoredState(): StoredUpdateState = preferences.getSnapshot()

    suspend fun fetchLatestRelease(): GitHubApiResponse {
        if (!linksConfig.isRepositoryConfigured) {
            return GitHubApiResponse.NoReleaseFound
        }
        return service.fetchLatestRelease(linksConfig.latestReleaseApiUrl)
    }

    suspend fun saveCheckResult(checkedAtMillis: Long, update: UpdateInfo?) {
        preferences.recordSuccessfulCheck(checkedAtMillis, update)
    }

    suspend fun markNotified(tagName: String) {
        preferences.markNotified(tagName)
    }

    suspend fun markDialogPresented(tagName: String) {
        preferences.markDialogPresented(tagName)
    }

    suspend fun markDialogDismissed(tagName: String) {
        preferences.markDialogDismissed(tagName)
    }
}
