package org.akbo.albedo.novels

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.akbo.albedo.novels.domain.writer.ChapterAction
import org.akbo.albedo.novels.domain.writer.DashboardState
import org.akbo.albedo.novels.domain.writer.EditorState
import org.akbo.albedo.novels.domain.writer.MyNovelsState
import org.akbo.albedo.novels.domain.writer.NovelFormState
import org.akbo.albedo.novels.ui.components.StateTags
import org.akbo.albedo.novels.ui.theme.AlbedoTheme
import org.akbo.albedo.novels.ui.writer.ChapterEditorScreen
import org.akbo.albedo.novels.ui.writer.CoverSection
import org.akbo.albedo.novels.ui.writer.CoverTags
import org.akbo.albedo.novels.ui.writer.DashboardTags
import org.akbo.albedo.novels.ui.writer.EditorTags
import org.akbo.albedo.novels.ui.writer.MyNovelsScreen
import org.akbo.albedo.novels.ui.writer.MyNovelsTags
import org.akbo.albedo.novels.ui.writer.NovelDashboardScreen
import org.akbo.albedo.novels.ui.writer.NovelFormScreen
import org.akbo.albedo.novels.ui.writer.NovelFormTags
import org.akbo.albedo.novels.ui.writer.WriterTags
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The writer screens rendered from fixture states; no server involved. */
@RunWith(AndroidJUnit4::class)
class WriterScreensTest {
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
    private fun MyNovels(state: MyNovelsState) =
        MyNovelsScreen(
            state = state,
            onRetry = { events += "retry" },
            onRefresh = {},
            onLoadMore = {},
            onDismissRefreshError = {},
            onNewNovel = { events += "new" },
            onOpenNovel = { events += "open:$it" },
        )

    @Composable
    private fun Dashboard(state: DashboardState) =
        NovelDashboardScreen(
            state = state,
            onBack = {},
            onRetry = {},
            onRefresh = {},
            onSettings = { events += "settings" },
            onNewChapter = { events += "new-chapter" },
            onMove = { id, delta -> events += "move:$id:$delta" },
            onAction = { id, action -> events += "action:$id:$action" },
            onMessageShown = {},
            onDismissRefreshError = {},
        )

    @Composable
    private fun Form(
        state: NovelFormState,
        title: String = "The Lantern Road",
    ) = NovelFormScreen(
        state = state,
        onBack = { events += "back" },
        onRetry = {},
        onRetryGenres = {},
        onEdit = {},
        onSubmit = { events += "submit" },
        onTagInput = {},
        onCommitTags = {},
        confirmsDelete = { it.trim() == title },
        onDelete = { events += "delete:$it" },
        onDismissDeleteError = {},
    )

    @Test
    fun myNovelsShowsStatusesCountsAndOpensANovel() {
        show { MyNovels(WriterFixtures.myNovels) }
        composeRule.onNodeWithText("The Lantern Road").assertIsDisplayed()
        composeRule.onNodeWithTag(MyNovelsTags.LIST).performScrollToNode(hasText("Night Market Ledger"))
        composeRule.onNodeWithText(string(R.string.novel_state_taken_down)).assertIsDisplayed()
        composeRule.onNodeWithTag(MyNovelsTags.LIST).performScrollToNode(hasText("The Lantern Road"))
        composeRule.onAllNodesWithTag(MyNovelsTags.NOVEL).onFirst().performClick()
        assertEquals(listOf("open:n1"), events)
    }

    @Test
    fun emptyAndErrorStatesAreDistinct() {
        show { MyNovels(WriterFixtures.myNovelsEmpty) }
        composeRule.onNodeWithText(string(R.string.my_novels_empty_title)).assertIsDisplayed()
        composeRule.onNodeWithTag(MyNovelsTags.NEW_NOVEL).performClick()
        assertEquals(listOf("new"), events)
        composeRule.onNodeWithTag(StateTags.ERROR).assertDoesNotExist()
    }

    @Test
    fun errorStateOffersTryAgain() {
        show { MyNovels(WriterFixtures.myNovelsError) }
        composeRule.onNodeWithTag(StateTags.ERROR).assertIsDisplayed()
        composeRule.onNodeWithTag(StateTags.EMPTY).assertDoesNotExist()
        composeRule.onNodeWithText(string(R.string.action_try_again)).performClick()
        assertEquals(listOf("retry"), events)
    }

    @Test
    fun publishingADraftAsksWithWhatReadersWillSee() {
        show { Dashboard(WriterFixtures.dashboardDraftNovel) }
        composeRule.onNodeWithTag(DashboardTags.PUBLISH).performClick()
        composeRule.onNodeWithText(string(R.string.confirm_publish_title, "Harbour lights")).assertIsDisplayed()
        // The first published chapter publishes the novel too.
        composeRule
            .onNodeWithText(string(R.string.confirm_publish_first), substring = true)
            .assertIsDisplayed()
        assertEquals(emptyList<String>(), events)
        composeRule.onNodeWithTag(DashboardTags.CONFIRM).performClick()
        assertEquals(listOf("action:s1:${ChapterAction.PUBLISH}"), events)
    }

    @Test
    fun actionsAndMovesNameTheChapter() {
        show { Dashboard(WriterFixtures.dashboard) }
        composeRule
            .onNodeWithTag(DashboardTags.LIST)
            .performScrollToNode(hasContentDescription(string(R.string.dashboard_move_down, "Lanterns at low tide")))
        composeRule
            .onNodeWithContentDescription(string(R.string.dashboard_move_down, "Lanterns at low tide"))
            .performClick()
        assertEquals(listOf("move:c2:1"), events)
        composeRule
            .onNodeWithContentDescription(
                string(R.string.dashboard_move_up, "The drowned gate"),
            ).assertIsNotEnabled()
        val publishChanges =
            string(R.string.dashboard_action_label, string(R.string.action_publish_changes), "Lanterns at low tide")
        composeRule.onNodeWithContentDescription(publishChanges).assertIsEnabled()
    }

    @Test
    fun takenDownNovelShowsTheReasonAndCannotPublish() {
        show { Dashboard(WriterFixtures.dashboardTakenDown) }
        composeRule.onNodeWithTag(WriterTags.TAKEDOWN).assertIsDisplayed()
        composeRule
            .onNodeWithText("The synopsis links to an unrelated shop.", substring = true)
            .assertIsDisplayed()
        composeRule
            .onNodeWithTag(DashboardTags.LIST)
            .performScrollToNode(hasTestTag(DashboardTags.PUBLISH))
        composeRule.onNodeWithTag(DashboardTags.PUBLISH).assertIsNotEnabled()
        // Unpublishing still works.
        composeRule.onNodeWithTag(DashboardTags.UNPUBLISH).assertIsEnabled()
    }

    @Test
    fun formShowsErrorsUnderTheirFields() {
        show { Form(WriterFixtures.newNovelWithErrors) }
        composeRule.onNodeWithText(string(R.string.error_novel_title_required)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.error_cover_url_invalid)).assertIsDisplayed()
    }

    @Test
    fun deletingTheNovelNeedsItsTitle() {
        show { Form(WriterFixtures.settings) }
        composeRule.onNodeWithTag(NovelFormTags.DELETE).performScrollTo()
        composeRule.onNodeWithTag(NovelFormTags.DELETE).performClick()
        composeRule.onNodeWithTag(NovelFormTags.DELETE_CONFIRM).assertIsNotEnabled()
        composeRule.onNodeWithTag(NovelFormTags.DELETE_CONFIRM_TEXT).performTextInput("The Lantern Road")
        composeRule.onNodeWithTag(NovelFormTags.DELETE_CONFIRM).assertIsEnabled().performClick()
        assertEquals(listOf("delete:The Lantern Road"), events)
    }

    @Composable
    private fun Editor(state: EditorState) =
        ChapterEditorScreen(
            state = state,
            onBack = { events += "back" },
            onRetryLoad = {},
            onTitle = {},
            onTitleFocus = {},
            onBody = {},
            onRetrySave = { events += "retry-save" },
            onRestore = { events += "restore" },
            onDiscardCopy = { events += "discard" },
            onRetryCopies = {},
            onKeepMine = { events += "keep-mine" },
            onLoadSaved = { events += "load-saved" },
            onPublish = { events += "publish" },
            onUnpublish = { events += "unpublish" },
            onConfirm = {},
            onDismissConfirm = {},
            onLeaveAnyway = {},
            onStay = {},
            onMessageShown = {},
        )

    @Test
    fun editorShowsTheSaveStatusAndOffersTheDeviceCopy() {
        show { Editor(WriterFixtures.editorOffline) }
        composeRule.onNodeWithText(string(R.string.editor_offline)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.editor_copy_title)).assertIsDisplayed()
        composeRule.onNodeWithTag(EditorTags.RESTORE).performClick()
        composeRule.onNodeWithTag(EditorTags.RETRY).performClick()
        assertEquals(listOf("restore", "retry-save"), events)
    }

    @Test
    fun conflictShowsBothVersionsAndBothChoices() {
        show { Editor(WriterFixtures.editorConflict) }
        composeRule.onNodeWithText("The version saved on another device.").assertIsDisplayed()
        composeRule
            .onAllNodesWithText("My version of the chapter, typed on this phone.")
            .onFirst()
            .assertExists()
        composeRule.onNodeWithTag(EditorTags.KEEP_MINE).performClick()
        composeRule.onNodeWithTag(EditorTags.LOAD_SAVED).performClick()
        assertEquals(listOf("keep-mine", "load-saved"), events)
    }

    @Test
    fun editorCannotPublishWhileTakenDown() {
        show { Editor(WriterFixtures.editorTakenDown) }
        composeRule.onNodeWithTag(WriterTags.TAKEDOWN).assertExists()
        composeRule.onNodeWithTag(EditorTags.PUBLISH).performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun coverUploadShowsProgressAndCancel() {
        show {
            CoverSection(
                novel = WriterFixtures.saltAndSilk,
                state = WriterFixtures.coverUploading,
                onPick = {},
                onCancel = { events += "cancel" },
                onRemove = {},
            )
        }
        composeRule.onNodeWithTag(CoverTags.PROGRESS).assertIsDisplayed()
        composeRule.onNodeWithTag(CoverTags.CANCEL).performClick()
        assertEquals(listOf("cancel"), events)
        composeRule.onNodeWithTag(CoverTags.UPLOAD).assertDoesNotExist()
    }

    @Test
    fun coverProblemsAreExplained() {
        show {
            CoverSection(
                novel = WriterFixtures.saltAndSilk,
                state = WriterFixtures.coverTooSmall,
                onPick = {},
                onCancel = {},
                onRemove = {},
            )
        }
        val message = context.resources.getQuantityString(R.plurals.cover_too_small, 200, 150, 220, 200)
        composeRule.onNodeWithText(message).assertIsDisplayed()
    }

    @Test
    fun anOlderDeviceCopyWarnsBeforeRestoring() {
        show { Editor(WriterFixtures.editorOffline.copy(offeredStale = true)) }
        composeRule
            .onNodeWithText(string(R.string.editor_copy_stale), substring = true)
            .assertExists()
    }
}
