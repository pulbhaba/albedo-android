package org.akbo.albedo.novels.domain.novels

import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeParseException

/** Small formatting rules shared by the reader screens. */
object NovelFormat {
    /** "slice-of-life" → "Slice of life", for a genre missing from the genre list. */
    fun slugInWords(slug: String): String {
        val words = slug.replace('-', ' ').trim()
        return if (words.isEmpty()) slug else words.replaceFirstChar { it.uppercaseChar() }
    }

    /**
     * A service time as an instant: ISO-8601 with an offset or `Z`; a time without a zone is read
     * as UTC. Null for missing or unreadable values, which screens leave out.
     */
    fun parseInstant(value: String?): Instant? {
        val text = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return try {
            OffsetDateTime.parse(text).toInstant()
        } catch (_: DateTimeParseException) {
            try {
                LocalDateTime.parse(text).toInstant(ZoneOffset.UTC)
            } catch (_: DateTimeParseException) {
                null
            }
        }
    }

    /** When the novel last changed for readers: its latest chapter, else its last update. */
    fun lastUpdated(
        latestChapterPublishedAt: String?,
        updatedAt: String?,
    ): Instant? = parseInstant(latestChapterPublishedAt) ?: parseInstant(updatedAt)
}
