package org.akbo.albedo.novels.data.novels

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.akbo.albedo.novels.data.api.ApiFailure
import org.akbo.albedo.novels.data.api.ApiResult
import org.akbo.albedo.novels.data.auth.SessionScope
import org.akbo.albedo.novels.domain.novels.ProgressSave
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Collections

class ProgressSyncTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile private var session: Long? = 1

    /** What each attempt answers; RETRY simulates being offline. */
    @Volatile private var outcome = SaveOutcome.DONE

    private val attempts = Collections.synchronizedList(mutableListOf<Pair<ProgressSave, Long>>())
    private val attempted = Channel<Unit>(Channel.UNLIMITED)

    private val sync =
        ProgressSync(
            save = { save, scope ->
                attempts += save to scope.generation
                attempted.send(Unit)
                outcome
            },
            scope = scope,
            currentSession = { session },
        )

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun awaitAttempts(count: Int) = runBlocking { withTimeout(5_000) { repeat(count) { attempted.receive() } } }

    private fun save(
        chapterId: String,
        position: Double?,
        novelId: String = "n1",
    ) = ProgressSave(novelId, chapterId, position)

    @Test
    fun `an accepted save is no longer unsent`() {
        sync.send(save("c1", 0.2))
        awaitAttempts(1)

        assertEquals(listOf(save("c1", 0.2) to 1L), attempts)
        runBlocking { withTimeout(5_000) { while (sync.unsent("n1") != null) Thread.sleep(5) } }
    }

    @Test
    fun `a failed save stays unsent and is sent again on retry`() {
        outcome = SaveOutcome.RETRY
        sync.send(save("c1", 0.4))
        awaitAttempts(1)
        assertEquals(save("c1", 0.4), sync.unsent("n1"))

        outcome = SaveOutcome.DONE
        sync.retry()
        awaitAttempts(1)

        assertEquals(listOf(save("c1", 0.4), save("c1", 0.4)), attempts.map { it.first })
        runBlocking { withTimeout(5_000) { while (sync.unsent("n1") != null) Thread.sleep(5) } }
    }

    @Test
    fun `a newer place replaces a failed one, last write wins`() {
        outcome = SaveOutcome.RETRY
        sync.send(save("c1", 0.4))
        awaitAttempts(1)

        outcome = SaveOutcome.DONE
        sync.send(save("c2", 0.0))
        awaitAttempts(1)

        assertEquals(listOf("c1", "c2"), attempts.map { it.first.chapterId })
    }

    @Test
    fun `saves of an earlier session are dropped and never sent`() {
        outcome = SaveOutcome.RETRY
        sync.send(save("mine", 0.5))
        awaitAttempts(1)

        session = 2
        outcome = SaveOutcome.DONE
        sync.send(save("theirs", 0.0, novelId = "n2"))
        awaitAttempts(1)

        assertEquals(listOf("mine" to 1L, "theirs" to 2L), attempts.map { it.first.chapterId to it.second })
        assertNull(sync.unsent("n1"))
    }

    @Test
    fun `nothing is kept while signed out`() {
        session = null

        sync.send(save("c1", 0.0))

        assertNull(sync.unsent("n1"))
    }

    @Test
    fun `only failures that can succeed later are retried`() {
        assertEquals(SaveOutcome.DONE, ProgressSync.outcomeOf(ApiResult.Success(Unit)))
        assertEquals(SaveOutcome.RETRY, ProgressSync.outcomeOf(ApiResult.Failure(ApiFailure.Network)))
        assertEquals(SaveOutcome.RETRY, ProgressSync.outcomeOf(ApiResult.Failure(ApiFailure.Http(503, ""))))
        assertEquals(SaveOutcome.RETRY, ProgressSync.outcomeOf(ApiResult.Failure(ApiFailure.Http(429, ""))))
        assertEquals(SaveOutcome.RETRY, ProgressSync.outcomeOf(ApiResult.Failure(ApiFailure.Http(401, ""))))
        assertEquals(SaveOutcome.DONE, ProgressSync.outcomeOf(ApiResult.Failure(ApiFailure.Http(404, "draft"))))
    }

    @Test
    fun `the scope carries the session generation`() {
        session = 7
        val seen = CompletableDeferred<Long>()
        val tagged =
            ProgressSync(
                save = { _, scope: SessionScope ->
                    seen.complete(scope.generation)
                    SaveOutcome.DONE
                },
                scope = scope,
                currentSession = { session },
            )

        tagged.send(save("c1", 0.0))

        assertEquals(7L, runBlocking { withTimeout(5_000) { seen.await() } })
    }
}
