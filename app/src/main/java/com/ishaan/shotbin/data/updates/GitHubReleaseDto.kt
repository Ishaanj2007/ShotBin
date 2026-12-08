package com.ishaan.shotbin.data.updates

import org.json.JSONArray
import org.json.JSONObject

data class GitHubReleaseAssetDto(
    val name: String,
    val browserDownloadUrl: String,
    val sizeBytes: Long,
    val contentType: String?,
    val digest: String?
)

data class GitHubReleaseDto(
    val tagName: String,
    val name: String?,
    val body: String?,
    val htmlUrl: String,
    val publishedAt: String?,
    val prerelease: Boolean,
    val draft: Boolean,
    val assets: List<GitHubReleaseAssetDto>
)

object GitHubReleaseParser {

    /**
     * Parses a GitHub REST API `/releases/latest` JSON payload defensively.
     * Returns `null` if the payload is malformed or missing mandatory fields.
     */
    fun parse(rawJson: String): GitHubReleaseDto? {
        if (rawJson.isBlank()) return null
        return runCatching {
            val root = JSONObject(rawJson)
            val tagName = root.optString("tag_name", "").trim()
            val htmlUrl = root.optString("html_url", "").trim()
            if (tagName.isEmpty() || htmlUrl.isEmpty()) return null

            val name = root.optString("name", "").trim().ifEmpty { null }
            val body = root.optString("body", "").takeIf { !root.isNull("body") }?.trim()
            val publishedAt = root.optString("published_at", "").trim().ifEmpty { null }
            val prerelease = root.optBoolean("prerelease", false)
            val draft = root.optBoolean("draft", false)

            val assetsJson: JSONArray? = root.optJSONArray("assets")
            val assets = buildList {
                if (assetsJson != null) {
                    for (i in 0 until assetsJson.length()) {
                        val obj = assetsJson.optJSONObject(i) ?: continue
                        val assetName = obj.optString("name", "").trim()
                        val downloadUrl = obj.optString("browser_download_url", "").trim()
                        if (assetName.isEmpty() || downloadUrl.isEmpty()) continue
                        val size = obj.optLong("size", 0L).coerceAtLeast(0L)
                        val contentType = obj.optString("content_type", "").trim().ifEmpty { null }
                        val digest = obj.optString("digest", "").trim().ifEmpty { null }
                        add(
                            GitHubReleaseAssetDto(
                                name = assetName,
                                browserDownloadUrl = downloadUrl,
                                sizeBytes = size,
                                contentType = contentType,
                                digest = digest
                            )
                        )
                    }
                }
            }

            GitHubReleaseDto(
                tagName = tagName,
                name = name,
                body = body,
                htmlUrl = htmlUrl,
                publishedAt = publishedAt,
                prerelease = prerelease,
                draft = draft,
                assets = assets
            )
        }.getOrNull()
    }
}
