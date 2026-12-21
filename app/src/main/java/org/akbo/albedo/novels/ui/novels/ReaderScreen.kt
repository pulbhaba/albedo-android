package org.akbo.albedo.novels.ui.novels

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.akbo.albedo.novels.R
import org.akbo.albedo.novels.data.novels.CompletionStatus
import org.akbo.albedo.novels.domain.novels.ChapterLink
import org.akbo.albedo.novels.domain.novels.ChapterNavigation
import org.akbo.albedo.novels.domain.novels.ContentError
import org.akbo.albedo.novels.domain.novels.Reader
import org.akbo.albedo.novels.domain.novels.ReaderFont
import org.akbo.albedo.novels.domain.novels.ReaderSettings
import org.akbo.albedo.novels.ui.components.EmptyState
import org.akbo.albedo.novels.ui.components.ErrorState
import org.akbo.albedo.novels.ui.components.LoadingState
import org.akbo.albedo.novels.ui.theme.Inter
import org.akbo.albedo.novels.ui.theme.Literata

object ReaderTags {
    const val BODY = "reader-body"
    const val PREVIOUS = "reader-previous"
    const val NEXT = "reader-next"
    const val END_MESSAGE = "reader-end"
    const val CONTENTS = "reader-contents"
    const val SETTINGS = "reader-settings"
    const val NOT_FOUND = "reader-not-found"
}

enum class ReaderSheet { CONTENTS, SETTINGS }

/** How long to wait for a restored chapter to be laid out before giving up on restoring. */
private const val RESTORE_LAYOUT_TIMEOUT_MILLIS = 2_000L

/**
 * The chapter reader: "Chapter N of M", title, the body as plain-text paragraphs, previous/next,
 * the end message on the latest chapter, a contents sheet and reader settings, in the reader's
 * chosen theme. Scrolling by the reader (never a restore) reports the position to save.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    state: ReaderState,
    onBack: () -> Unit,
    onOpenChapter: (String) -> Unit,
    onRetry: () -> Unit,
    onRetryContents: () -> Unit,
    onUserScrolled: (Double) -> Unit,
    onBackground: () -> Unit,
    onSettingsChange: (ReaderSettings) -> Unit,
    modifier: Modifier = Modifier,
    initialSheet: ReaderSheet? = null,
) {
    var sheet by rememberSaveable { mutableStateOf(initialSheet) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { onBackground() }

    ReadingTheme(state.settings.theme) {
        Scaffold(
            modifier = modifier,
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    title = { Text(state.novelTitle, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.action_back))
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = { sheet = ReaderSheet.CONTENTS },
                            modifier = Modifier.testTag(ReaderTags.CONTENTS),
                        ) {
                            Icon(painterResource(R.drawable.ic_toc), stringResource(R.string.contents))
                        }
                        IconButton(
                            onClick = { sheet = ReaderSheet.SETTINGS },
                            modifier = Modifier.testTag(ReaderTags.SETTINGS),
                        ) {
                            Icon(painterResource(R.drawable.ic_text_settings), stringResource(R.string.reader_settings))
                        }
                    },
                    colors =
                        TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.background,
                            titleContentColor = MaterialTheme.colorScheme.onBackground,
                            navigationIconContentColor = MaterialTheme.colorScheme.onBackground,
                            actionIconContentColor = MaterialTheme.colorScheme.onBackground,
                        ),
                )
            },
        ) { padding ->
            Box(Modifier.padding(padding).fillMaxSize()) {
                val content = state.content
                when {
                    state.loading || !state.settingsLoaded -> LoadingState(stringResource(R.string.chapter_loading))
                    state.error == ContentError.NotFound ->
                        EmptyState(
                            title = stringResource(R.string.chapter_not_found_title),
                            body = stringResource(R.string.chapter_not_found_body),
                            modifier = Modifier.testTag(ReaderTags.NOT_FOUND),
                        ) {
                            OutlinedButton(onClick = onBack) { Text(stringResource(R.string.open_toc)) }
                        }
                    state.error != null ->
                        ErrorState(
                            title = stringResource(R.string.chapter_error_title),
                            message = state.error.message(),
                            onRetry = onRetry,
                            modifier = Modifier.padding(16.dp),
                        )
                    content != null && state.navigation != null ->
                        ChapterBody(state, state.navigation, onOpenChapter, onUserScrolled)
                }
            }
        }
        when (sheet) {
            ReaderSheet.CONTENTS ->
                ContentsSheet(
                    state = state,
                    onOpenChapter = {
                        sheet = null
                        onOpenChapter(it)
                    },
                    onRetry = onRetryContents,
                    onDismiss = { sheet = null },
                )
            ReaderSheet.SETTINGS ->
                SettingsSheet(settings = state.settings, onChange = onSettingsChange, onDismiss = { sheet = null })
            null -> Unit
        }
    }
}

@Composable
private fun ChapterBody(
    state: ReaderState,
    navigation: ChapterNavigation,
    onOpenChapter: (String) -> Unit,
    onUserScrolled: (Double) -> Unit,
) {
    val scrollState = rememberScrollState()
    val reportScroll by rememberUpdatedState(onUserScrolled)
    // Only scrolling that comes from the reader's own gestures arrives here; a restore does not.
    val userScroll =
        remember(scrollState) {
            object : NestedScrollConnection {
                override fun onPostScroll(
                    consumed: Offset,
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    if (consumed.y != 0f) {
                        reportScroll(Reader.scrollFraction(scrollState.value, scrollState.maxValue))
                    }
                    return Offset.Zero
                }
            }
        }
    val target = state.scrollTarget
    // Applied once per opened chapter; after rotation the saved scroll position stays.
    var appliedToken by rememberSaveable { mutableIntStateOf(-1) }
    LaunchedEffect(target?.token) {
        if (target == null || target.token == appliedToken) return@LaunchedEffect
        appliedToken = target.token
        val fraction = target.fraction
        if (fraction == null || fraction <= 0.0) {
            scrollState.scrollTo(0)
            return@LaunchedEffect
        }
        // Wait for the chapter to be laid out so the saved fraction maps to the right place.
        val max =
            withTimeoutOrNull(RESTORE_LAYOUT_TIMEOUT_MILLIS) {
                snapshotFlow { scrollState.maxValue }.first { it > 0 }
            }
        if (max != null) {
            scrollState.scrollTo(Reader.offsetFor(fraction, max))
        }
    }

    val settings = state.settings
    val fontFamily = if (settings.font == ReaderFont.SERIF) Literata else Inter
    val bodyStyle =
        TextStyle(
            fontFamily = fontFamily,
            fontSize = settings.fontSize.sp,
            lineHeight = (settings.fontSize * settings.lineSpacing.multiplier).sp,
            color = MaterialTheme.colorScheme.onBackground,
        )
    val content = state.content ?: return
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .nestedScroll(userScroll)
                .verticalScroll(scrollState)
                .testTag(ReaderTags.BODY),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
            // One line of text between paragraphs (1em), following the system font scale.
            verticalArrangement = Arrangement.spacedBy(with(LocalDensity.current) { settings.fontSize.sp.toDp() }),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    stringResource(R.string.chapter_of, navigation.number, navigation.total),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    content.title.ifBlank { stringResource(R.string.untitled_chapter) },
                    style = MaterialTheme.typography.headlineSmall.copy(fontFamily = fontFamily),
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.semantics { heading() },
                )
            }
            ChapterNavRow(navigation, onOpenChapter)
            if (state.paragraphs.isEmpty()) {
                Text(
                    stringResource(R.string.chapter_no_text),
                    style = bodyStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // Plain text only: each paragraph is a Text, nothing is parsed as HTML.
            state.paragraphs.forEach { paragraph -> Text(paragraph, style = bodyStyle) }
            if (navigation.isLatest) {
                EndOfChapters(navigation.number, state.novel?.completion == CompletionStatus.COMPLETED)
            }
            ChapterNavRow(navigation, onOpenChapter)
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ChapterNavRow(
    navigation: ChapterNavigation,
    onOpenChapter: (String) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        NavButton(
            navigation.previous,
            R.string.previous_chapter,
            R.drawable.ic_chevron_left,
            ReaderTags.PREVIOUS,
            onOpenChapter,
            leading = true,
        )
        NavButton(
            navigation.next,
            R.string.next_chapter,
            R.drawable.ic_chevron_right,
            ReaderTags.NEXT,
            onOpenChapter,
            leading = false,
        )
    }
}

@Composable
private fun NavButton(
    link: ChapterLink?,
    label: Int,
    icon: Int,
    tag: String,
    onOpenChapter: (String) -> Unit,
    leading: Boolean,
) {
    OutlinedButton(
        onClick = { link?.let { onOpenChapter(it.chapterId) } },
        enabled = link != null,
        modifier = Modifier.testTag(tag),
    ) {
        if (leading) Icon(painterResource(icon), null, Modifier.size(18.dp))
        Text(stringResource(label))
        if (!leading) Icon(painterResource(icon), null, Modifier.size(18.dp))
    }
}

@Composable
private fun EndOfChapters(
    number: Int,
    complete: Boolean,
) {
    Card(
        modifier = Modifier.fillMaxWidth().testTag(ReaderTags.END_MESSAGE),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                stringResource(R.string.end_of_chapters),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            val caughtUp = stringResource(R.string.caught_up, number)
            Text(
                if (complete) caughtUp + " " + stringResource(R.string.novel_complete) else caughtUp,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}
