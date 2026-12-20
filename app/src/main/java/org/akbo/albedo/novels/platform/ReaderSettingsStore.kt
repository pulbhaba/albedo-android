package org.akbo.albedo.novels.platform

import android.content.Context
import androidx.core.content.edit
import org.akbo.albedo.novels.domain.novels.ReaderSettings

/** Reader settings on this device only (theme, text size, font, line spacing), like the web app's. */
class ReaderSettingsStore(
    context: Context,
) {
    private val preferences = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    fun load(): ReaderSettings =
        ReaderSettings.fromStored(
            listOf(
                ReaderSettings.KEY_FONT_SIZE,
                ReaderSettings.KEY_FONT,
                ReaderSettings.KEY_LINE_SPACING,
                ReaderSettings.KEY_THEME,
            ).associateWith { preferences.getString(it, null) },
        )

    fun save(settings: ReaderSettings) {
        preferences.edit { settings.toStored().forEach { (key, value) -> putString(key, value) } }
    }

    private companion object {
        const val FILE_NAME = "reader_settings"
    }
}
