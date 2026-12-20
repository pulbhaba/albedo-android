package org.akbo.albedo.novels.ui.novels

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import org.akbo.albedo.novels.R
import org.akbo.albedo.novels.data.novels.NovelDto
import org.akbo.albedo.novels.domain.novels.Covers
import org.akbo.albedo.novels.domain.novels.GeneratedCover

/** The novels service base URL that uploaded covers (`/covers/...`) are loaded from. */
val LocalNovelsBaseUrl = staticCompositionLocalOf { "" }

private const val COVER_RATIO = 2f / 3f

/**
 * A novel's cover at 2:3: the uploaded cover, else the external cover URL, loaded without a token.
 * The generated cover (gradient and initials) shows while the image loads, when it fails, and when
 * there is none. [described] gives it the cover's description for screen readers; in lists the
 * title next to it already says what it is.
 */
@Composable
fun NovelCover(
    novel: NovelDto,
    modifier: Modifier = Modifier,
    large: Boolean = false,
    described: Boolean = false,
) {
    val baseUrl = LocalNovelsBaseUrl.current
    val art =
        remember(novel.id, novel.title, novel.coverImageUrl, novel.coverUrl, baseUrl) {
            Covers.art(novel.id, novel.title, novel.coverImageUrl, novel.coverUrl, baseUrl)
        }
    val description = if (described) stringResource(R.string.cover_description, novel.title) else null
    Box(
        modifier =
            modifier
                .aspectRatio(COVER_RATIO)
                .clip(RoundedCornerShape(if (large) 12.dp else 6.dp))
                .background(art.generated.brush())
                .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            art.generated.initials,
            color = Color.White.copy(alpha = 0.92f),
            style = if (large) MaterialTheme.typography.displaySmall else MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(8.dp),
        )
        art.imageUrl?.let { url ->
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Suppress("MagicNumber")
private fun GeneratedCover.brush(): Brush =
    Brush.linearGradient(
        listOf(
            Color.hsl(hue.toFloat(), 0.45f, 0.32f),
            Color.hsl(secondHue.toFloat(), 0.55f, 0.16f),
        ),
    )
