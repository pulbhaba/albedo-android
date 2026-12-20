package org.akbo.albedo.novels

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.akbo.albedo.novels.data.admin.ModeratedNovelDto
import org.akbo.albedo.novels.data.admin.NovelFilters
import org.akbo.albedo.novels.domain.admin.GenresState
import org.akbo.albedo.novels.domain.admin.ModeratedChapterState
import org.akbo.albedo.novels.domain.admin.ModeratedNovelState
import org.akbo.albedo.novels.domain.admin.PagedListState
import org.akbo.albedo.novels.domain.novels.ListStatus
import org.akbo.albedo.novels.ui.admin.GenresSection
import org.akbo.albedo.novels.ui.admin.GenresTags
import org.akbo.albedo.novels.ui.admin.ModeratedChapterScreen
import org.akbo.albedo.novels.ui.admin.ModeratedNovelScreen
import org.akbo.albedo.novels.ui.admin.ModeratedNovelsSection
import org.akbo.albedo.novels.ui.admin.ModerationTags
import org.akbo.albedo.novels.ui.novels.LocalNovelsBaseUrl
import org.akbo.albedo.novels.ui.theme.AlbedoTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Moderation and genre screens rendered from fixture states; no server involved. */
@RunWith(AndroidJUnit4::class)
class ModerationScreensTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun string(
        id: Int,
        vararg args: Any,
    ): String = context.getString(id, *args)

    private val events = mutableListOf<String>()

    private fun show(content: @Composable () -> Unit) =
        composeRule.setContent {
            AlbedoTheme {
                androidx.compose.runtime.CompositionLocalProvider(LocalNovelsBaseUrl provides "http://10.0.2.2:8000") {
                    content()
                }
            }
        }

    @Composable
    private fun Novels(state: PagedListState<ModeratedNovelDto, NovelFilters>) =
        ModeratedNovelsSection(
            state = state,
            onFilters = { events += "filters:$it" },
            onRetry = {},
            onRefresh = {},
            onLoadMore = {},
            onDismissRefreshError = {},
            onOpenNovel = { events += "open:$it" },
        )

    @Composable
    private fun Novel(state: ModeratedNovelState) =
        ModeratedNovelScreen(
            state = state,
            onBack = {},
            onRetry = {},
            onRefresh = {},
            onTakedown = { events += "takedown" },
            onRestore = { events += "restore" },
            onReason = {},
            onConfirm = { events += "confirm" },
            onDismissDialog = {},
            onDoneShown = {},
            onDismissRefreshError = {},
            onOpenChapter = { events += "chapter:$it" },
        )

    @Composable
    private fun Genres(state: GenresState) =
        GenresSection(
            state = state,
            onName = {},
            onSlug = {},
            onAdd = { events += "add" },
            onStartRename = { events += "rename:$it" },
            onRename = {},
            onSaveRename = {},
            onCancelRename = {},
            onRetired = { slug, retired -> events += "retired:$slug:$retired" },
            onConfirmRetire = { events += "confirm-retire" },
            onDismissRetire = {},
            onRetry = {},
            onRefresh = {},
            onDismissDone = {},
            onDismissRowError = {},
            onDismissRefreshError = {},
        )

    @Test
    fun novelsListShowsStatesAndOpensByTitle() {
        show { Novels(ModerationFixtures.novels) }
        composeRule.onNodeWithTag(ModerationTags.LIST).performScrollToNode(hasText("Paper boats"))
        composeRule.onNodeWithText(string(R.string.admin_showing_of, 2, 2), useUnmergedTree = true).assertExists()
        composeRule.onNode(hasTestTag(ModerationTags.NOVEL) and hasText("Paper boats")).performClick()
        assertEquals(listOf("open:n2"), events)
    }

    @Test
    fun filteredEmptyNovelsOfferClearFilters() {
        show {
            Novels(PagedListState(filters = NovelFilters(state = "taken_down"), status = ListStatus.EMPTY))
        }
        composeRule.onNodeWithText(string(R.string.admin_novels_no_match)).assertIsDisplayed()
        composeRule.onNodeWithTag(ModerationTags.CLEAR_FILTERS).performClick()
        assertEquals(listOf("filters:${NovelFilters()}"), events)
    }

    @Test
    fun publishedNovelOffersTakeDownNamedForTheNovel() {
        show { Novel(ModerationFixtures.novel) }
        composeRule.onNodeWithTag(ModerationTags.DETAIL).performScrollToNode(hasTestTag(ModerationTags.TAKE_DOWN))
        composeRule
            .onNode(hasContentDescription(string(R.string.admin_novel_take_down_for, "Moonlight over Kandy")))
            .performClick()
        assertEquals(listOf("takedown"), events)
        composeRule.onAllNodesWithTag(ModerationTags.RESTORE).assertCountEquals(0)
    }

    @Test
    fun takenDownNovelShowsReasonAndActingAdmin() {
        show { Novel(ModerationFixtures.novelTakenDown) }
        composeRule.onNodeWithTag(ModerationTags.DETAIL).performScrollToNode(hasTestTag(ModerationTags.RESTORE))
        composeRule.onNodeWithText(ModerationFixtures.moonTakenDown.moderation.reason!!).assertExists()
        composeRule.onNodeWithText("Taken down by admin", substring = true).assertExists()
        composeRule.onNodeWithTag(ModerationTags.RESTORE).performClick()
        composeRule.onNodeWithTag(ModerationTags.CHANGE_REASON).performClick()
        assertEquals(listOf("restore", "takedown"), events)
    }

    @Test
    fun publishedChaptersOpenAndNoDraftNoteIsShown() {
        show { Novel(ModerationFixtures.novel) }
        val note = string(R.string.admin_novel_chapters_note)
        composeRule.onNodeWithTag(ModerationTags.DETAIL).performScrollToNode(hasText(note))
        composeRule.onNodeWithText(note).assertExists()
        composeRule.onNodeWithTag(ModerationTags.DETAIL).performScrollToNode(hasText("2. Monsoon roads"))
        composeRule.onNode(hasTestTag(ModerationTags.CHAPTER) and hasText("2. Monsoon roads")).performClick()
        assertEquals(listOf("chapter:c2"), events)
    }

    @Test
    fun anEmptyReasonIsExplained() {
        show { Novel(ModerationFixtures.takedownDialog) }
        composeRule.onNodeWithText(string(R.string.admin_takedown_title, "Moonlight over Kandy")).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.admin_reason_required)).assertIsDisplayed()
    }

    @Test
    fun aRefusedTakedownKeepsTheDialogWithTheMessage() {
        show { Novel(ModerationFixtures.takedownRefused) }
        composeRule.onNodeWithTag(ModerationTags.ACTION_ERROR).assertIsDisplayed()
        // The service's English message is not shown; the refusal reads in the app's language.
        composeRule.onNodeWithText(string(R.string.admin_reason_refused)).assertExists()
        composeRule.onAllNodesWithText("reason must not contain control characters.").assertCountEquals(0)
        composeRule.onNodeWithTag(ModerationTags.CONFIRM).assertIsEnabled()
    }

    @Test
    fun aRestoreOnItsWayCannotBeSentTwice() {
        show { Novel(ModerationFixtures.restoreDialog) }
        composeRule.onNodeWithTag(ModerationTags.CONFIRM).assertIsNotEnabled()
    }

    @Test
    fun chapterShowsPlainTextAndNavigation() {
        show {
            ModeratedChapterScreen(
                state = ModerationFixtures.chapter,
                onBack = {},
                onRetry = {},
                onPrevious = { events += "previous" },
                onNext = { events += "next" },
            )
        }
        composeRule.onNodeWithText("Kasun lit the lantern and waited.").assertExists()
        composeRule.onNodeWithTag(ModerationTags.PREVIOUS).assertIsNotEnabled()
        composeRule.onNodeWithTag(ModerationTags.NEXT).performClick()
        assertEquals(listOf("next"), events)
    }

    @Test
    fun missingChapterShowsNotFound() {
        show {
            ModeratedChapterScreen(
                state =
                    ModeratedChapterState(
                        chapterId = "c9",
                        status = org.akbo.albedo.novels.domain.writer.PageStatus.ERROR,
                        error = org.akbo.albedo.novels.domain.novels.ContentError.NotFound,
                    ),
                onBack = {},
                onRetry = {},
                onPrevious = {},
                onNext = {},
            )
        }
        composeRule.onNodeWithText(string(R.string.admin_chapter_not_found)).assertIsDisplayed()
    }

    @Test
    fun genresShowRetiredSwitchesAndCounts() {
        show { Genres(ModerationFixtures.genres) }
        composeRule.onNodeWithTag(GenresTags.LIST).performScrollToNode(hasTestTag(GenresTags.retired("western")))
        composeRule.onNodeWithTag(GenresTags.retired("western")).assertIsOn()
        composeRule.onNodeWithTag(GenresTags.LIST).performScrollToNode(hasTestTag(GenresTags.retired("fantasy")))
        composeRule.onNodeWithTag(GenresTags.retired("fantasy")).assertIsOff()
        composeRule
            .onNodeWithTag(
                GenresTags.LIST,
            ).performScrollToNode(hasContentDescription(string(R.string.admin_genre_rename_for, "Fantasy")))
        composeRule
            .onNode(hasContentDescription(string(R.string.admin_genre_retired_switch, "Fantasy")))
            .performClick()
        composeRule.onNode(hasContentDescription(string(R.string.admin_genre_rename_for, "Fantasy"))).performClick()
        assertEquals(listOf("retired:fantasy:true", "rename:fantasy"), events)
    }

    @Test
    fun anExistingSlugIsShownOnTheSlugField() {
        show { Genres(ModerationFixtures.genresSlugTaken) }
        composeRule
            .onNodeWithText(
                string(R.string.admin_genre_slug_taken, "fantasy"),
                useUnmergedTree = true,
            ).assertExists()
    }

    @Test
    fun aGenreWithAChangeOnItsWayWaits() {
        show { Genres(ModerationFixtures.genresBusy) }
        composeRule.onNodeWithTag(GenresTags.LIST).performScrollToNode(hasTestTag(GenresTags.retired("romance")))
        composeRule.onNodeWithTag(GenresTags.retired("romance")).assertIsNotEnabled()
        composeRule.onNodeWithTag(GenresTags.LIST).performScrollToNode(hasTestTag(GenresTags.retired("western")))
        composeRule.onNodeWithTag(GenresTags.retired("western")).assertIsEnabled()
    }

    @Test
    fun retiringAGenreInUseAsks() {
        show { Genres(ModerationFixtures.genresConfirmRetire) }
        composeRule.onNodeWithText(string(R.string.admin_genre_retire_title, "Fantasy")).assertIsDisplayed()
        composeRule.onNodeWithTag(GenresTags.CONFIRM_RETIRE).performClick()
        assertEquals(listOf("confirm-retire"), events)
    }

    @Test
    fun addGenreWaitsForTheList() {
        show { Genres(GenresState(status = ListStatus.ERROR)) }
        composeRule.onNodeWithTag(GenresTags.ADD).assertIsNotEnabled()
    }
}
