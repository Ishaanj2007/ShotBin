package com.ishaan.shotbin.domain.updates

/**
 * Semantic version representation and comparator for GitHub release tags (e.g. `v1.2.0`, `1.0.10`).
 * Never falls back to lexicographical string comparison.
 */
data class SemanticVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val preRelease: String? = null
) : Comparable<SemanticVersion> {

    val normalized: String
        get() = buildString {
            append("$major.$minor.$patch")
            if (!preRelease.isNullOrBlank()) {
                append("-$preRelease")
            }
        }

    override fun compareTo(other: SemanticVersion): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        if (patch != other.patch) return patch.compareTo(other.patch)
        return comparePreRelease(this.preRelease, other.preRelease)
    }

    private fun comparePreRelease(a: String?, b: String?): Int {
        val leftText = a?.takeIf { it.isNotBlank() } ?: return if (b.isNullOrBlank()) 0 else 1
        val rightText = b?.takeIf { it.isNotBlank() } ?: return -1

        val aParts = leftText.split('.')
        val bParts = rightText.split('.')
        val len = maxOf(aParts.size, bParts.size)
        for (i in 0 until len) {
            val left = aParts.getOrNull(i) ?: return -1
            val right = bParts.getOrNull(i) ?: return 1
            val leftNum = left.toLongOrNull()
            val rightNum = right.toLongOrNull()
            val cmp = when {
                leftNum != null && rightNum != null -> leftNum.compareTo(rightNum)
                leftNum != null -> -1
                rightNum != null -> 1
                else -> left.compareTo(right)
            }
            if (cmp != 0) return cmp
        }
        return 0
    }
}

object VersionComparator {

    private val SEMVER_REGEX = Regex(
        pattern = """^[vV]?(\d+)(?:\.(\d+))?(?:\.(\d+))?(?:-([0-9A-Za-z.-]+))?(?:\+[0-9A-Za-z.-]+)?$"""
    )

    /**
     * Parses a semantic version string, normalizing an optional leading `v` or `V`.
     * Returns `null` if the string cannot be parsed reliably.
     */
    fun parse(raw: String?): SemanticVersion? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        val match = SEMVER_REGEX.matchEntire(trimmed) ?: return null
        val major = match.groupValues[1].toIntOrNull() ?: return null
        val minor = match.groupValues[2].ifEmpty { "0" }.toIntOrNull() ?: return null
        val patch = match.groupValues[3].ifEmpty { "0" }.toIntOrNull() ?: return null
        val pre = match.groupValues[4].ifEmpty { null }
        return SemanticVersion(major = major, minor = minor, patch = patch, preRelease = pre)
    }

    /**
     * Returns `true` strictly when [remoteTag] and [installedVersion] both parse cleanly
     * as semantic versions AND [remoteTag] is strictly newer than [installedVersion].
     */
    fun isNewer(remoteTag: String?, installedVersion: String?): Boolean {
        val remote = parse(remoteTag) ?: return false
        val installed = parse(installedVersion) ?: return false
        return remote > installed
    }
}
