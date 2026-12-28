package com.ishaan.shotbin.data.preferences

/**
 * Selectable visual presentation styles for ShotBin's screenshot decision overlay.
 *
 * The original four styles ([MINIMAL], [SPLIT_VIEW], [PREVIEW_FOCUS], [BOTTOM_DOCK]) share the
 * active 3-timer preset combination and Custom timer editor. [QUICK_RING] is an independent fifth
 * style with a minimal circular fixed-preset selector (tap to cycle, hold to confirm).
 *
 * [PREVIEW_FOCUS] remains the default because it most closely matches ShotBin's existing
 * vertical preview-above-actions overlay card.
 */
enum class OverlayLayoutStyle(
    val id: String,
    val displayName: String,
    val description: String
) {
    MINIMAL(
        id = "minimal",
        displayName = "Minimal",
        description = "Compact controls without a screenshot preview."
    ),
    SPLIT_VIEW(
        id = "split_view",
        displayName = "Split View",
        description = "Screenshot preview and actions side by side."
    ),
    PREVIEW_FOCUS(
        id = "preview_focus",
        displayName = "Preview Focus",
        description = "Large screenshot preview with actions below."
    ),
    BOTTOM_DOCK(
        id = "bottom_dock",
        displayName = "Bottom Dock",
        description = "A compact floating panel near the bottom of the screen."
    ),
    QUICK_RING(
        id = "quick_ring",
        displayName = "Quick Ring",
        description = "Minimal circular ring timer. Tap to cycle, hold to confirm."
    );

    companion object {
        val DEFAULT: OverlayLayoutStyle = PREVIEW_FOCUS

        /**
         * Resolves a persisted layout identifier safely, falling back to [DEFAULT]
         * when missing, blank, or unrecognized.
         */
        fun fromStoredValue(raw: String?): OverlayLayoutStyle {
            if (raw.isNullOrBlank()) return DEFAULT
            val normalized = raw.trim().lowercase()
            return entries.firstOrNull {
                it.id.equals(normalized, ignoreCase = true) ||
                    it.name.equals(normalized, ignoreCase = true)
            } ?: DEFAULT
        }
    }
}
