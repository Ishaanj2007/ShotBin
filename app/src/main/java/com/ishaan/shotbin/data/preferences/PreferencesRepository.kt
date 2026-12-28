package com.ishaan.shotbin.data.preferences

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.ishaan.shotbin.domain.CustomPathValidationResult
import com.ishaan.shotbin.domain.DetectionWatermarkState
import com.ishaan.shotbin.domain.FolderMatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.shotBinDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "shotbin_preferences"
)

enum class DeletionMode {
    /** Uses Android MediaStore.createTrashRequest (30-day system undo recovery). */
    MOVE_TO_TRASH,
    /** Uses Android MediaStore.createDeleteRequest (permanent deletion after confirmation). */
    PERMANENT_DELETE
}

/**
 * Controls what ShotBin does when the 5-second screenshot decision popup expires without
 * user interaction. Automatic immediate deletion is intentionally not supported.
 */
enum class PopupTimeoutBehaviour(
    val storedValue: String,
    val label: String,
    val description: String
) {
    KEEP(
        storedValue = "KEEP",
        label = "Keep Screenshot",
        description = "No action = Keep. Your screenshot stays safe."
    ),
    APPLY_DEFAULT_TIMER(
        storedValue = "APPLY_DEFAULT_TIMER",
        label = "Apply Default Timer",
        description = "No action = Apply your default timer."
    );

    companion object {
        val DEFAULT: PopupTimeoutBehaviour = KEEP

        fun fromStoredValue(raw: String?): PopupTimeoutBehaviour {
            if (raw.isNullOrBlank()) return DEFAULT
            val normalized = raw.trim().uppercase()
            return entries.firstOrNull {
                it.storedValue.equals(normalized, ignoreCase = true) ||
                    it.name.equals(normalized, ignoreCase = true)
            } ?: DEFAULT
        }
    }
}

enum class ItemsDeletedCountingRule(
    val label: String,
    val description: String
) {
    /** Counts an item toward Items Deleted once confirmed moved to Android Trash (default). */
    ON_ANDROID_TRASH(
        label = "When moved to Android Trash",
        description = "Items count as deleted once confirmed moved to Android Trash. Storage Reclaimed still counts only permanent removal."
    ),
    /** Counts an item toward Items Deleted only after confirmed permanent deletion. */
    ON_PERMANENT_DELETE(
        label = "Only after permanent deletion",
        description = "Items count as deleted only after permanent removal is confirmed on your device."
    )
}

enum class SwipeAction(val label: String) {
    KEEP("Keep"),
    DELETE("Delete"),
    CHANGE_TIMER("Change timer"),
    NONE("Off")
}

enum class ThemePreset(
    val displayName: String,
    val subtitle: String,
    val isDefault: Boolean = false,
    val isDynamic: Boolean = false
) {
    LAVENDER_PULSE(
        displayName = "Lavender Pulse",
        subtitle = "Calm violet & soft lilac",
        isDefault = true
    ),
    OCEAN_MIST(
        displayName = "Ocean Mist",
        subtitle = "Fresh teal & deep aqua"
    ),
    PEACH_EMBER(
        displayName = "Peach Ember",
        subtitle = "Warm terracotta & peach"
    ),
    SAKURA_BLOOM(
        displayName = "Sakura Bloom",
        subtitle = "Soft rose & muted berry"
    ),
    MINT_GROVE(
        displayName = "Mint Grove",
        subtitle = "Botanical sage & mint"
    ),
    SOLAR_CITRUS(
        displayName = "Solar Citrus",
        subtitle = "Golden amber & warm citrus"
    ),
    MATERIAL_YOU(
        displayName = "Material You",
        subtitle = "Matches your wallpaper",
        isDynamic = true
    );

    companion object {
        fun fromStoredValue(raw: String?): ThemePreset {
            if (raw.isNullOrBlank()) return LAVENDER_PULSE
            return runCatching { valueOf(raw) }.getOrDefault(LAVENDER_PULSE)
        }
    }
}

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark");

    companion object {
        fun fromStoredValue(raw: String?): ThemeMode {
            if (raw.isNullOrBlank()) return SYSTEM
            return runCatching { valueOf(raw) }.getOrDefault(SYSTEM)
        }
    }
}

@Immutable
data class ThemePreferences(
    val preset: ThemePreset = ThemePreset.LAVENDER_PULSE,
    val mode: ThemeMode = ThemeMode.SYSTEM
)

enum class ViewMode(val label: String) {
    LIST("List"),
    GRID("Grid"),
    SWIPE("Swipe")
}

object TimerPresets {
    const val MIN_DURATION_MILLIS: Long = 60_000L
    const val FIFTEEN_MINUTES_MILLIS: Long = 15L * 60_000L
    const val THIRTY_MINUTES_MILLIS: Long = 30L * 60_000L
    const val ONE_HOUR_MILLIS: Long = 60L * 60L * 1000L
    const val THREE_HOURS_MILLIS: Long = 3L * ONE_HOUR_MILLIS
    const val SIX_HOURS_MILLIS: Long = 6L * ONE_HOUR_MILLIS
    const val TWELVE_HOURS_MILLIS: Long = 12L * ONE_HOUR_MILLIS
    const val TWENTY_FOUR_HOURS_MILLIS: Long = 24L * 60L * 60L * 1000L
    const val TWO_DAYS_MILLIS: Long = 2L * TWENTY_FOUR_HOURS_MILLIS
    const val THREE_DAYS_MILLIS: Long = 3L * TWENTY_FOUR_HOURS_MILLIS
    const val SEVEN_DAYS_MILLIS: Long = 7L * 24L * 60L * 60L * 1000L
    const val FOURTEEN_DAYS_MILLIS: Long = 14L * TWENTY_FOUR_HOURS_MILLIS
    const val THIRTY_DAYS_MILLIS: Long = 30L * TWENTY_FOUR_HOURS_MILLIS

    const val MAX_CUSTOM_DAYS = 90
    const val MAX_CUSTOM_HOURS = 23
    const val MAX_CUSTOM_MINUTES = 55
    const val CUSTOM_MINUTE_STEP = 5
    const val MAX_PRESET_NAME_LENGTH = 24
    const val MAX_DURATION_MILLIS: Long =
        ((MAX_CUSTOM_DAYS * 24L + MAX_CUSTOM_HOURS) * 60L + MAX_CUSTOM_MINUTES) * MIN_DURATION_MILLIS
    const val DEFAULT_BUILTIN_PRESET_ID = "everyday"

    data class Preset(val label: String, val durationMillis: Long)

    @Immutable
    data class TimerCombinationPreset(
        val id: String,
        val name: String,
        val timer1Millis: Long,
        val timer2Millis: Long,
        val timer3Millis: Long,
        val isCustom: Boolean = false
    ) {
        val durations: List<Long> get() = listOf(timer1Millis, timer2Millis, timer3Millis)
    }

    sealed interface CustomValidationResult {
        data class Valid(
            val normalizedName: String,
            val timer1Millis: Long,
            val timer2Millis: Long,
            val timer3Millis: Long
        ) : CustomValidationResult
        data class Invalid(val reason: String) : CustomValidationResult
    }

    val builtInCombinations: List<TimerCombinationPreset> = listOf(
        TimerCombinationPreset(
            id = "quick_cleanup",
            name = "Quick Cleanup",
            timer1Millis = FIFTEEN_MINUTES_MILLIS,
            timer2Millis = ONE_HOUR_MILLIS,
            timer3Millis = SIX_HOURS_MILLIS
        ),
        TimerCombinationPreset(
            id = "everyday",
            name = "Everyday",
            timer1Millis = ONE_HOUR_MILLIS,
            timer2Millis = SIX_HOURS_MILLIS,
            timer3Millis = TWENTY_FOUR_HOURS_MILLIS
        ),
        TimerCombinationPreset(
            id = "extended",
            name = "Extended",
            timer1Millis = SIX_HOURS_MILLIS,
            timer2Millis = TWENTY_FOUR_HOURS_MILLIS,
            timer3Millis = THREE_DAYS_MILLIS
        ),
        TimerCombinationPreset(
            id = "long_term",
            name = "Long-Term",
            timer1Millis = TWENTY_FOUR_HOURS_MILLIS,
            timer2Millis = SEVEN_DAYS_MILLIS,
            timer3Millis = THIRTY_DAYS_MILLIS
        )
    )

    val defaultCombination: TimerCombinationPreset =
        builtInCombinations.first { it.id == DEFAULT_BUILTIN_PRESET_ID }

    val standardPresets: List<Preset> = defaultCombination.durations.map {
        Preset(formatDuration(it), it)
    }

    fun allCombinations(customPresets: List<TimerCombinationPreset>): List<TimerCombinationPreset> =
        builtInCombinations + customPresets

    fun resolveActiveCombination(
        selectedId: String?,
        customPresets: List<TimerCombinationPreset>
    ): TimerCombinationPreset {
        val migratedId = when (selectedId) {
            "preset_1" -> "everyday"
            "preset_2" -> "extended"
            "preset_3" -> "long_term"
            "preset_4" -> "quick_cleanup"
            else -> selectedId
        }
        if (!migratedId.isNullOrBlank()) {
            allCombinations(customPresets).firstOrNull { it.id == migratedId }?.let { return it }
        }
        return defaultCombination
    }

    fun presetsForCombination(combination: TimerCombinationPreset): List<Preset> =
        combination.durations.map { Preset(formatDuration(it), it) }

    fun validateCustomCombination(
        name: String,
        timer1Millis: Long,
        timer2Millis: Long,
        timer3Millis: Long,
        existingCustomPresets: List<TimerCombinationPreset>,
        editingId: String? = null
    ): CustomValidationResult {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            return CustomValidationResult.Invalid("Preset name cannot be empty.")
        }
        if (trimmed.length > MAX_PRESET_NAME_LENGTH) {
            return CustomValidationResult.Invalid("Preset name must be $MAX_PRESET_NAME_LENGTH characters or fewer.")
        }
        val durations = listOf(timer1Millis, timer2Millis, timer3Millis)
        if (durations.any { it < MIN_DURATION_MILLIS || it > MAX_DURATION_MILLIS }) {
            return CustomValidationResult.Invalid("Each timer must be between 1 minute and 90 days.")
        }
        if (!(timer1Millis < timer2Millis && timer2Millis < timer3Millis)) {
            return CustomValidationResult.Invalid("Short, Medium, and Long durations must be strictly ascending without duplicates.")
        }
        val conflict = allCombinations(existingCustomPresets).any { preset ->
            preset.id != editingId && preset.name.equals(trimmed, ignoreCase = true)
        }
        if (conflict) {
            return CustomValidationResult.Invalid("A timer preset with that name already exists.")
        }
        return CustomValidationResult.Valid(trimmed, timer1Millis, timer2Millis, timer3Millis)
    }

    fun encodeCustomCombinations(presets: List<TimerCombinationPreset>): String {
        if (presets.isEmpty()) return ""
        return presets.joinToString("\n") { preset ->
            val encodedName = java.net.URLEncoder.encode(preset.name, "UTF-8")
            "${preset.id}|${preset.timer1Millis}|${preset.timer2Millis}|${preset.timer3Millis}|$encodedName"
        }
    }

    fun decodeCustomCombinations(raw: String?): List<TimerCombinationPreset> {
        if (raw.isNullOrBlank()) return emptyList()
        val seenIds = hashSetOf<String>()
        return raw.lineSequence()
            .mapNotNull { line ->
                val parts = line.split("|", limit = 5)
                if (parts.size != 5) return@mapNotNull null
                val id = parts[0].trim()
                val t1 = parts[1].toLongOrNull() ?: return@mapNotNull null
                val t2 = parts[2].toLongOrNull() ?: return@mapNotNull null
                val t3 = parts[3].toLongOrNull() ?: return@mapNotNull null
                val name = runCatching { java.net.URLDecoder.decode(parts[4], "UTF-8") }.getOrNull()?.trim()
                if (id.isEmpty() || !id.startsWith("custom_") || name.isNullOrEmpty()) return@mapNotNull null
                if (listOf(t1, t2, t3).any { it !in MIN_DURATION_MILLIS..MAX_DURATION_MILLIS }) return@mapNotNull null
                if (!seenIds.add(id)) return@mapNotNull null
                TimerCombinationPreset(
                    id = id,
                    name = name.take(MAX_PRESET_NAME_LENGTH),
                    timer1Millis = t1,
                    timer2Millis = t2,
                    timer3Millis = t3,
                    isCustom = true
                )
            }
            .toList()
    }

    fun formatDuration(durationMillis: Long): String {
        val totalMinutes = (durationMillis / MIN_DURATION_MILLIS).coerceAtLeast(1L)
        if (totalMinutes < 60L) return "${totalMinutes}m"
        if (totalMinutes <= 48L * 60L && totalMinutes % 60L == 0L) {
            return "${totalMinutes / 60L}h"
        }
        val days = totalMinutes / (60L * 24L)
        val hours = (totalMinutes % (60L * 24L)) / 60L
        val minutes = totalMinutes % 60L
        return buildString {
            if (days > 0) append("${days}d ")
            if (hours > 0) append("${hours}h ")
            if (minutes > 0 || (days == 0L && hours == 0L)) append("${minutes}m")
        }.trim()
    }
}

sealed interface CustomTimerSaveOutcome {
    data class Saved(val preset: TimerPresets.TimerCombinationPreset) : CustomTimerSaveOutcome
    data class Invalid(val reason: String) : CustomTimerSaveOutcome
}

sealed interface CustomPathSaveOutcome {
    data class Saved(val displayPath: String, val normalizedKey: String) : CustomPathSaveOutcome
    data class Duplicate(val existingPath: String) : CustomPathSaveOutcome
    data class Invalid(val reason: String) : CustomPathSaveOutcome
    data class Failed(val reason: String) : CustomPathSaveOutcome
}

@Immutable
data class UserPreferences(
    val onboardingCompleted: Boolean = false,
    val defaultTimerMillis: Long = TimerPresets.TWENTY_FOUR_HOURS_MILLIS,
    val selectedTimerPresetId: String = TimerPresets.DEFAULT_BUILTIN_PRESET_ID,
    val customTimerPresets: List<TimerPresets.TimerCombinationPreset> = emptyList(),
    val deletionMode: DeletionMode = DeletionMode.MOVE_TO_TRASH,
    val itemsDeletedCountingRule: ItemsDeletedCountingRule = ItemsDeletedCountingRule.ON_ANDROID_TRASH,
    val swipeRightAction: SwipeAction = SwipeAction.KEEP,
    val swipeLeftAction: SwipeAction = SwipeAction.DELETE,
    val themePreset: ThemePreset = ThemePreset.LAVENDER_PULSE,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val useDynamicColor: Boolean = false,
    val customFolders: Set<String> = emptySet(),
    val anonymousCrashDiagnosticsEnabled: Boolean = false,
    val viewMode: ViewMode = ViewMode.LIST,
    val popupCenterXFraction: Float? = null,
    val popupCenterYFraction: Float? = null,
    val quickRingCenterXFraction: Float? = null,
    val quickRingCenterYFraction: Float? = null,
    val baselineScanCompleted: Boolean = false,
    val lastSuccessfulScanMillis: Long = 0L,
    val highestKnownMediaStoreId: Long = 0L,
    val inboxGuideDismissed: Boolean = false,
    val savedGuideDismissed: Boolean = false,
    val trashGuideDismissed: Boolean = false,
    val communityPromptDismissed: Boolean = false,
    val overlayLayoutStyle: OverlayLayoutStyle = OverlayLayoutStyle.DEFAULT,
    val popupTimeoutBehaviour: PopupTimeoutBehaviour = PopupTimeoutBehaviour.DEFAULT
) {
    val activeTimerCombination: TimerPresets.TimerCombinationPreset
        get() = TimerPresets.resolveActiveCombination(selectedTimerPresetId, customTimerPresets)

    val themePreferences: ThemePreferences
        get() = ThemePreferences(preset = themePreset, mode = themeMode)

    val hasSavedPopupPosition: Boolean
        get() = popupCenterXFraction != null && popupCenterYFraction != null

    val hasSavedQuickRingPosition: Boolean
        get() = quickRingCenterXFraction != null && quickRingCenterYFraction != null

    fun popupPositionFor(style: OverlayLayoutStyle): Pair<Float?, Float?> =
        if (style == OverlayLayoutStyle.QUICK_RING) {
            quickRingCenterXFraction to quickRingCenterYFraction
        } else {
            popupCenterXFraction to popupCenterYFraction
        }

    val detectionWatermark: DetectionWatermarkState
        get() = DetectionWatermarkState(
            baselineCompleted = baselineScanCompleted,
            lastSuccessfulScanMillis = lastSuccessfulScanMillis,
            highestKnownMediaStoreId = highestKnownMediaStoreId
        )
}

class PreferencesRepository(private val dataStore: DataStore<Preferences>) {

    constructor(context: Context) : this(context.shotBinDataStore)

    internal object Keys {
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val DEFAULT_TIMER_MILLIS = longPreferencesKey("default_timer_millis")
        val SELECTED_TIMER_PRESET_ID = stringPreferencesKey("selected_timer_combination_id")
        val CUSTOM_TIMER_PRESETS = stringPreferencesKey("custom_timer_combinations")
        val DELETION_MODE = stringPreferencesKey("deletion_mode")
        val ITEMS_DELETED_COUNTING_RULE = stringPreferencesKey("items_deleted_counting_rule")
        val SWIPE_RIGHT = stringPreferencesKey("swipe_right_action")
        val SWIPE_LEFT = stringPreferencesKey("swipe_left_action")
        val THEME_PRESET = stringPreferencesKey("theme_preset")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val USE_DYNAMIC_COLOR = booleanPreferencesKey("use_dynamic_color")
        val CUSTOM_FOLDERS = stringSetPreferencesKey("custom_folders")
        val ANON_CRASH_DIAG = booleanPreferencesKey("anonymous_crash_diagnostics")
        val VIEW_MODE = stringPreferencesKey("view_mode")
        val POPUP_CENTER_X_FRACTION = floatPreferencesKey("popup_center_x_fraction")
        val POPUP_CENTER_Y_FRACTION = floatPreferencesKey("popup_center_y_fraction")
        val QUICK_RING_CENTER_X_FRACTION = floatPreferencesKey("quick_ring_center_x_fraction")
        val QUICK_RING_CENTER_Y_FRACTION = floatPreferencesKey("quick_ring_center_y_fraction")
        val BASELINE_SCAN_COMPLETED = booleanPreferencesKey("baseline_scan_completed")
        val LAST_SUCCESSFUL_SCAN_MILLIS = longPreferencesKey("last_successful_scan_millis")
        val HIGHEST_KNOWN_MEDIA_STORE_ID = longPreferencesKey("highest_known_media_store_id")
        val INBOX_GUIDE_DISMISSED = booleanPreferencesKey("inbox_guide_dismissed")
        val SAVED_GUIDE_DISMISSED = booleanPreferencesKey("saved_guide_dismissed")
        val TRASH_GUIDE_DISMISSED = booleanPreferencesKey("trash_guide_dismissed")
        val COMMUNITY_PROMPT_DISMISSED = booleanPreferencesKey("community_prompt_dismissed")
        val OVERLAY_LAYOUT_STYLE = stringPreferencesKey("overlay_layout_style")
        val POPUP_TIMEOUT_BEHAVIOUR = stringPreferencesKey("popup_timeout_behaviour")
    }

    val preferencesFlow: Flow<UserPreferences> = dataStore.data
        .catch { err ->
            if (err is IOException) {
                emit(androidx.datastore.preferences.core.emptyPreferences())
            } else {
                throw err
            }
        }
        .map { prefs ->
            val resolvedPreset = resolveStoredThemePreset(
                rawPreset = prefs[Keys.THEME_PRESET],
                legacyDynamicFlag = prefs[Keys.USE_DYNAMIC_COLOR]
            )
            val customTimers = TimerPresets.decodeCustomCombinations(prefs[Keys.CUSTOM_TIMER_PRESETS])
            val resolvedTimerMillis = (prefs[Keys.DEFAULT_TIMER_MILLIS]
                ?: TimerPresets.TWENTY_FOUR_HOURS_MILLIS).coerceAtLeast(TimerPresets.MIN_DURATION_MILLIS)
            val resolvedCombination = TimerPresets.resolveActiveCombination(
                selectedId = prefs[Keys.SELECTED_TIMER_PRESET_ID],
                customPresets = customTimers
            )
            UserPreferences(
                onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
                defaultTimerMillis = resolvedTimerMillis,
                selectedTimerPresetId = resolvedCombination.id,
                customTimerPresets = customTimers,
            deletionMode = prefs[Keys.DELETION_MODE]
                ?.let { runCatching { DeletionMode.valueOf(it) }.getOrNull() }
                ?: DeletionMode.MOVE_TO_TRASH,
            itemsDeletedCountingRule = prefs[Keys.ITEMS_DELETED_COUNTING_RULE]
                ?.let { runCatching { ItemsDeletedCountingRule.valueOf(it) }.getOrNull() }
                ?: ItemsDeletedCountingRule.ON_ANDROID_TRASH,
            swipeRightAction = prefs[Keys.SWIPE_RIGHT]
                ?.let { runCatching { SwipeAction.valueOf(it) }.getOrNull() }
                ?: SwipeAction.KEEP,
            swipeLeftAction = prefs[Keys.SWIPE_LEFT]
                ?.let { runCatching { SwipeAction.valueOf(it) }.getOrNull() }
                ?: SwipeAction.DELETE,
            themePreset = resolvedPreset,
            themeMode = ThemeMode.fromStoredValue(prefs[Keys.THEME_MODE]),
            useDynamicColor = resolvedPreset == ThemePreset.MATERIAL_YOU,
            customFolders = prefs[Keys.CUSTOM_FOLDERS] ?: emptySet(),
            anonymousCrashDiagnosticsEnabled = prefs[Keys.ANON_CRASH_DIAG] ?: false,
            viewMode = prefs[Keys.VIEW_MODE]
                ?.let { runCatching { ViewMode.valueOf(it) }.getOrNull() }
                ?: ViewMode.LIST,
            popupCenterXFraction = prefs[Keys.POPUP_CENTER_X_FRACTION]?.coerceIn(0f, 1f),
            popupCenterYFraction = prefs[Keys.POPUP_CENTER_Y_FRACTION]?.coerceIn(0f, 1f),
            quickRingCenterXFraction = prefs[Keys.QUICK_RING_CENTER_X_FRACTION]?.coerceIn(0f, 1f),
            quickRingCenterYFraction = prefs[Keys.QUICK_RING_CENTER_Y_FRACTION]?.coerceIn(0f, 1f),
            baselineScanCompleted = prefs[Keys.BASELINE_SCAN_COMPLETED] ?: false,
            lastSuccessfulScanMillis = prefs[Keys.LAST_SUCCESSFUL_SCAN_MILLIS] ?: 0L,
            highestKnownMediaStoreId = prefs[Keys.HIGHEST_KNOWN_MEDIA_STORE_ID] ?: 0L,
            inboxGuideDismissed = prefs[Keys.INBOX_GUIDE_DISMISSED] ?: false,
            savedGuideDismissed = prefs[Keys.SAVED_GUIDE_DISMISSED] ?: false,
            trashGuideDismissed = prefs[Keys.TRASH_GUIDE_DISMISSED] ?: false,
            communityPromptDismissed = prefs[Keys.COMMUNITY_PROMPT_DISMISSED] ?: false,
            overlayLayoutStyle = OverlayLayoutStyle.fromStoredValue(prefs[Keys.OVERLAY_LAYOUT_STYLE]),
            popupTimeoutBehaviour = PopupTimeoutBehaviour.fromStoredValue(prefs[Keys.POPUP_TIMEOUT_BEHAVIOUR])
        )
    }

    val themePreferencesFlow: Flow<ThemePreferences> = preferencesFlow.map { it.themePreferences }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        dataStore.edit { it[Keys.ONBOARDING_COMPLETED] = completed }
    }

    suspend fun setDefaultTimerMillis(durationMillis: Long) {
        val safeMillis = durationMillis.coerceIn(
            TimerPresets.MIN_DURATION_MILLIS,
            TimerPresets.MAX_DURATION_MILLIS
        )
        dataStore.edit { prefs ->
            prefs[Keys.DEFAULT_TIMER_MILLIS] = safeMillis
        }
    }

    suspend fun selectTimerPreset(preset: TimerPresets.TimerCombinationPreset) {
        dataStore.edit { prefs ->
            prefs[Keys.SELECTED_TIMER_PRESET_ID] = preset.id
            val currentDefault = prefs[Keys.DEFAULT_TIMER_MILLIS] ?: TimerPresets.TWENTY_FOUR_HOURS_MILLIS
            if (currentDefault !in preset.durations) {
                prefs[Keys.DEFAULT_TIMER_MILLIS] = preset.timer2Millis
            }
        }
    }

    suspend fun saveCustomTimerPreset(
        editingId: String? = null,
        name: String,
        timer1Millis: Long,
        timer2Millis: Long,
        timer3Millis: Long,
        selectAsDefault: Boolean = false
    ): CustomTimerSaveOutcome {
        var outcome: CustomTimerSaveOutcome = CustomTimerSaveOutcome.Invalid("Unable to save preset.")
        dataStore.edit { prefs ->
            val current = TimerPresets.decodeCustomCombinations(prefs[Keys.CUSTOM_TIMER_PRESETS])
            when (
                val validation = TimerPresets.validateCustomCombination(
                    name = name,
                    timer1Millis = timer1Millis,
                    timer2Millis = timer2Millis,
                    timer3Millis = timer3Millis,
                    existingCustomPresets = current,
                    editingId = editingId
                )
            ) {
                is TimerPresets.CustomValidationResult.Invalid -> {
                    outcome = CustomTimerSaveOutcome.Invalid(validation.reason)
                }
                is TimerPresets.CustomValidationResult.Valid -> {
                    val presetId = if (!editingId.isNullOrBlank() && editingId.startsWith("custom_")) {
                        editingId
                    } else {
                        "custom_${java.util.UUID.randomUUID().toString().replace("-", "").take(12)}"
                    }
                    val savedItem = TimerPresets.TimerCombinationPreset(
                        id = presetId,
                        name = validation.normalizedName,
                        timer1Millis = validation.timer1Millis,
                        timer2Millis = validation.timer2Millis,
                        timer3Millis = validation.timer3Millis,
                        isCustom = true
                    )
                    val updatedList = if (current.any { it.id == presetId }) {
                        current.map { if (it.id == presetId) savedItem else it }
                    } else {
                        current + savedItem
                    }
                    prefs[Keys.CUSTOM_TIMER_PRESETS] = TimerPresets.encodeCustomCombinations(updatedList)
                    if (selectAsDefault || prefs[Keys.SELECTED_TIMER_PRESET_ID] == presetId) {
                        prefs[Keys.SELECTED_TIMER_PRESET_ID] = presetId
                        prefs[Keys.DEFAULT_TIMER_MILLIS] = savedItem.timer2Millis
                    }
                    outcome = CustomTimerSaveOutcome.Saved(savedItem)
                }
            }
        }
        return outcome
    }

    suspend fun deleteCustomTimerPreset(presetId: String) {
        if (!presetId.startsWith("custom_")) return
        dataStore.edit { prefs ->
            val current = TimerPresets.decodeCustomCombinations(prefs[Keys.CUSTOM_TIMER_PRESETS])
            val updated = current.filterNot { it.id == presetId }
            if (updated.isEmpty()) {
                prefs.remove(Keys.CUSTOM_TIMER_PRESETS)
            } else {
                prefs[Keys.CUSTOM_TIMER_PRESETS] = TimerPresets.encodeCustomCombinations(updated)
            }
            if (prefs[Keys.SELECTED_TIMER_PRESET_ID] == presetId) {
                prefs[Keys.SELECTED_TIMER_PRESET_ID] = TimerPresets.DEFAULT_BUILTIN_PRESET_ID
                prefs[Keys.DEFAULT_TIMER_MILLIS] = TimerPresets.TWENTY_FOUR_HOURS_MILLIS
            }
        }
    }

    suspend fun setDeletionMode(mode: DeletionMode) {
        dataStore.edit { it[Keys.DELETION_MODE] = mode.name }
    }

    suspend fun setItemsDeletedCountingRule(rule: ItemsDeletedCountingRule) {
        dataStore.edit { it[Keys.ITEMS_DELETED_COUNTING_RULE] = rule.name }
    }

    suspend fun setSwipeRightAction(action: SwipeAction) {
        dataStore.edit { it[Keys.SWIPE_RIGHT] = action.name }
    }

    suspend fun setSwipeLeftAction(action: SwipeAction) {
        dataStore.edit { it[Keys.SWIPE_LEFT] = action.name }
    }

    suspend fun setThemePreset(preset: ThemePreset) {
        dataStore.edit { prefs ->
            prefs[Keys.THEME_PRESET] = preset.name
            prefs[Keys.USE_DYNAMIC_COLOR] = (preset == ThemePreset.MATERIAL_YOU)
        }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setUseDynamicColor(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.USE_DYNAMIC_COLOR] = enabled
            prefs[Keys.THEME_PRESET] = if (enabled) {
                ThemePreset.MATERIAL_YOU.name
            } else {
                val current = prefs[Keys.THEME_PRESET]
                    ?.let { runCatching { ThemePreset.valueOf(it) }.getOrNull() }
                if (current != null && current != ThemePreset.MATERIAL_YOU) {
                    current.name
                } else {
                    ThemePreset.LAVENDER_PULSE.name
                }
            }
        }
    }

    suspend fun addCustomFolderValidated(folderPath: String): CustomPathSaveOutcome {
        val validation = FolderMatcher.validateCustomPath(folderPath)
        if (validation is CustomPathValidationResult.Invalid) {
            return CustomPathSaveOutcome.Invalid(validation.reason)
        }
        val valid = validation as CustomPathValidationResult.Valid

        return try {
            var outcome: CustomPathSaveOutcome = CustomPathSaveOutcome.Saved(
                displayPath = valid.displayPath,
                normalizedKey = valid.normalizedKey
            )
            dataStore.edit { prefs ->
                val current = prefs[Keys.CUSTOM_FOLDERS] ?: emptySet()
                val existingMatch = current.firstOrNull {
                    FolderMatcher.normalizePath(it) == valid.normalizedKey
                }
                if (existingMatch != null) {
                    outcome = CustomPathSaveOutcome.Duplicate(existingMatch)
                } else {
                    prefs[Keys.CUSTOM_FOLDERS] = current + valid.displayPath
                    outcome = CustomPathSaveOutcome.Saved(
                        displayPath = valid.displayPath,
                        normalizedKey = valid.normalizedKey
                    )
                }
            }
            outcome
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            CustomPathSaveOutcome.Failed("Unable to save folder path")
        }
    }

    suspend fun addCustomFolder(folderPath: String) {
        addCustomFolderValidated(folderPath)
    }

    suspend fun removeCustomFolder(folderPath: String) {
        val targetNorm = FolderMatcher.normalizePath(folderPath)
        dataStore.edit { prefs ->
            val current = prefs[Keys.CUSTOM_FOLDERS] ?: emptySet()
            prefs[Keys.CUSTOM_FOLDERS] = current.filterNot {
                it == folderPath || (targetNorm.isNotEmpty() && FolderMatcher.normalizePath(it) == targetNorm)
            }.toSet()
        }
    }

    suspend fun recordSuccessfulScanWatermark(
        scanTimeMillis: Long,
        highestObservedMediaId: Long
    ) {
        dataStore.edit { prefs ->
            prefs[Keys.BASELINE_SCAN_COMPLETED] = true
            val prevTime = prefs[Keys.LAST_SUCCESSFUL_SCAN_MILLIS] ?: 0L
            prefs[Keys.LAST_SUCCESSFUL_SCAN_MILLIS] = maxOf(prevTime, scanTimeMillis)
            val prevId = prefs[Keys.HIGHEST_KNOWN_MEDIA_STORE_ID] ?: 0L
            if (highestObservedMediaId > prevId) {
                prefs[Keys.HIGHEST_KNOWN_MEDIA_STORE_ID] = highestObservedMediaId
            }
        }
    }

    /**
     * Advances the persisted watermark monotonically for a resolved live capture without ever
     * prematurely marking the initial historical baseline as completed.
     */
    suspend fun advanceLiveWatermarkIfBaselined(
        scanTimeMillis: Long,
        resolvedMediaId: Long
    ) {
        dataStore.edit { prefs ->
            if (prefs[Keys.BASELINE_SCAN_COMPLETED] != true) return@edit
            val prevTime = prefs[Keys.LAST_SUCCESSFUL_SCAN_MILLIS] ?: 0L
            prefs[Keys.LAST_SUCCESSFUL_SCAN_MILLIS] = maxOf(prevTime, scanTimeMillis)
            val prevId = prefs[Keys.HIGHEST_KNOWN_MEDIA_STORE_ID] ?: 0L
            if (resolvedMediaId > prevId) {
                prefs[Keys.HIGHEST_KNOWN_MEDIA_STORE_ID] = resolvedMediaId
            }
        }
    }

    internal suspend fun resetDetectionWatermarkForTesting() {
        dataStore.edit { prefs ->
            prefs.remove(Keys.BASELINE_SCAN_COMPLETED)
            prefs.remove(Keys.LAST_SUCCESSFUL_SCAN_MILLIS)
            prefs.remove(Keys.HIGHEST_KNOWN_MEDIA_STORE_ID)
        }
    }

    suspend fun setAnonymousCrashDiagnostics(enabled: Boolean) {
        dataStore.edit { it[Keys.ANON_CRASH_DIAG] = enabled }
    }

    suspend fun setViewMode(mode: ViewMode) {
        dataStore.edit { it[Keys.VIEW_MODE] = mode.name }
    }

    suspend fun setPopupPosition(centerXFraction: Float, centerYFraction: Float) {
        dataStore.edit { prefs ->
            prefs[Keys.POPUP_CENTER_X_FRACTION] = centerXFraction.coerceIn(0f, 1f)
            prefs[Keys.POPUP_CENTER_Y_FRACTION] = centerYFraction.coerceIn(0f, 1f)
        }
    }

    suspend fun setQuickRingPosition(centerXFraction: Float, centerYFraction: Float) {
        dataStore.edit { prefs ->
            prefs[Keys.QUICK_RING_CENTER_X_FRACTION] = centerXFraction.coerceIn(0f, 1f)
            prefs[Keys.QUICK_RING_CENTER_Y_FRACTION] = centerYFraction.coerceIn(0f, 1f)
        }
    }

    suspend fun resetPopupPosition() {
        dataStore.edit { prefs ->
            prefs.remove(Keys.POPUP_CENTER_X_FRACTION)
            prefs.remove(Keys.POPUP_CENTER_Y_FRACTION)
            prefs.remove(Keys.QUICK_RING_CENTER_X_FRACTION)
            prefs.remove(Keys.QUICK_RING_CENTER_Y_FRACTION)
        }
    }

    suspend fun setInboxGuideDismissed(dismissed: Boolean) {
        dataStore.edit { it[Keys.INBOX_GUIDE_DISMISSED] = dismissed }
    }

    suspend fun setSavedGuideDismissed(dismissed: Boolean) {
        dataStore.edit { it[Keys.SAVED_GUIDE_DISMISSED] = dismissed }
    }

    suspend fun setTrashGuideDismissed(dismissed: Boolean) {
        dataStore.edit { it[Keys.TRASH_GUIDE_DISMISSED] = dismissed }
    }

    suspend fun setCommunityPromptDismissed(dismissed: Boolean) {
        dataStore.edit { it[Keys.COMMUNITY_PROMPT_DISMISSED] = dismissed }
    }

    suspend fun setOverlayLayoutStyle(style: OverlayLayoutStyle) {
        dataStore.edit { it[Keys.OVERLAY_LAYOUT_STYLE] = style.id }
    }

    suspend fun setPopupTimeoutBehaviour(behaviour: PopupTimeoutBehaviour) {
        dataStore.edit { it[Keys.POPUP_TIMEOUT_BEHAVIOUR] = behaviour.storedValue }
    }

    companion object {
        /**
         * Resolves the stored [ThemePreset]:
         * - If `theme_preset` is saved, parses it safely (falling back to [ThemePreset.LAVENDER_PULSE]
         *   for invalid values).
         * - On fresh installations (both keys absent), defaults to [ThemePreset.LAVENDER_PULSE].
         * - On updates from older builds that only stored `use_dynamic_color`, preserves the user's
         *   prior choice (`true` -> [ThemePreset.MATERIAL_YOU], `false` -> [ThemePreset.PEACH_EMBER]).
         */
        internal fun resolveStoredThemePreset(
            rawPreset: String?,
            legacyDynamicFlag: Boolean?
        ): ThemePreset {
            if (rawPreset != null) {
                return ThemePreset.fromStoredValue(rawPreset)
            }
            return when (legacyDynamicFlag) {
                true -> ThemePreset.MATERIAL_YOU
                false -> ThemePreset.PEACH_EMBER
                null -> ThemePreset.LAVENDER_PULSE
            }
        }
    }
}
