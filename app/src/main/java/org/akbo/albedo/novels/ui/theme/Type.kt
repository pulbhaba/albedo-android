package org.akbo.albedo.novels.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import org.akbo.albedo.novels.R

/*
 * Bundled fonts (SIL Open Font Licence, see assets/licenses/), the same as the web app:
 * Literata for reading (serif) and Inter for the interface and the reader's sans option.
 * Neither has Sinhala glyphs; Android falls back to the system Sinhala font (Noto Sans Sinhala)
 * per glyph, so Sinhala text still renders.
 */

/** Literata: the reader's serif font (the default) and chapter headings. */
val Literata =
    FontFamily(
        Font(R.font.literata_regular, FontWeight.Normal),
        Font(R.font.literata_italic, FontWeight.Normal, FontStyle.Italic),
        Font(R.font.literata_medium, FontWeight.Medium),
        Font(R.font.literata_semibold, FontWeight.SemiBold),
        Font(R.font.literata_bold, FontWeight.Bold),
    )

/** Inter: interface text and the reader's sans font. */
val Inter =
    FontFamily(
        Font(R.font.inter_regular, FontWeight.Normal),
        Font(R.font.inter_medium, FontWeight.Medium),
        Font(R.font.inter_semibold, FontWeight.SemiBold),
        Font(R.font.inter_bold, FontWeight.Bold),
    )

private fun TextStyle.withInter() = copy(fontFamily = Inter)

/** Material 3 type scale with every style set in Inter. */
internal val AlbedoTypography =
    Typography().run {
        copy(
            displayLarge = displayLarge.withInter(),
            displayMedium = displayMedium.withInter(),
            displaySmall = displaySmall.withInter(),
            headlineLarge = headlineLarge.withInter(),
            headlineMedium = headlineMedium.withInter(),
            headlineSmall = headlineSmall.withInter(),
            titleLarge = titleLarge.withInter(),
            titleMedium = titleMedium.withInter(),
            titleSmall = titleSmall.withInter(),
            bodyLarge = bodyLarge.withInter(),
            bodyMedium = bodyMedium.withInter(),
            bodySmall = bodySmall.withInter(),
            labelLarge = labelLarge.withInter(),
            labelMedium = labelMedium.withInter(),
            labelSmall = labelSmall.withInter(),
        )
    }
