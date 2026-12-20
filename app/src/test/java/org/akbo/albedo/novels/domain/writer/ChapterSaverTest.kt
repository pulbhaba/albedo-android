package org.akbo.albedo.novels.domain.writer

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.akbo.albedo.novels.data.api.ApiClients
import org.akbo.albedo.novels.data.api.ManuscriptsApi
import org.akbo.albedo.novels.data.novels.ManuscriptsRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** An in-memory [DraftStore]. */
class MemoryDraftStore : DraftStore {
    val drafts = java.util.concurrent.ConcurrentHashMap<String, LocalDraft>()

    override fun read(key: String): LocalDraft? = drafts[key]

    override fun write(
        key: String,
        draft: LocalDraft,
    ) {
        drafts[key] = draft
    }

    override fun clear(key: String) {
        drafts.remove(key)
    }
}

/**
 * The save queue against a real HTTP stack ([MockWebServer]): everything runs on one thread, like
 * the app's main thread, and network answers resume on it.
 */
class ChapterSaverTest {
    private val server = MockWebServer().apply { start() }
    private val executor = Executors.newSingleThreadExecutor()
    private val dispatcher = executor.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val store = MemoryDraftStore()
    private val copies = LocalCopies(store, scope, dispatcher)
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

    private val saver =
        ChapterSaver(
            scope = scope,
            send = { repository.saveChapter("n1", "c1", it.body, it.title, it.baseUpdatedAt) },
            text = { EditorText(title, body) },
            draft = SavedDraft("One", "Start", "t0"),
            copies = copies,
            storageKey = key,
            titleReady = { titleReady },
            onState = { if (states.lastOrNull() != it.status) states += it.status },
            now = { 1_000L },
            autosaveDelay = 50,
            retryDelay = { 30 },
        )

    @After
    fun tearDown() {
        scope.cancel()
        executor.shutdownNow()
        server.close()
    }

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
            until { saver.baseUpdatedAt == "t2" }
            assertEquals("t1", take().field("baseUpdatedAt"))
            assertTrue(saver.isClean())
            assertTrue("nothing unsaved: no local copy", store.drafts.isEmpty())
        }

    @Test
    fun `at most one save is in flight and later edits are merged into the next one`() =
        test {
            server.enqueue(draft("t1", "a").newBuilder().headersDelay(300, TimeUnit.MILLISECONDS).build())
            server.enqueue(draft("t2", "abc"))

            body = "a"
            val first = saver.request()
            until { server.requestCount == 1 }
            body = "ab"
            saver.request()
            body = "abc"
            saver.request()
            delay(100)
            assertEquals("the second save waits for the first", 1, server.requestCount)

            assertTrue(first.await())
            assertEquals("a", take().field("body"))
            take().let {
                assertEquals("abc", it.field("body"))
                assertEquals("t1", it.field("baseUpdatedAt"))
            }
            assertEquals(2, server.requestCount)
            assertEquals("t2", saver.baseUpdatedAt)
        }

    @Test
    fun `an unreachable server is retried with backoff and the text is kept on the device meanwhile`() =
        test {
            server.enqueue(status(503))
            server.enqueue(status(503))
            server.enqueue(draft("t1", "Offline text"))

            body = "Offline text"
            saver.edit()
            until { saver.state.status == SaveStatus.OFFLINE }
            until { store.drafts[key] != null }
            assertEquals("Offline text", store.drafts[key]?.body)
            assertEquals("t0", store.drafts[key]?.baseUpdatedAt)

            until { saver.state.status == SaveStatus.SAVED }
            assertEquals(3, server.requestCount)
            assertEquals(
                listOf(SaveStatus.SAVING, SaveStatus.OFFLINE, SaveStatus.SAVING, SaveStatus.OFFLINE),
                states.filter { it != SaveStatus.IDLE }.take(4),
            )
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

            // Typing during a conflict saves nothing until the writer decides.
            body = "Mine, longer"
            saver.edit()
            delay(150)
            assertEquals(1, server.requestCount)
            until { store.drafts[key] != null }

            server.enqueue(draft("t9", "Mine, longer"))
            assertTrue(saver.overwrite())
            take().let {
                assertEquals("Mine, longer", it.field("body"))
                assertFalse("keep my text skips the conflict check", "baseUpdatedAt" in it.json())
            }
            assertEquals(SaveStatus.SAVED, saver.state.status)
            assertFalse(saver.isOverwriting)

            // The next save checks again.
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

            // A malformed answer is not a save either.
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
                    org.akbo.albedo.novels.data.api.ApiResult
                        .Success("t-published")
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
            server.enqueue(draft("late", "Old").newBuilder().headersDelay(200, TimeUnit.MILLISECONDS).build())
            body = "Old"
            val pending = saver.request()
            until { server.requestCount == 1 }
            saver.reset(SavedDraft("One", "Server", "t5"))
            body = "Server"
            pending.await()
            assertEquals("the late answer did not replace the new baseline", "t5", saver.baseUpdatedAt)
            assertEquals(SaveStatus.IDLE, saver.state.status)
        }

    @Test
    fun `an older copy is offered only when it differs and waits under its own key`() =
        test {
            store.write(key, LocalDraft("One", "Unsaved words", "t0", 10))
            val offered = saver.takeOfferedCopy(EditorText("One", "Start"))
            assertEquals("Unsaved words", offered?.body)
            until { store.drafts[key] == null && store.drafts[DraftKeys.offered(key)] != null }

            // Typing cannot overwrite the offered copy; settling removes it.
            body = "New typing"
            saver.persistLocal()
            until { store.drafts[key]?.body == "New typing" }
            assertEquals("Unsaved words", store.drafts[DraftKeys.offered(key)]?.body)
            saver.settleOfferedCopy()
            until { store.drafts[DraftKeys.offered(key)] == null }

            store.write(key, LocalDraft("One", "Start", "t0", 20))
            assertNull("a copy equal to the server is not offered", saver.takeOfferedCopy(EditorText("One", "Start")))
        }

    @Test
    fun `backoff doubles from 2 to 30 seconds`() {
        assertEquals(
            listOf(2_000L, 2_000L, 4_000L, 8_000L, 16_000L, 30_000L, 30_000L),
            (0..6).map(ChapterSaver::backoff),
        )
    }
}
