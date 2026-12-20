package org.akbo.albedo.novels

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.akbo.albedo.novels.domain.AppArea
import org.akbo.albedo.novels.domain.Roles
import org.akbo.albedo.novels.ui.components.StateTags
import org.akbo.albedo.novels.ui.novels.CatalogScreen
import org.akbo.albedo.novels.ui.novels.CatalogState
import org.akbo.albedo.novels.ui.novels.CatalogTags
import org.akbo.albedo.novels.ui.novels.NovelScreen
import org.akbo.albedo.novels.ui.novels.NovelState
import org.akbo.albedo.novels.ui.novels.NovelTags
import org.akbo.albedo.novels.ui.novels.ReaderScreen
import org.akbo.albedo.novels.ui.novels.ReaderState
import org.akbo.albedo.novels.ui.novels.ReaderTags
import org.akbo.albedo.novels.ui.signedin.FORBIDDEN_TAG
import org.akbo.albedo.novels.ui.signedin.SignedInShell
import org.akbo.albedo.novels.ui.signedin.openArea
import org.akbo.albedo.novels.ui.theme.AlbedoTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The catalog, novel page and reader rendered from fixture states; no server involved. */
@RunWith(AndroidJUnit4::class)
class NovelsScreensTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun string(
        id: Int,
        vararg args: Any,
    ): String = context.getString(id, *args)

    private val events = mutableListOf<String>()

    private fun show(content: @Composable () -> Unit) = composeRule.setContent { AlbedoTheme { content() } }

    private fun showCatalog(state: CatalogState) =
        show {
            CatalogScreen(
                state = state,
                onSearchChange = { events += "search:$it" },
                onSearch = { events += "apply" },
                onGenre = { events += "genre:$it" },
                onStatus = { events += "status:$it" },
                onSort = { events += "sort:$it" },
                onClearFilters = { events += "clear" },
                onRetry = { events += "retry" },
                onLoadMore = { events += "more" },
                onRetryLoadMore = { events += "retry-more" },
                onOpenNovel = { events += "open:${it.id}" },
            )
        }

    private fun showNovel(state: NovelState) =
        show {
            NovelScreen(
                state = state,
                onBack = { events += "back" },
                onRetry = { events += "retry" },
                onOpenChapter = { events += "chapter:$it" },
                onToggleLibrary = { events += "library" },
            )
        }

    private fun showReader(state: ReaderState) =
        show {
            ReaderScreen(
                state = state,
                onBack = { events += "back" },
                onOpenChapter = { events += "chapter:$it" },
                onRetry = { events += "retry" },
                onRetryContents = { events += "retry-contents" },
                onUserScrolled = { },
                onBackground = { },
                onSettingsChange = { events += "settings:${it.theme}" },
            )
        }

    @Test
    fun catalogShowsNovelsAndOpensOne() {
        showCatalog(NovelFixtures.catalog)

        composeRule.onNodeWithText("The Lantern Road").assertIsDisplayed()
        composeRule.onNodeWithText("Nimali Perera").assertIsDisplayed()
        composeRule
            .onNodeWithText(
                context.resources.getQuantityString(R.plurals.catalog_result_count, 41, 41),
            ).assertIsDisplayed()
        composeRule.onAllNodesWithTag(CatalogTags.NOVEL).onFirst().performClick()

        assertEquals("open:n-lantern", events.last())
    }

    @Test
    fun catalogSearchAndFiltersReportChanges() {
        // No rows, so the menu entries are the only matching texts.
        var state by mutableStateOf(NovelFixtures.catalogEmpty)
        show {
            CatalogScreen(
                state = state,
                onSearchChange = {
                    events += "search:$it"
                    state = state.copy(searchText = it)
                },
                onSearch = { events += "apply" },
                onGenre = { events += "genre:$it" },
                onStatus = { events += "status:$it" },
                onSort = { events += "sort:$it" },
                onClearFilters = {},
                onRetry = {},
                onLoadMore = { events += "more" },
                onRetryLoadMore = {},
                onOpenNovel = {},
            )
        }

        composeRule.onNodeWithTag(CatalogTags.SEARCH).performTextInput("road")
        composeRule.onNodeWithTag(CatalogTags.STATUS).performScrollTo().performClick()
        composeRule.onNodeWithText(string(R.string.status_completed)).performClick()
        composeRule.onNodeWithTag(CatalogTags.GENRE).performScrollTo().performClick()
        composeRule.onNodeWithText("Mystery").performClick()
        composeRule.onNodeWithTag(CatalogTags.SORT).performScrollTo().performClick()
        composeRule.onNodeWithText(string(R.string.sort_popular)).performClick()

        assertEquals(listOf("search:road", "status:COMPLETED", "genre:mystery", "sort:POPULAR"), events)
    }

    @Test
    fun loadingEmptyAndErrorAreDistinct() {
        var state by mutableStateOf(NovelFixtures.catalogLoading)
        show {
            CatalogScreen(
                state = state,
                onSearchChange = {},
                onSearch = {},
                onGenre = {},
                onStatus = {},
                onSort = {},
                onClearFilters = { events += "clear" },
                onRetry = { events += "retry" },
                onLoadMore = {},
                onRetryLoadMore = {},
                onOpenNovel = {},
            )
        }
        composeRule.onNodeWithTag(StateTags.LOADING).assertIsDisplayed()

        state = NovelFixtures.catalogNoMatch
        composeRule.onNodeWithText(string(R.string.catalog_no_match_title)).assertIsDisplayed()
        composeRule.onNodeWithTag(StateTags.ERROR).assertDoesNotExist()
        composeRule.onNodeWithText(string(R.string.clear_filters)).performClick()

        state = NovelFixtures.catalogEmpty
        composeRule.onNodeWithText(string(R.string.catalog_empty_title)).assertIsDisplayed()

        state = NovelFixtures.catalogError
        composeRule.onNodeWithTag(StateTags.EMPTY).assertDoesNotExist()
        composeRule.onNodeWithText(string(R.string.error_content_unreachable)).assertIsDisplayed()
        composeRule.onNodeWithTag(CatalogTags.GENRE).assertDoesNotExist()
        composeRule.onNodeWithText(string(R.string.action_try_again)).performClick()

        assertEquals(listOf("clear", "retry"), events)
    }

    @Test
    fun novelPageContinuesTheSavedChapter() {
        showNovel(NovelFixtures.novel)

        composeRule.onNodeWithTag(NovelTags.PRIMARY_ACTION).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.continue_reading, 2)).assertIsDisplayed().performClick()
        composeRule.onNodeWithTag(NovelTags.LIST).performScrollToNode(hasTestTag(NovelTags.LIBRARY_TOGGLE))
        composeRule.onNodeWithText(string(R.string.in_library)).assertIsDisplayed()
        composeRule.onNodeWithTag(NovelTags.LIBRARY_TOGGLE).performClick()
        composeRule.onNodeWithTag(NovelTags.LIST).performScrollToNode(hasText("A Memory Not Mine"))
        composeRule.onNodeWithText("A Memory Not Mine").performClick()

        assertEquals(listOf("chapter:c2", "library", "chapter:c3"), events)
    }

    @Test
    fun novelPageStartsAtChapterOneWithoutProgress() {
        showNovel(NovelFixtures.novelUnstarted)

        composeRule.onNodeWithText(string(R.string.start_reading)).assertIsDisplayed().performClick()
        composeRule.onNodeWithTag(NovelTags.LIST).performScrollToNode(hasTestTag(NovelTags.LIBRARY_TOGGLE))
        composeRule.onNodeWithText(string(R.string.add_to_library)).assertIsDisplayed()

        assertEquals(listOf("chapter:c1"), events)
    }

    @Test
    fun missingNovelShowsNotFound() {
        showNovel(NovelFixtures.novelNotFound)

        composeRule.onNodeWithText(string(R.string.novel_not_found_title)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.browse_novels)).performClick()

        assertEquals(listOf("back"), events)
    }

    @Test
    fun readerShowsTheChapterAndMovesBetweenChapters() {
        showReader(NovelFixtures.readerMiddle)

        composeRule.onNodeWithText(string(R.string.chapter_of, 2, 3)).assertIsDisplayed()
        composeRule.onNodeWithText("Salt and Lamp Oil").assertIsDisplayed()
        composeRule.onNodeWithText("The rain had not stopped", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag(ReaderTags.END_MESSAGE).assertDoesNotExist()
        composeRule
            .onAllNodesWithTag(ReaderTags.PREVIOUS)
            .onFirst()
            .assertIsEnabled()
            .performClick()
        composeRule.onAllNodesWithTag(ReaderTags.NEXT).onFirst().performClick()

        assertEquals(listOf("chapter:c1", "chapter:c3"), events)
    }

    @Test
    fun theLastChapterShowsTheEndMessage() {
        showReader(NovelFixtures.readerLast)

        composeRule.onNodeWithTag(ReaderTags.END_MESSAGE).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.end_of_chapters)).assertIsDisplayed()
        composeRule.onAllNodesWithTag(ReaderTags.NEXT).onFirst().assertIsNotEnabled()
    }

    @Test
    fun theContentsSheetOpensAChapter() {
        showReader(NovelFixtures.readerMiddle)

        composeRule.onNodeWithTag(ReaderTags.CONTENTS).performClick()
        composeRule.onNodeWithText("The Last Lit Road").performClick()

        assertEquals(listOf("chapter:c1"), events)
    }

    @Test
    fun readerSettingsChangeTheTheme() {
        showReader(NovelFixtures.readerMiddle)

        composeRule.onNodeWithTag(ReaderTags.SETTINGS).performClick()
        composeRule.onNodeWithText(string(R.string.theme_sepia)).performClick()

        assertEquals(listOf("settings:SEPIA"), events)
    }

    @Test
    fun aMissingChapterShowsItsOwnMessage() {
        showReader(NovelFixtures.readerNotFound)

        composeRule.onNodeWithTag(ReaderTags.NOT_FOUND).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.chapter_not_found_title)).assertIsDisplayed()
    }

    private fun assertNovelsForbidden(roles: Set<String>) {
        lateinit var navController: NavHostController
        show {
            navController = rememberNavController()
            SignedInShell(roles = roles, navController = navController) { area, _ -> Text("content:${area.name}") }
        }
        composeRule.onNodeWithText(string(R.string.area_novels)).assertDoesNotExist()

        composeRule.runOnIdle { navController.openArea(AppArea.NOVELS) }

        composeRule.onNodeWithTag(FORBIDDEN_TAG).assertIsDisplayed()
        composeRule.onNodeWithText("content:NOVELS").assertDoesNotExist()
    }

    @Test
    fun anEditorOnlyAccountCannotOpenNovels() = assertNovelsForbidden(setOf(Roles.EDITOR))

    @Test
    fun anAdminOnlyAccountCannotOpenNovels() = assertNovelsForbidden(setOf(Roles.ADMIN))
}
