package com.ishaan.shotbin.platform.updates

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.core.net.toUri
import android.provider.Settings
import androidx.core.content.FileProvider
import com.ishaan.shotbin.BuildConfig
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

sealed interface ApkValidationResult {
    data class Valid(
        val packageName: String,
        val versionName: String,
        val versionCode: Long
    ) : ApkValidationResult

    data class Invalid(val reason: String) : ApkValidationResult
}

data class ParsedApkMetadata(
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val isDebuggable: Boolean,
    val signingCertSha256s: Set<String> = emptySet(),
    val signingHistorySha256s: Set<String> = emptySet()
)

/**
 * Validates downloaded release APKs (ZIP structure, optional SHA-256 digest, package name match,
 * newer versionCode, non-debuggable release flag, signing certificate compatibility) and prepares
 * strictly user-initiated system package installer intents via FileProvider.
 */
class ApkInstaller(
    private val context: Context,
    private val installedCertsProvider: () -> Set<String> = { readInstalledSigningCertSha256s(context) },
    private val archiveParser: (File) -> ParsedApkMetadata? = { file -> parseApkWithPackageManager(context, file) }
) {
    companion object {
        const val MIME_TYPE_APK = "application/vnd.android.package-archive"

        private val ZIP_MAGIC = byteArrayOf(0x50, 0x4B, 0x03, 0x04)

        fun parseApkWithPackageManager(context: Context, apkFile: File): ParsedApkMetadata? {
            return runCatching {
                val flags = PackageManager.PackageInfoFlags.of(
                    PackageManager.GET_SIGNING_CERTIFICATES.toLong()
                )
                val info = context.packageManager.getPackageArchiveInfo(apkFile.absolutePath, flags)
                    ?: return null
                val pkgName = info.packageName
                if (pkgName.isBlank()) return null
                val appFlags = info.applicationInfo?.flags ?: 0
                val signingInfo = info.signingInfo
                val currentSigners = signingInfo?.apkContentsSigners.orEmpty()
                    .map(::sha256HexOfBytes)
                    .toSet()
                val historySigners = if (signingInfo?.hasMultipleSigners() == false) {
                    signingInfo.signingCertificateHistory.orEmpty()
                        .map(::sha256HexOfBytes)
                        .toSet()
                } else {
                    currentSigners
                }
                ParsedApkMetadata(
                    packageName = pkgName,
                    versionName = info.versionName ?: "",
                    versionCode = info.longVersionCode,
                    isDebuggable = (appFlags and ApplicationInfo.FLAG_DEBUGGABLE) != 0,
                    signingCertSha256s = currentSigners,
                    signingHistorySha256s = historySigners
                )
            }.getOrNull()
        }

        fun readInstalledSigningCertSha256s(context: Context): Set<String> {
            return runCatching {
                val flags = PackageManager.PackageInfoFlags.of(
                    PackageManager.GET_SIGNING_CERTIFICATES.toLong()
                )
                val info = context.packageManager.getPackageInfo(context.packageName, flags)
                val signingInfo = info.signingInfo ?: return emptySet()
                val history = if (!signingInfo.hasMultipleSigners()) {
                    signingInfo.signingCertificateHistory.orEmpty()
                } else {
                    signingInfo.apkContentsSigners.orEmpty()
                }
                history.map(::sha256HexOfBytes).toSet()
            }.getOrDefault(emptySet())
        }

        private fun sha256HexOfBytes(signature: android.content.pm.Signature): String {
            val digest = MessageDigest.getInstance("SHA-256")
            return digest.digest(signature.toByteArray()).joinToString("") { "%02x".format(it) }
        }

        /**
         * Returns true when the APK signing identity is compatible with the installed app,
         * supporting both exact certificate matches and Android signing-key rotation lineage.
         */
        fun isSigningCompatible(
            installedCertSha256s: Set<String>,
            apkCurrentSha256s: Set<String>,
            apkHistorySha256s: Set<String> = apkCurrentSha256s
        ): Boolean {
            if (installedCertSha256s.isEmpty() || apkCurrentSha256s.isEmpty()) return false
            val allApkCerts = apkCurrentSha256s + apkHistorySha256s
            return allApkCerts.any { it in installedCertSha256s }
        }

        fun computeSha256Hex(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { input ->
                val buffer = ByteArray(16_384)
                while (true) {
                    val read = input.read(buffer)
                    if (read == -1) break
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }

    /**
     * Verifies a downloaded APK file thoroughly before offering installation.
     * Deletes rejected files automatically so mismatched or corrupted APKs do not linger.
     */
    fun validateApk(
        apkFile: File,
        expectedPackageName: String = context.packageName,
        installedVersionCode: Long = BuildConfig.VERSION_CODE.toLong(),
        expectedSha256Hex: String? = null,
        allowDebuggable: Boolean = false
    ): ApkValidationResult {
        if (!apkFile.exists() || !apkFile.isFile || apkFile.length() < 4L) {
            apkFile.delete()
            return ApkValidationResult.Invalid("Downloaded file is empty or missing.")
        }

        if (!hasZipMagicBytes(apkFile)) {
            apkFile.delete()
            return ApkValidationResult.Invalid("Downloaded file is not a valid APK archive.")
        }

        if (!expectedSha256Hex.isNullOrBlank()) {
            val actualHex = runCatching { computeSha256Hex(apkFile) }.getOrNull()
            val expectedBytes = expectedSha256Hex.trim().lowercase().toByteArray(Charsets.UTF_8)
            val actualBytes = actualHex?.lowercase()?.toByteArray(Charsets.UTF_8)
            if (actualBytes == null || !MessageDigest.isEqual(expectedBytes, actualBytes)) {
                apkFile.delete()
                return ApkValidationResult.Invalid(
                    "APK integrity verification failed (SHA-256 digest mismatch)."
                )
            }
        }

        val metadata = archiveParser(apkFile)
        if (metadata == null) {
            apkFile.delete()
            return ApkValidationResult.Invalid("Could not read Android package metadata from APK.")
        }

        if (metadata.packageName != expectedPackageName) {
            apkFile.delete()
            return ApkValidationResult.Invalid(
                "APK package ID (${metadata.packageName}) does not match installed ShotBin ($expectedPackageName)."
            )
        }

        if (metadata.versionCode <= installedVersionCode) {
            apkFile.delete()
            return ApkValidationResult.Invalid(
                "APK build (${metadata.versionCode}) is not newer than installed build ($installedVersionCode)."
            )
        }

        if (!allowDebuggable && metadata.isDebuggable) {
            apkFile.delete()
            return ApkValidationResult.Invalid(
                "Debug-signed APK rejected. Only signed release builds can be installed as updates."
            )
        }

        val installedCerts = installedCertsProvider()
        if (installedCerts.isNotEmpty() && metadata.signingCertSha256s.isNotEmpty()) {
            val compatible = isSigningCompatible(
                installedCertSha256s = installedCerts,
                apkCurrentSha256s = metadata.signingCertSha256s,
                apkHistorySha256s = metadata.signingHistorySha256s
            )
            if (!compatible) {
                apkFile.delete()
                return ApkValidationResult.Invalid(
                    "APK signing certificate does not match the installed ShotBin app. Update rejected to protect your data."
                )
            }
        }

        return ApkValidationResult.Valid(
            packageName = metadata.packageName,
            versionName = metadata.versionName,
            versionCode = metadata.versionCode
        )
    }

    /**
     * Checks whether this build declares `REQUEST_INSTALL_PACKAGES` for direct sideload installation.
     * Play-distributed builds intentionally omit this restricted permission and open the GitHub
     * release page or store update channel instead.
     */
    fun isDirectInstallDeclaredInManifest(): Boolean {
        return runCatching {
            val flags = PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong())
            val info = context.packageManager.getPackageInfo(context.packageName, flags)
            info.requestedPermissions?.contains(Manifest.permission.REQUEST_INSTALL_PACKAGES) == true
        }.getOrDefault(false)
    }

    fun canRequestPackageInstalls(): Boolean {
        return isDirectInstallDeclaredInManifest() &&
            runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
    }

    /**
     * Builds the Android system installer Intent using FileProvider.
     * Always opens Android's confirmation UI — never installs silently.
     */
    fun createInstallIntent(apkFile: File): Intent? {
        if (!apkFile.exists()) return null
        val authority = "${context.packageName}.fileprovider"
        val contentUri = runCatching {
            FileProvider.getUriForFile(context, authority, apkFile)
        }.getOrNull() ?: return null

        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, MIME_TYPE_APK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun createUnknownSourcesSettingsIntent(): Intent {
        return Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            "package:${context.packageName}".toUri()
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private fun hasZipMagicBytes(file: File): Boolean {
        return runCatching {
            val header = ByteArray(4)
            FileInputStream(file).use { input ->
                if (input.read(header) != 4) return false
            }
            header.contentEquals(ZIP_MAGIC)
        }.getOrDefault(false)
    }
}
