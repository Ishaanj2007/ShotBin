package com.ishaan.shotbin.data.updates

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.shotBinUpdatesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "shotbin_updates"
)

@Immutable
data class StoredUpdateState(
    val lastCheckEpochMillis: Long = 0L,
    val lastDiscoveredTag: String? = null,
    val lastNotifiedTag: String? = null,
    val lastPresentedDialogTag: String? = null,
    val lastDismissedDialogTag: String? = null,
    val cachedUpdate: UpdateInfo? = null
)

/**
 * Persists update check timestamps, cached discovered release metadata, and once-per-release
 * notification/dialog markers in a dedicated DataStore separate from user screenshot preferences.
 */
class UpdatePreferences(private val dataStore: DataStore<Preferences>) {

    constructor(context: Context) : this(context.shotBinUpdatesDataStore)

    private object Keys {
        val LAST_CHECK_MILLIS = longPreferencesKey("last_check_millis")
        val LAST_DISCOVERED_TAG = stringPreferencesKey("last_discovered_tag")
        val LAST_NOTIFIED_TAG = stringPreferencesKey("last_notified_tag")
        val LAST_PRESENTED_DIALOG_TAG = stringPreferencesKey("last_presented_dialog_tag")
        val LAST_DISMISSED_DIALOG_TAG = stringPreferencesKey("last_dismissed_dialog_tag")

        val CACHED_VERSION_NAME = stringPreferencesKey("cached_version_name")
        val CACHED_RELEASE_NAME = stringPreferencesKey("cached_release_name")
        val CACHED_RELEASE_NOTES = stringPreferencesKey("cached_release_notes")
        val CACHED_RELEASE_URL = stringPreferencesKey("cached_release_url")
        val CACHED_PUBLISHED_AT = stringPreferencesKey("cached_published_at")
        val CACHED_APK_NAME = stringPreferencesKey("cached_apk_name")
        val CACHED_APK_URL = stringPreferencesKey("cached_apk_url")
        val CACHED_APK_SIZE = longPreferencesKey("cached_apk_size")
        val CACHED_APK_SHA256 = stringPreferencesKey("cached_apk_sha256")
    }

    val stateFlow: Flow<StoredUpdateState> = dataStore.data.map { prefs ->
        val tag = prefs[Keys.LAST_DISCOVERED_TAG]
        val version = prefs[Keys.CACHED_VERSION_NAME]
        val url = prefs[Keys.CACHED_RELEASE_URL]
        val cachedUpdate = if (!tag.isNullOrBlank() && !version.isNullOrBlank() && !url.isNullOrBlank()) {
            val apkName = prefs[Keys.CACHED_APK_NAME]
            val apkUrl = prefs[Keys.CACHED_APK_URL]
            val asset = if (!apkName.isNullOrBlank() && !apkUrl.isNullOrBlank()) {
                UpdateAsset(
                    name = apkName,
                    downloadUrl = apkUrl,
                    sizeBytes = prefs[Keys.CACHED_APK_SIZE] ?: 0L,
                    sha256Digest = prefs[Keys.CACHED_APK_SHA256]
                )
            } else {
                null
            }
            UpdateInfo(
                tagName = tag,
                normalizedVersion = version,
                releaseName = prefs[Keys.CACHED_RELEASE_NAME] ?: "ShotBin $version",
                releaseNotes = prefs[Keys.CACHED_RELEASE_NOTES] ?: "",
                releaseUrl = url,
                publishedAtIso = prefs[Keys.CACHED_PUBLISHED_AT],
                apkAsset = asset
            )
        } else {
            null
        }

        StoredUpdateState(
            lastCheckEpochMillis = prefs[Keys.LAST_CHECK_MILLIS] ?: 0L,
            lastDiscoveredTag = tag,
            lastNotifiedTag = prefs[Keys.LAST_NOTIFIED_TAG],
            lastPresentedDialogTag = prefs[Keys.LAST_PRESENTED_DIALOG_TAG],
            lastDismissedDialogTag = prefs[Keys.LAST_DISMISSED_DIALOG_TAG],
            cachedUpdate = cachedUpdate
        )
    }

    suspend fun getSnapshot(): StoredUpdateState = stateFlow.first()

    suspend fun recordSuccessfulCheck(checkedAtMillis: Long, update: UpdateInfo?) {
        dataStore.edit { prefs ->
            prefs[Keys.LAST_CHECK_MILLIS] = checkedAtMillis
            if (update != null) {
                prefs[Keys.LAST_DISCOVERED_TAG] = update.tagName
                prefs[Keys.CACHED_VERSION_NAME] = update.normalizedVersion
                prefs[Keys.CACHED_RELEASE_NAME] = update.releaseName
                prefs[Keys.CACHED_RELEASE_NOTES] = update.releaseNotes
                prefs[Keys.CACHED_RELEASE_URL] = update.releaseUrl
                if (update.publishedAtIso != null) {
                    prefs[Keys.CACHED_PUBLISHED_AT] = update.publishedAtIso
                } else {
                    prefs.remove(Keys.CACHED_PUBLISHED_AT)
                }
                if (update.apkAsset != null) {
                    prefs[Keys.CACHED_APK_NAME] = update.apkAsset.name
                    prefs[Keys.CACHED_APK_URL] = update.apkAsset.downloadUrl
                    prefs[Keys.CACHED_APK_SIZE] = update.apkAsset.sizeBytes
                    if (update.apkAsset.sha256Digest != null) {
                        prefs[Keys.CACHED_APK_SHA256] = update.apkAsset.sha256Digest
                    } else {
                        prefs.remove(Keys.CACHED_APK_SHA256)
                    }
                } else {
                    prefs.remove(Keys.CACHED_APK_NAME)
                    prefs.remove(Keys.CACHED_APK_URL)
                    prefs.remove(Keys.CACHED_APK_SIZE)
                    prefs.remove(Keys.CACHED_APK_SHA256)
                }
            } else {
                prefs.remove(Keys.LAST_DISCOVERED_TAG)
                prefs.remove(Keys.CACHED_VERSION_NAME)
                prefs.remove(Keys.CACHED_RELEASE_NAME)
                prefs.remove(Keys.CACHED_RELEASE_NOTES)
                prefs.remove(Keys.CACHED_RELEASE_URL)
                prefs.remove(Keys.CACHED_PUBLISHED_AT)
                prefs.remove(Keys.CACHED_APK_NAME)
                prefs.remove(Keys.CACHED_APK_URL)
                prefs.remove(Keys.CACHED_APK_SIZE)
                prefs.remove(Keys.CACHED_APK_SHA256)
            }
        }
    }

    suspend fun markNotified(tagName: String) {
        dataStore.edit { it[Keys.LAST_NOTIFIED_TAG] = tagName }
    }

    suspend fun markDialogPresented(tagName: String) {
        dataStore.edit { it[Keys.LAST_PRESENTED_DIALOG_TAG] = tagName }
    }

    suspend fun markDialogDismissed(tagName: String) {
        dataStore.edit {
            it[Keys.LAST_DISMISSED_DIALOG_TAG] = tagName
            it[Keys.LAST_PRESENTED_DIALOG_TAG] = tagName
        }
    }
}
