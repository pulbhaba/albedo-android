package org.akbo.albedo.novels.ui.novels

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.akbo.albedo.novels.R
import org.akbo.albedo.novels.domain.novels.ReaderFont
import org.akbo.albedo.novels.domain.novels.ReaderLineSpacing
import org.akbo.albedo.novels.domain.novels.ReaderSettings
import org.akbo.albedo.novels.domain.novels.ReaderTheme
import org.akbo.albedo.novels.ui.components.LoadingState
import org.akbo.albedo.novels.ui.theme.AlbedoColorScheme
import org.akbo.albedo.novels.ui.theme.Blue1

/** The web reader's palettes: background, text, muted text, border and raised surface. */
private data class ReaderPalette(
    val background: Color,
    val text: Color,
    val muted: Color,
    val border: Color,
    val surface: Color,
)

@Suppress("MagicNumber")
private fun ReaderTheme.palette(): ReaderPalette =
    when (this) {
        ReaderTheme.DARK ->
            ReaderPalette(
                Color(0xFF1A1A1C),
                Color(0xFFE5E7EB),
                Color(0xFF9CA3AF),
                Color(0xFF2E2E33),
                Color(0xFF222224),
            )
        ReaderTheme.LIGHT ->
            ReaderPalette(
                Color(0xFFFBFBF9),
                Color(0xFF1F2328),
                Color(0xFF5B6169),
                Color(0xFFE2E2DE),
                Color(0xFFF1F1EE),
            )
        ReaderTheme.SEPIA ->
            ReaderPalette(
                Color(0xFFF4ECD8),
                Color(0xFF3B2F1E),
                Color(0xFF6E5C43),
                Color(0xFFDCCDAA),
                Color(0xFFEBE0C5),
            )
    }

/** The app's dark theme, recoloured for the reader's chosen reading theme. */
@Composable
fun ReadingTheme(
    theme: ReaderTheme,
    content: @Composable () -> Unit,
) {
    val palette = theme.palette()
    val scheme =
        if (theme == ReaderTheme.DARK) {
            AlbedoColorScheme.copy(
                background = palette.background,
                onBackground = palette.text,
                surface = palette.background,
                onSurface = palette.text,
                onSurfaceVariant = palette.muted,
                surfaceVariant = palette.surface,
                surfaceContainerLow = palette.surface,
                outline = palette.border,
                outlineVariant = palette.border,
            )
        } else {
            lightColorScheme(
                primary = Blue1,
                onPrimary = Color.White,
                secondary = Blue1,
                secondaryContainer = palette.border,
                onSecondaryContainer = palette.text,
                background = palette.background,
                onBackground = palette.text,
                surface = palette.background,
                onSurface = palette.text,
                surfaceVariant = palette.surface,
                onSurfaceVariant = palette.muted,
                surfaceContainerLow = palette.surface,
                surfaceContainer = palette.surface,
                surfaceContainerHigh = palette.surface,
                surfaceContainerHighest = palette.surface,
                outline = palette.border,
                outlineVariant = palette.border,
            )
        }
    MaterialTheme(colorScheme = scheme, typography = MaterialTheme.typography, content = content)
}

/** The table of contents in a sheet, with the open chapter marked. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContentsSheet(
    state: ReaderState,
    onOpenChapter: (String) -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.background) {
        ContentsPanel(state, onOpenChapter, onRetry, Modifier.navigationBarsPadding())
    }
}

@Composable
fun ContentsPanel(
    state: ReaderState,
    onOpenChapter: (String) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth()) {
        SheetTitle(R.string.toc_title)
        when {
            state.chapters.isNotEmpty() -> {
                val current = state.chapters.indexOfFirst { it.chapterId == state.chapterId }
                val listState = rememberLazyListState(initialFirstVisibleItemIndex = (current - 2).coerceAtLeast(0))
                LazyColumn(state = listState, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                    items(state.chapters, key = { it.chapterId }) { chapter ->
                        ChapterRow(
                            chapter = chapter,
                            lastRead = false,
                            current = chapter.chapterId == state.chapterId,
                            onClick = { onOpenChapter(chapter.chapterId) },
                        )
                    }
                }
            }
            state.tocLoading -> LoadingState(stringResource(R.string.toc_loading))
            state.tocFailed ->
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.toc_failed), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedButton(onClick = onRetry) { Text(stringResource(R.string.action_try_again)) }
                }
            else ->
                Text(
                    stringResource(R.string.toc_none),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
        }
    }
}

/** Reader settings in a sheet; kept on this device. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    settings: ReaderSettings,
    onChange: (ReaderSettings) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.background) {
        ReaderSettingsPanel(settings, onChange, Modifier.navigationBarsPadding())
    }
}

/** Theme, text size, font and line spacing. */
@Composable
fun ReaderSettingsPanel(
    settings: ReaderSettings,
    onChange: (ReaderSettings) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SheetTitle(R.string.reader_settings, Modifier)
        SettingGroup(R.string.setting_theme) {
            ReaderTheme.entries.forEach { theme ->
                Choice(theme.label, settings.theme == theme) { onChange(settings.copy(theme = theme)) }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            GroupLabel(R.string.setting_text_size)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                val smaller = stringResource(R.string.smaller_text)
                val larger = stringResource(R.string.larger_text)
                OutlinedButton(
                    onClick = { onChange(settings.stepFontSize(-1)) },
                    enabled = settings.canShrink,
                    modifier = Modifier.semantics { contentDescription = smaller },
                ) { Text(stringResource(R.string.smaller_text_symbol)) }
                Text(settings.fontSize.toString(), style = MaterialTheme.typography.titleMedium)
                OutlinedButton(
                    onClick = { onChange(settings.stepFontSize(1)) },
                    enabled = settings.canGrow,
                    modifier = Modifier.semantics { contentDescription = larger },
                ) { Text(stringResource(R.string.larger_text_symbol)) }
            }
        }
        SettingGroup(R.string.setting_font) {
            ReaderFont.entries.forEach { font ->
                Choice(font.label, settings.font == font) { onChange(settings.copy(font = font)) }
            }
        }
        SettingGroup(R.string.setting_line_spacing) {
            ReaderLineSpacing.entries.forEach { spacing ->
                Choice(
                    spacing.label,
                    settings.lineSpacing == spacing,
                ) { onChange(settings.copy(lineSpacing = spacing)) }
            }
        }
    }
}

@get:StringRes
private val ReaderTheme.label: Int
    get() =
        when (this) {
            ReaderTheme.DARK -> R.string.theme_dark
            ReaderTheme.LIGHT -> R.string.theme_light
            ReaderTheme.SEPIA -> R.string.theme_sepia
        }

@get:StringRes
private val ReaderFont.label: Int
    get() =
        when (this) {
            ReaderFont.SERIF -> R.string.font_serif
            ReaderFont.SANS -> R.string.font_sans
        }

@get:StringRes
private val ReaderLineSpacing.label: Int
    get() =
        when (this) {
            ReaderLineSpacing.COMPACT -> R.string.spacing_compact
            ReaderLineSpacing.NORMAL -> R.string.spacing_normal
            ReaderLineSpacing.RELAXED -> R.string.spacing_relaxed
        }

@Composable
private fun SheetTitle(
    @StringRes title: Int,
    modifier: Modifier = Modifier.padding(horizontal = 16.dp),
) {
    Text(
        stringResource(title),
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.onBackground,
        modifier = modifier.semantics { heading() },
    )
}

@Composable
private fun GroupLabel(
    @StringRes label: Int,
) {
    Text(
        stringResource(label),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingGroup(
    @StringRes label: Int,
    choices: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        GroupLabel(label)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { choices() }
    }
}

@Composable
private fun Choice(
    @StringRes label: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    FilterChip(selected = selected, onClick = onClick, label = { Text(stringResource(label)) })
}
