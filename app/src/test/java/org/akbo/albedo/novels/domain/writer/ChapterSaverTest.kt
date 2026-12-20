package org.akbo.albedo.novels.domain.writer

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.akbo.albedo.novels.data.api.ApiClients
import org.akbo.albedo.novels.data.api.ApiFailure
import org.akbo.albedo.novels.data.api.ApiResult
import org.akbo.albedo.novels.data.api.ManuscriptsApi
import org.akbo.albedo.novels.data.novels.ChapterDraftDto
import org.akbo.albedo.novels.data.novels.ManuscriptsRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** An in-memory [DraftStore]; keys in [unreadable] behave like copies the Keystore cannot open. */
class MemoryDraftStore : DraftStore {
    val drafts = ConcurrentHashMap<String, LocalDraft>()
    val unreadable: MutableSet<String> = ConcurrentHashMap.newKeySet()
    val aside = ConcurrentHashMap<String, MutableMap<String, LocalDraft?>>()
    private var asideCount = 0

    /** Copies set aside that the "Keystore" can open again. */
    var asideReadable = false

    override fun read(key: String): DraftRead {
        if (key in unreadable) {
            // Set aside, never deleted.
            unreadable.remove(key)
            aside.getOrPut(key) { mutableMapOf() }["${asideCount++}"] = drafts.remove(key)
            return DraftRead.Unreadable
        }
        return drafts[key]?.let { DraftRead.Found(it) } ?: DraftRead.Missing
    }

    override fun write(
        key: String,
        draft: LocalDraft,
    ) {
        drafts[key] = draft
    }

    override fun clear(key: String) {
        drafts.remove(key)
    }

    override fun setAside(key: String): List<SetAsideCopy> =
        aside[key].orEmpty().map { (id, draft) ->
            SetAsideCopy(id, if (asideReadable && draft != null) DraftRead.Found(draft) else DraftRead.Unreadable)
        }

    override fun dropSetAside(
        key: String,
        id: String,
    ) {
        aside[key]?.remove(id)
    }

    override fun clearNovel(
        username: String,
        novelId: String,
    ) {
        drafts.keys.removeAll { DraftKeys.novelOf(it) == DraftKeys.novel(username, novelId) }
    }
}

/** Timers the test fires by hand, so "nothing happens" can be checked without waiting. */
class ManualTimers {
    class Timer(
        val millis: Long,
        val fire: CompletableDeferred<Unit>,
    )

    val pending: MutableList<Timer> = java.util.Collections.synchronizedList(mutableListOf())

    suspend fun sleep(millis: Long) {
        val timer = Timer(millis, CompletableDeferred())
        pending += timer
        try {
            timer.fire.await()
        } finally {
            pending -= timer
        }
    }

    fun fireAll() = pending.toList().forEach { it.fire.complete(Unit) }
}

/**
 * The save queue. Everything runs on one thread, like the app's main thread. Wire-format tests use a
 * real HTTP stack ([MockWebServer]); ordering tests use a gated fake service, and timers fire by
 * hand, so every "did not happen" check is deterministic.
 */
class ChapterSaverTest {
    private val server = MockWebServer().apply { start() }
    private val executor = Executors.newSingleThreadExecutor()
    private val dispatcher = executor.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val store = MemoryDraftStore()
    private val copies = LocalCopies(store, scope, dispatcher)
    private val timers = ManualTimers()
    private val repository =
        ManuscriptsRepository(
            ApiClients.retrofit(server.url("/").toString(), ApiClients.httpClient()).create(ManuscriptsApi::class.java),
            session = null,
        )
    private val key = DraftKeys.of("writer", "n1", "c1")

    private var title = "One"
    private var body = "Start"
    private var titleReady = true
    private val states = mutableListOf<SaveStatus>()
    private val refusedTitles = mutableListOf<String>()

    private fun saver(send: suspend (SaveRequest) -> ApiResult<ChapterDraftDto>) =
        ChapterSaver(
            scope = scope,
            send = send,
            text = { EditorText(title, body) },
            draft = SavedDraft("One", "Start", "t0"),
            copies = copies,
            storageKey = key,
            titleReady = { titleReady },
            onState = { if (states.lastOrNull() != it.status) states += it.status },
            now = { 1_000L },
            autosaveDelay = 50,
            retryDelay = { attempts -> 1_000L * attempts },
            onTitleRefused = { refusedTitles += it },
            sleep = timers::sleep,
        )

    private val saver = saver { repository.saveChapter("n1", "c1", it.body, it.title, it.baseUpdatedAt) }

    /** A fake service whose answers the test releases one by one. */
    private val gated = mutableListOf<Pair<SaveRequest, CompletableDeferred<ApiResult<ChapterDraftDto>>>>()
    private val gatedSaver =
        saver { request -> CompletableDeferred<ApiResult<ChapterDraftDto>>().also { gated += request to it }.await() }

    @After
    fun tearDown() {
        scope.cancel()
        executor.shutdownNow()
        server.close()
    }

    private fun dto(
        updatedAt: String,
        text: String,
        chapterTitle: String = "One",
    ) = ChapterDraftDto(chapterId = "c1", title = chapterTitle, updatedAt = updatedAt, body = text)

    private fun draft(
        updatedAt: String,
        text: String,
        chapterTitle: String = "One",
    ) = MockResponse
        .Builder()
        .code(200)
        .addHeader("Content-Type", "application/json")
        .body(
            """{"chapterId":"c1","title":"$chapterTitle","displayOrder":1,"status":"draft","updatedAt":"$updatedAt",
               "body":${JsonPrimitive(text)},"version":1}""",
        ).build()

    private fun status(
        code: Int,
        json: String = """{"error":"x","message":"Refused."}""",
    ) = MockResponse
        .Builder()
        .code(code)
        .addHeader("Content-Type", "application/json")
        .body(json)
        .build()

    private fun take(): RecordedRequest = server.takeRequest(5, TimeUnit.SECONDS) ?: error("no request")

    private fun RecordedRequest.json(): JsonObject = ApiClients.json.parseToJsonElement(body!!.utf8()).jsonObject

    private fun RecordedRequest.field(name: String): String? = (json()[name] as? JsonPrimitive)?.content

    private fun test(block: suspend CoroutineScope.() -> Unit) =
        runBlocking(dispatcher) { withTimeout(10_000) { block() } }

    /** Lets every coroutine that is ready run (one thread: nothing else can happen meanwhile). */
    private suspend fun settle() = repeat(SETTLE) { yield() }

    /** Fires the timers that are waiting once everything ready has run. */
    private suspend fun fire() {
        settle()
        timers.fireAll()
    }

    private suspend fun until(condition: () -> Boolean) {
        while (!condition()) delay(5)
    }

    @Test
    fun `autosave sends the whole body with the last updatedAt as the conflict check`() =
        test {
            server.enqueue(draft("t1", "Start typing"))
            server.enqueue(draft("t2", "Start typing more"))

            body = "Start typing"
            saver.edit()
            assertTrue(saver.state.dirty)
            settle()
            assertEquals("waits for the pause", 0, server.requestCount)
            assertEquals(listOf(50L), timers.pending.map { it.millis })
            fire()
            until { saver.state.status == SaveStatus.SAVED }
            take().let {
                assertEquals("PUT", it.method)
                assertEquals("/manuscripts/n1/chapters/c1", it.url.encodedPath)
                assertEquals("Start typing", it.field("body"))
                assertEquals("t0", it.field("baseUpdatedAt"))
                assertNull("the title did not change", it.field("title"))
            }

            body = "Start typing more"
            saver.edit()
            fire()
            until { saver.baseUpdatedAt == "t2" }
            assertEquals("t1", take().field("baseUpdatedAt"))
            assertTrue(saver.isClean())
            until { store.drafts.isEmpty() }
        }

    @Test
    fun `at most one save is in flight and later edits are merged into the next one`() =
        test {
            body = "a"
            val first = gatedSaver.request()
            settle()
            body = "ab"
            gatedSaver.request()
            body = "abc"
            gatedSaver.request()
            settle()
            assertEquals("the second save waits for the first", 1, gated.size)

            gated[0].second.complete(ApiResult.Success(dto("t1", "a")))
            settle()
            assertEquals(2, gated.size)
            assertEquals(SaveRequest("abc", null, "t1"), gated[1].first)
            gated[1].second.complete(ApiResult.Success(dto("t2", "abc")))
            assertTrue(first.await())
            assertEquals("t2", gatedSaver.baseUpdatedAt)
            assertEquals(2, gated.size)
        }

    @Test
    fun `an unreachable server is retried with backoff, typing does not shorten it, and the text is kept meanwhile`() =
        test {
            server.enqueue(status(503))
            server.enqueue(status(503))
            server.enqueue(draft("t1", "Offline text, more"))

            body = "Offline text"
            saver.edit()
            fire()
            until { saver.state.status == SaveStatus.OFFLINE }
            until { store.drafts[key] != null }
            assertEquals("Offline text", store.drafts[key]?.body)
            assertEquals("t0", store.drafts[key]?.baseUpdatedAt)
            // The retry timer is started right after the status changes; let it register.
            until { timers.pending.isNotEmpty() }
            assertEquals(listOf(1_000L), timers.pending.map { it.millis })

            // Typing while offline keeps the backoff timer.
            body = "Offline text, more"
            saver.edit()
            settle()
            assertEquals(listOf(1_000L), timers.pending.map { it.millis })

            fire()
            until { saver.state.attempts == 2 }
            until { timers.pending.isNotEmpty() }
            assertEquals(listOf(2_000L), timers.pending.map { it.millis })
            fire()
            until { saver.state.status == SaveStatus.SAVED }
            assertEquals(3, server.requestCount)
            repeat(3) { assertEquals("t0", take().field("baseUpdatedAt")) }
            until { store.drafts.isEmpty() }
            assertEquals(0, saver.state.attempts)
        }

    @Test
    fun `a stale save stops in conflict until the writer keeps their text`() =
        test {
            server.enqueue(status(409, """{"error":"conflict","message":"The chapter changed."}"""))
            body = "Mine"
            assertFalse(saver.flush())
            assertEquals(SaveStatus.CONFLICT, saver.state.status)
            assertTrue(saver.state.unsaved)
            take()

            // Typing during a conflict schedules nothing until the writer decides.
            body = "Mine, longer"
            saver.edit()
            settle()
            assertTrue(timers.pending.isEmpty())
            assertFalse(saver.busy)
            saver.persistLocal()
            until { store.drafts[key]?.body == "Mine, longer" }

            server.enqueue(draft("t9", "Mine, longer"))
            assertTrue(saver.overwrite())
            take().let {
                assertEquals("Mine, longer", it.field("body"))
                assertFalse("keep my text skips the conflict check", "baseUpdatedAt" in it.json())
            }
            assertEquals(SaveStatus.SAVED, saver.state.status)
            assertFalse(saver.isOverwriting)

            server.enqueue(draft("t10", "Mine, longer!"))
            body = "Mine, longer!"
            assertTrue(saver.flush())
            assertEquals("t9", take().field("baseUpdatedAt"))
        }

    @Test
    fun `a refused save is not treated as saved`() =
        test {
            server.enqueue(status(400, """{"error":"validation_error","message":"Body too long.","field":"body"}"""))
            body = "x"
            assertFalse(saver.flush())
            assertEquals(SaveStatus.ERROR, saver.state.status)
            assertTrue(saver.state.dirty)
            assertFalse(saver.isClean())
            until { store.drafts[key]?.body == "x" }

            server.enqueue(
                MockResponse
                    .Builder()
                    .code(200)
                    .body("")
                    .build(),
            )
            assertFalse(saver.flush())
            assertEquals(SaveStatus.ERROR, saver.state.status)
            assertEquals("t0", saver.baseUpdatedAt)
        }

    @Test
    fun `a refused title does not stop the body from being saved`() =
        test {
            server.enqueue(status(400, """{"error":"validation_error","message":"Title too long.","field":"title"}"""))
            server.enqueue(draft("t1", "Body text"))
            title = "Too long"
            body = "Body text"
            assertFalse("the title is still unsaved", saver.flush())
            assertEquals("Too long", take().field("title"))
            take().let {
                assertNull("the body is sent without the refused title", it.field("title"))
                assertEquals("Body text", it.field("body"))
            }
            assertEquals(listOf("Title too long."), refusedTitles)
            assertEquals(SaveStatus.SAVED, saver.state.status)
            assertFalse("leaving would lose the title", saver.isClean())

            // The same title is not sent again; a changed one is.
            assertFalse(saver.flush())
            assertEquals(2, server.requestCount)
            server.enqueue(draft("t2", "Body text", chapterTitle = "Short"))
            title = "Short"
            assertTrue(saver.flush())
            assertEquals("Short", take().field("title"))
        }

    @Test
    fun `the title is sent on blur, not while it is being typed`() =
        test {
            server.enqueue(draft("t1", "Body!"))
            server.enqueue(draft("t2", "Body!", chapterTitle = "Two"))
            titleReady = false
            title = "Two"
            body = "Body!"
            assertFalse("the title is still pending", saver.request().await())
            assertNull(take().field("title"))

            titleReady = true
            assertTrue(saver.request(includeTitle = true).await())
            assertEquals("Two", take().field("title"))
        }

    @Test
    fun `actions wait for pending saves and hold new ones`() =
        test {
            server.enqueue(draft("t1", "Ready"))
            body = "Ready"
            val result =
                saver.runAction(requireSaved = true, updatedAtOf = { it: String -> it }) {
                    assertEquals("the save went first", 1, server.requestCount)
                    ApiResult.Success("t-published")
                }
            assertEquals(ActionResult.Done("t-published"), result)
            assertEquals("the action's updatedAt is the next check", "t-published", saver.baseUpdatedAt)

            server.enqueue(status(409))
            body = "Changed"
            val blocked =
                saver.runAction(requireSaved = true, updatedAtOf = { it: String -> it }) {
                    error("must not run")
                }
            assertEquals(ActionResult.Unsaved, blocked)
        }

    @Test
    fun `answers after a reset are ignored`() =
        test {
            body = "Old"
            val pending = gatedSaver.request()
            settle()
            gatedSaver.reset(SavedDraft("One", "Server", "t5"))
            body = "Server"
            gated.single().second.complete(ApiResult.Success(dto("late", "Old")))
            pending.await()
            assertEquals("the late answer did not replace the new baseline", "t5", gatedSaver.baseUpdatedAt)
            assertEquals(SaveStatus.IDLE, gatedSaver.state.status)
        }

    @Test
    fun `a restored copy made from an older version is saved against that version`() =
        test {
            gatedSaver.restoreFrom(LocalDraft("One", "Old copy", "t-old", 1))
            body = "Old copy"
            gatedSaver.request()
            settle()
            assertEquals("t-old", gated.single().first.baseUpdatedAt)
            gated.single().second.complete(ApiResult.Failure(ApiFailure.Http(409, "conflict")))
            settle()
            assertEquals("never overwritten silently", SaveStatus.CONFLICT, gatedSaver.state.status)
        }

    @Test
    fun `an older copy is offered only when it differs and waits under its own key`() =
        test {
            store.write(key, LocalDraft("One", "Unsaved words", "t0", 10))
            val offered = saver.takeOfferedCopy(EditorText("One", "Start"))
            assertEquals("Unsaved words", offered.copy?.body)
            assertFalse(offered.unreadable)
            until { store.drafts[key] == null && store.drafts[DraftKeys.offered(key)] != null }

            body = "New typing"
            saver.persistLocal()
            until { store.drafts[key]?.body == "New typing" }
            assertEquals("Unsaved words", store.drafts[DraftKeys.offered(key)]?.body)
            saver.settleOfferedCopy()
            until { store.drafts[DraftKeys.offered(key)] == null }

            store.write(key, LocalDraft("One", "Start", "t0", 20))
            assertNull(
                "a copy equal to the server is not offered",
                saver.takeOfferedCopy(EditorText("One", "Start")).copy,
            )
        }

    @Test
    fun `a copy that cannot be opened is kept and offered once it can be`() =
        test {
            store.write(key, LocalDraft("One", "Precious words", "t0", 10))
            store.unreadable += key
            val first = saver.takeOfferedCopy(EditorText("One", "Start"))
            assertNull(first.copy)
            assertTrue(first.unreadable)
            assertEquals(
                "kept, not deleted",
                "Precious words",
                store.aside[key]
                    ?.values
                    ?.single()
                    ?.body,
            )

            // Typing writes a new copy without touching the kept one.
            body = "New"
            saver.persistLocal()
            until { store.drafts[key]?.body == "New" }
            assertEquals(1, store.aside[key]?.size)

            store.asideReadable = true
            val later = saver.takeOfferedCopy(EditorText("One", "Start"))
            assertEquals("the newest copy wins", "New", later.copy?.body)
            assertFalse(later.unreadable)
            assertEquals(
                "the older one is still kept",
                "Precious words",
                store.aside[key]
                    ?.values
                    ?.single()
                    ?.body,
            )

            // Once the writer settles the offered copy, the kept one is offered next.
            saver.settleOfferedCopy()
            until { store.drafts.isEmpty() }
            assertEquals("Precious words", saver.takeOfferedCopy(EditorText("One", "Start")).copy?.body)
            until { store.aside[key].isNullOrEmpty() }
        }

    @Test
    fun `backoff doubles from 2 to 30 seconds`() {
        assertEquals(
            listOf(2_000L, 2_000L, 4_000L, 8_000L, 16_000L, 30_000L, 30_000L),
            (0..6).map(ChapterSaver::backoff),
        )
    }

    private companion object {
        const val SETTLE = 50
    }
}
