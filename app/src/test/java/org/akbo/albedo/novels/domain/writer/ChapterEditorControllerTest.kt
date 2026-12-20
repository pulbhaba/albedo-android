package org.akbo.albedo.novels.domain.writer

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.akbo.albedo.novels.data.api.ApiFailure
import org.akbo.albedo.novels.data.api.ApiResult
import org.akbo.albedo.novels.data.novels.ChapterDraftDto
import org.akbo.albedo.novels.data.novels.ManuscriptChapterDto
import org.akbo.albedo.novels.data.novels.ManuscriptDto
import org.akbo.albedo.novels.data.novels.ModerationDto
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Executors

/** The editor on one thread, like the app's main thread, with a fake service. */
class ChapterEditorControllerTest {
    private val executor = Executors.newSingleThreadExecutor()
    private val dispatcher = executor.asCoroutineDispatcher()
    private val store = MemoryDraftStore()
    private val key = DraftKeys.of("writer", "n1", "c1")
    private val scopes = mutableListOf<CoroutineScope>()

    private var server = draft("Opening", "Server text", "t0")
    private var novel = ManuscriptDto(id = "n1", title = "Novel", status = "draft")
    private val saves = mutableListOf<SaveRequest>()

    /** Answers for the next saves; when empty, a save succeeds and moves `updatedAt`. */
    private val saveAnswers = ArrayDeque<ApiResult<ChapterDraftDto>>()
    private val publishAnswers = ArrayDeque<ApiResult<ManuscriptChapterDto>>()
    private var published = 0

    private fun draft(
        title: String,
        body: String,
        updatedAt: String,
        status: String = ManuscriptChapterDto.DRAFT,
        changes: Boolean = false,
    ) = ChapterDraftDto(
        chapterId = "c1",
        title = title,
        status = status,
        hasUnpublishedChanges = changes,
        updatedAt = updatedAt,
        body = body,
    )

    private fun controller(): ChapterEditorController {
        val scope = CoroutineScope(SupervisorJob() + dispatcher).also { scopes += it }
        return ChapterEditorController(
            scope = scope,
            loadChapter = { ApiResult.Success(server) },
            loadNovel = { ApiResult.Success(novel) },
            save = { request ->
                saves += request
                saveAnswers.removeFirstOrNull()
                    ?: ApiResult.Success(
                        draft(request.title ?: server.title, request.body, "t${saves.size}").also { server = it },
                    )
            },
            publishChapter = {
                published++
                publishAnswers.removeFirstOrNull()
                    ?: ApiResult.Success(
                        server.asChapter().copy(status = ManuscriptChapterDto.PUBLISHED, updatedAt = "tp"),
                    )
            },
            unpublishChapter = {
                ApiResult.Success(server.asChapter().copy(status = ManuscriptChapterDto.DRAFT, updatedAt = "tu"))
            },
            copies = LocalCopies(store, scope, dispatcher),
            storageKey = key,
            now = { 5L },
            autosaveDelay = 30,
            retryDelay = { 20 },
            localCopyDelay = 10,
        )
    }

    @After
    fun tearDown() {
        scopes.forEach { it.cancel() }
        executor.shutdownNow()
    }

    private fun test(block: suspend CoroutineScope.() -> Unit) =
        runBlocking(dispatcher) { withTimeout(10_000) { block() } }

    private suspend fun until(condition: () -> Boolean) {
        while (!condition()) delay(5)
    }

    private suspend fun loaded(): ChapterEditorController =
        controller().also { editor ->
            editor.load()
            until { editor.state.value.status == PageStatus.READY }
        }

    @Test
    fun `typing autosaves and a clean editor leaves at once`() =
        test {
            val editor = loaded()
            assertEquals("Server text", editor.state.value.body)
            editor.editBody("Server text, more")
            until { editor.state.value.save.status == SaveStatus.SAVED }
            assertEquals(SaveRequest("Server text, more", null, "t0"), saves.single())
            editor.leave()
            assertEquals(LeaveState.LEFT, editor.state.value.leave)
        }

    @Test
    fun `leaving with text that cannot be saved asks, and the text survives a restart`() =
        test {
            val editor = loaded()
            saveAnswers += ApiResult.Failure(ApiFailure.Http(400, "Body too long.", "body"))
            editor.editBody("Words that must not be lost")
            editor.leave()
            until { editor.state.value.leave == LeaveState.ASK }
            editor.leaveAnyway()
            editor.close()
            until { store.drafts[key]?.body == "Words that must not be lost" }

            // A new editor (after the app restarted) offers the copy.
            val reopened = loaded()
            until { reopened.state.value.offered != null }
            assertEquals(
                "Words that must not be lost",
                reopened.state.value.offered
                    ?.body,
            )
            assertEquals("Server text", reopened.state.value.body)
            reopened.restoreOffered()
            assertEquals("Words that must not be lost", reopened.state.value.body)
            assertNull(reopened.state.value.offered)
            until { reopened.state.value.save.status == SaveStatus.SAVED }
            until { store.drafts.isEmpty() }
        }

    @Test
    fun `typing keeps a copy on the device before any save answers`() =
        test {
            val editor = loaded()
            saveAnswers += ApiResult.Failure(ApiFailure.Network)
            editor.editBody("Draft in progress")
            until { store.drafts[key]?.body == "Draft in progress" }
            editor.close()
        }

    @Test
    fun `publish saves first, then asks, and the takedown blocks it`() =
        test {
            val editor = loaded()
            editor.editBody("Ready to publish")
            editor.publish()
            until { editor.state.value.confirm == EditorConfirm.PUBLISH }
            assertEquals("the text was saved before asking", "Ready to publish", saves.last().body)
            assertEquals(0, published)
            editor.confirm()
            until { editor.state.value.message is EditorMessage.Published }
            assertEquals(1, published)
            assertEquals(ChapterState.PUBLISHED, editor.state.value.chapterState)

            novel = novel.copy(moderation = ModerationDto(ManuscriptDto.TAKEN_DOWN, "Spam", null))
            publishAnswers += ApiResult.Failure(ApiFailure.Http(409, "Taken down"))
            editor.editBody("Ready to publish, edited")
            editor.publish()
            until { editor.state.value.confirm == EditorConfirm.PUBLISH }
            editor.confirm()
            until { editor.state.value.message == EditorMessage.PublishBlocked }
            until { editor.state.value.takenDown }
            editor.dismissMessage()
            editor.publish()
            assertEquals(EditorMessage.PublishBlocked, editor.state.value.message)
            assertEquals(2, published)
        }

    @Test
    fun `publish is not offered while the text cannot be saved`() =
        test {
            val editor = loaded()
            saveAnswers += ApiResult.Failure(ApiFailure.Http(409, "conflict"))
            editor.editBody("Mine")
            editor.publish()
            until { editor.state.value.message == EditorMessage.SaveFirst }
            assertNull(editor.state.value.confirm)
            assertEquals(0, published)
        }

    @Test
    fun `a conflict shows both versions and the writer chooses`() =
        test {
            val editor = loaded()
            saveAnswers += ApiResult.Failure(ApiFailure.Http(409, "conflict"))
            server = draft("Opening", "Changed on another device", "t-other")
            editor.editBody("My version")
            until {
                editor.state.value.conflict
                    ?.server != null
            }
            assertEquals(
                "Changed on another device",
                editor.state.value.conflict
                    ?.server
                    ?.body,
            )
            assertEquals("My version", editor.state.value.body)

            // Load the saved version: the writer's text is kept to restore.
            editor.loadSaved()
            assertEquals("Changed on another device", editor.state.value.body)
            assertEquals(
                "My version",
                editor.state.value.offered
                    ?.body,
            )
            assertEquals(EditorMessage.LoadedSaved, editor.state.value.message)
            until { store.drafts[DraftKeys.offered(key)]?.body == "My version" }

            // Restore it and keep it over the other version.
            editor.restoreOffered()
            saveAnswers += ApiResult.Failure(ApiFailure.Http(409, "conflict"))
            until {
                editor.state.value.conflict
                    ?.loading == false
            }
            editor.keepMine()
            until { editor.state.value.save.status == SaveStatus.SAVED }
            assertNull("keep my text skips the check", saves.last().baseUpdatedAt)
            assertEquals("My version", saves.last().body)
        }

    @Test
    fun `a blank title is not saved and the previous title stays`() =
        test {
            val editor = loaded()
            editor.titleFocus(true)
            editor.editTitle("  ")
            editor.titleFocus(false)
            assertTrue(editor.state.value.titleBlank)
            delay(80)
            assertTrue(saves.none { it.title != null })

            editor.titleFocus(true)
            editor.editTitle("A new title")
            editor.titleFocus(false)
            until { saves.any { it.title == "A new title" } }
        }
}
