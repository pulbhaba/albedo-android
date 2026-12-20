package org.akbo.albedo.novels

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.akbo.albedo.novels.domain.AppArea
import org.akbo.albedo.novels.domain.Roles
import org.akbo.albedo.novels.domain.novels.LibraryMessage
import org.akbo.albedo.novels.domain.novels.LibraryState
import org.akbo.albedo.novels.domain.novels.RemovedNovel
import org.akbo.albedo.novels.ui.components.StateTags
import org.akbo.albedo.novels.ui.library.LibraryScreen
import org.akbo.albedo.novels.ui.library.LibraryTags
import org.akbo.albedo.novels.ui.signedin.FORBIDDEN_TAG
import org.akbo.albedo.novels.ui.signedin.SignedInShell
import org.akbo.albedo.novels.ui.signedin.openArea
import org.akbo.albedo.novels.ui.theme.AlbedoTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The Library screen rendered from fixture states; no server involved. */
@RunWith(AndroidJUnit4::class)
class LibraryScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun string(
        id: Int,
        vararg args: Any,
    ): String = context.getString(id, *args)

    private val events = mutableListOf<String>()

    private fun show(content: @Composable () -> Unit) = composeRule.setContent { AlbedoTheme { content() } }

    @Composable
    private fun Library(state: LibraryState) =
        LibraryScreen(
            state = state,
            onRetry = { events += "retry" },
            onRefresh = { events += "refresh" },
            onOpenNovel = { events += "open:$it" },
            onContinue = { item, chapterId -> events += "continue:${item.novel.id}:$chapterId" },
            onStart = { events += "start:$it" },
            onRemove = { events += "remove:$it" },
            onUndo = { events += "undo" },
            onUndoDismissed = { events += "undo-dismissed" },
            onMessageShown = { events += "message-shown" },
            onDismissRefreshError = { events += "dismiss-refresh" },
            onBrowseNovels = { events += "browse" },
        )

    @Test
    fun libraryShowsProgressUnreadLatestChapterAndTheNewChapterBadge() {
        show { Library(NovelFixtures.library) }

        composeRule.onNodeWithText("The Lantern Road").assertIsDisplayed()
        val unread = context.resources.getQuantityString(R.plurals.library_unread, 1, 1)
        composeRule.onNodeWithText("${string(R.string.library_read_up_to, 2, 3)} · $unread").assertIsDisplayed()
        composeRule
            .onNodeWithText("Chapter 3 · The Ferryman's Lamp", substring = true)
            .assertIsDisplayed()
        // Only the novel with a chapter published after the last save has the badge.
        // The badge's tag lives inside the row's merged semantics.
        val badges = composeRule.onAllNodesWithTag(LibraryTags.NEW_CHAPTER, useUnmergedTree = true)
        assertEquals(1, badges.fetchSemanticsNodes().size)
        composeRule
            .onNodeWithText("${string(R.string.library_read_up_to, 24, 24)} · ${string(R.string.library_caught_up)}")
            .assertIsDisplayed()

        composeRule.onAllNodesWithTag(LibraryTags.CONTINUE).onFirst().performClick()
        composeRule.onAllNodesWithTag(LibraryTags.NOVEL).onFirst().performClick()
        composeRule.onNodeWithTag(LibraryTags.LIST).performScrollToNode(hasTestTag(LibraryTags.START))
        composeRule.onNodeWithText(string(R.string.library_not_started)).assertIsDisplayed()
        composeRule.onNodeWithTag(LibraryTags.START).performClick()

        assertEquals(listOf("continue:n-lantern:c2", "open:n-lantern", "start:n-ninth"), events)
    }

    @Test
    fun loadingEmptyAndErrorAreDistinct() {
        var state by mutableStateOf(NovelFixtures.libraryLoading)
        show { Library(state) }
        composeRule.onNodeWithTag(StateTags.LOADING).assertIsDisplayed()
        composeRule.onNodeWithTag(StateTags.EMPTY).assertDoesNotExist()

        state = NovelFixtures.libraryEmpty
        composeRule.onNodeWithText(string(R.string.library_empty_title)).assertIsDisplayed()
        composeRule.onNodeWithTag(StateTags.ERROR).assertDoesNotExist()
        composeRule.onNodeWithTag(LibraryTags.BROWSE).performClick()

        state = NovelFixtures.libraryError
        composeRule.onNodeWithTag(StateTags.EMPTY).assertDoesNotExist()
        composeRule.onNodeWithText(string(R.string.library_error_title)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.error_content_unreachable)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.action_try_again)).performClick()

        assertEquals(listOf("browse", "retry"), events)
    }

    @Test
    fun aFailedRefreshKeepsTheListWithANotice() {
        show { Library(NovelFixtures.libraryRefreshFailed) }

        composeRule.onNodeWithTag(LibraryTags.REFRESH_FAILED).assertIsDisplayed()
        composeRule.onNodeWithText("The Lantern Road").assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.action_try_again)).performClick()

        assertEquals(listOf("refresh"), events)
    }

    @Test
    fun removeThenUndo() {
        var state by mutableStateOf(NovelFixtures.library)
        show { Library(state) }

        composeRule.onAllNodesWithTag(LibraryTags.REMOVE).onFirst().performClick()
        assertEquals("remove:n-lantern", events.last())

        // Time moves only when the test says so, so the snackbar cannot time out first.
        composeRule.mainClock.autoAdvance = false
        val removed = NovelFixtures.libraryItems.first()
        state = NovelFixtures.library.copy(items = NovelFixtures.libraryItems.drop(1), undo = RemovedNovel(removed, 0))
        composeRule.mainClock.advanceTimeBy(SETTLE_MILLIS)
        composeRule.onNodeWithText(string(R.string.library_removed, "The Lantern Road")).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.action_undo)).performClick()
        composeRule.mainClock.advanceTimeBy(SETTLE_MILLIS)

        assertEquals("undo", events.last())
    }

    @Test
    fun aFailedRemovalIsReported() {
        composeRule.mainClock.autoAdvance = false
        show {
            Library(
                NovelFixtures.library.copy(
                    message = LibraryMessage.RemoveFailed("The Lantern Road", NovelFixtures.libraryError.error!!),
                ),
            )
        }
        composeRule.mainClock.advanceTimeBy(SETTLE_MILLIS)

        composeRule
            .onNodeWithText(string(R.string.library_remove_failed_named, "The Lantern Road", ""), substring = true)
            .assertIsDisplayed()
        assertTrue(events.isEmpty())
    }

    private fun assertLibraryForbidden(roles: Set<String>) {
        lateinit var navController: NavHostController
        show {
            navController = rememberNavController()
            SignedInShell(roles = roles, navController = navController) { area, _ -> Text("content:${area.name}") }
        }
        composeRule.onNodeWithText(string(R.string.area_library)).assertDoesNotExist()

        composeRule.runOnIdle { navController.openArea(AppArea.LIBRARY) }

        composeRule.onNodeWithTag(FORBIDDEN_TAG).assertIsDisplayed()
        composeRule.onNodeWithText("content:LIBRARY").assertDoesNotExist()
    }

    @Test
    fun aReaderSeesTheLibraryTab() {
        show { SignedInShell(roles = setOf(Roles.USER)) { area, _ -> Text("content:${area.name}") } }

        composeRule.onNodeWithText(string(R.string.area_library)).performClick()

        composeRule.onNodeWithText("content:LIBRARY").assertIsDisplayed()
    }

    @Test
    fun anEditorOnlyAccountCannotOpenTheLibrary() = assertLibraryForbidden(setOf(Roles.EDITOR))

    @Test
    fun anAdminOnlyAccountCannotOpenTheLibrary() = assertLibraryForbidden(setOf(Roles.ADMIN))

    private companion object {
        /** Long enough for a snackbar to appear or go, far shorter than its timeout. */
        const val SETTLE_MILLIS = 1_000L
    }
}
