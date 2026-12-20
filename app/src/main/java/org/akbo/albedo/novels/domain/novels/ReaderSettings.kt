package org.akbo.albedo.novels.domain.novels

enum class ReaderTheme { DARK, LIGHT, SEPIA }

enum class ReaderFont { SERIF, SANS }

enum class ReaderLineSpacing(
    /** Line height as a multiple of the text size. */
    val multiplier: Float,
) {
    COMPACT(1.5f),
    NORMAL(1.75f),
    RELAXED(2f),
}

/** Reader preferences kept on the device only (not synced), like the web app's. */
data class ReaderSettings(
    /** Body text size in sp, one of [FONT_SIZES]. */
    val fontSize: Int = DEFAULT_FONT_SIZE,
    val font: ReaderFont = ReaderFont.SERIF,
    val lineSpacing: ReaderLineSpacing = ReaderLineSpacing.NORMAL,
    val theme: ReaderTheme = ReaderTheme.DARK,
) {
    /** One step up or down the size scale, clamped to its ends. */
    fun stepFontSize(direction: Int): ReaderSettings {
        val index = FONT_SIZES.indexOf(fontSize).takeIf { it >= 0 } ?: FONT_SIZES.indexOf(DEFAULT_FONT_SIZE)
        return copy(fontSize = FONT_SIZES[(index + direction.coerceIn(-1, 1)).coerceIn(0, FONT_SIZES.lastIndex)])
    }

    val canGrow: Boolean get() = fontSize < FONT_SIZES.last()
    val canShrink: Boolean get() = fontSize > FONT_SIZES.first()

    /** Values for storage. */
    fun toStored(): Map<String, String> =
        mapOf(
            KEY_FONT_SIZE to fontSize.toString(),
            KEY_FONT to font.name,
            KEY_LINE_SPACING to lineSpacing.name,
            KEY_THEME to theme.name,
        )

    companion object {
        val FONT_SIZES = listOf(16, 18, 20, 22, 24, 26)
        const val DEFAULT_FONT_SIZE = 18

        const val KEY_FONT_SIZE = "fontSize"
        const val KEY_FONT = "font"
        const val KEY_LINE_SPACING = "lineSpacing"
        const val KEY_THEME = "theme"

        /** Settings from storage, with the default for anything missing or invalid. */
        fun fromStored(values: Map<String, String?>): ReaderSettings {
            val defaults = ReaderSettings()
            return ReaderSettings(
                fontSize = values[KEY_FONT_SIZE]?.toIntOrNull()?.takeIf { it in FONT_SIZES } ?: defaults.fontSize,
                font = enumOrNull<ReaderFont>(values[KEY_FONT]) ?: defaults.font,
                lineSpacing = enumOrNull<ReaderLineSpacing>(values[KEY_LINE_SPACING]) ?: defaults.lineSpacing,
                theme = enumOrNull<ReaderTheme>(values[KEY_THEME]) ?: defaults.theme,
            )
        }

        private inline fun <reified E : Enum<E>> enumOrNull(value: String?): E? =
            enumValues<E>().firstOrNull { it.name == value }
    }
}
