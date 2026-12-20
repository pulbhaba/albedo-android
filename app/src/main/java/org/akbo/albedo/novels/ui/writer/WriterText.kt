package org.akbo.albedo.novels.ui.writer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.akbo.albedo.novels.R
import org.akbo.albedo.novels.data.novels.ManuscriptDto
import org.akbo.albedo.novels.domain.novels.ContentError
import org.akbo.albedo.novels.domain.writer.ChapterState
import org.akbo.albedo.novels.ui.components.Notice
import org.akbo.albedo.novels.ui.components.NoticeTone
import org.akbo.albedo.novels.ui.novels.NovelCover
import org.akbo.albedo.novels.ui.novels.message
import org.akbo.albedo.novels.ui.novels.shortDate
import org.akbo.albedo.novels.ui.theme.Amber1
import org.akbo.albedo.novels.ui.theme.Green1
import org.akbo.albedo.novels.ui.theme.Red1

object WriterTags {
    const val TAKEDOWN = "writer-takedown"
}

/** A writer-side error: permission and missing novel read in the writer's terms. */
@Composable
fun ContentError.writerMessage(): String =
    when (this) {
        ContentError.Forbidden -> stringResource(R.string.writer_error_forbidden)
        ContentError.NotFound -> stringResource(R.string.writer_error_not_found)
        else -> message()
    }

@Composable
fun ChapterState.label(): String =
    stringResource(
        when (this) {
            ChapterState.DRAFT -> R.string.chapter_state_draft
            ChapterState.PUBLISHED -> R.string.chapter_state_published
            ChapterState.CHANGES -> R.string.chapter_state_changes
        },
    )

/** A small rounded label, such as Draft, Published or Taken down. */
@Composable
fun Badge(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = color.copy(alpha = 0.16f),
        contentColor = color,
        shape = RoundedCornerShape(50),
        modifier = modifier,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

@Composable
fun ChapterStateBadge(
    state: ChapterState,
    modifier: Modifier = Modifier,
) {
    val color =
        when (state) {
            ChapterState.DRAFT -> MaterialTheme.colorScheme.onSurfaceVariant
            ChapterState.PUBLISHED -> Green1
            ChapterState.CHANGES -> Amber1
        }
    Badge(state.label(), color, modifier)
}

/** Draft or Published, and Taken down when an administrator took the novel down. */
@Composable
fun NovelStatusBadges(
    novel: ManuscriptDto,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (novel.isPublished) {
            Badge(stringResource(R.string.novel_state_published), Green1)
        } else {
            Badge(stringResource(R.string.novel_state_draft), MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (novel.isTakenDown) {
            Badge(stringResource(R.string.novel_state_taken_down), Red1)
        }
    }
}

/** The takedown: reason and time; editing and unpublishing still work, publishing does not. */
@Composable
fun TakedownNotice(
    novel: ManuscriptDto,
    modifier: Modifier = Modifier,
) {
    val moderation = novel.moderation ?: return
    val parts =
        listOfNotNull(
            stringResource(R.string.takedown_body),
            moderation.reason
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let { stringResource(R.string.takedown_reason, it) },
            shortDate(moderation.at)?.let { stringResource(R.string.takedown_since, it) },
        )
    Notice(
        title = stringResource(R.string.takedown_title),
        text = parts.joinToString("\n"),
        tone = NoticeTone.ERROR,
        modifier = modifier.testTag(WriterTags.TAKEDOWN),
    )
}

/**
 * The novel's cover for its author. The public `/covers/...` URL answers `404` until the novel is
 * publicly visible, so it is used only then; [ownerImage] (the cover fetched with the author's
 * token) replaces it when given.
 */
@Composable
fun ManuscriptCover(
    novel: ManuscriptDto,
    modifier: Modifier = Modifier,
    large: Boolean = false,
    described: Boolean = false,
    ownerImage: Any? = null,
) {
    // An uploaded cover wins over the URL even while only its author can load it.
    val uploaded = novel.coverImageUrl != null
    NovelCover(
        id = novel.id,
        title = novel.title,
        coverImageUrl = novel.coverImageUrl.takeIf { novel.coverIsPublic },
        coverUrl = novel.coverUrl.takeUnless { uploaded },
        modifier = modifier,
        large = large,
        described = described,
        image = ownerImage,
    )
}
