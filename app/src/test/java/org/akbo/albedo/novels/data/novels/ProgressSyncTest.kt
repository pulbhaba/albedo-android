package org.akbo.albedo.novels.data.novels

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.akbo.albedo.novels.domain.novels.ProgressSave
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Collections

class ProgressSyncTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile private var account: String? = "nimali"

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun `saves go out one at a time in order and failures do not stop the queue`() =
        runBlocking {
            val sent = Collections.synchronizedList(mutableListOf<ProgressSave>())
            val done = CompletableDeferred<Unit>()
            val sync =
                ProgressSync(
                    save = { save ->
                        sent += save
                        if (save.position == 0.1) error("offline")
                        if (sent.size == 3) done.complete(Unit)
                    },
                    scope = scope,
                    currentAccount = { account },
                )

            sync.send(ProgressSave("n1", "c1", 0.1))
            sync.send(ProgressSave("n1", "c1", 0.2))
            sync.send(ProgressSave("n1", "c2", 0.0))
            withTimeout(5_000) { done.await() }

            assertEquals(listOf(0.1, 0.2, 0.0), sent.map { it.position })
            assertEquals(ProgressSave("n1", "c2", 0.0), sync.latest("n1"))
        }

    @Test
    fun `a save queued by one account is dropped after another account signs in`() =
        runBlocking {
            val started = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            val sent = Collections.synchronizedList(mutableListOf<ProgressSave>())
            val done = CompletableDeferred<Unit>()
            val sync =
                ProgressSync(
                    save = { save ->
                        if (save.chapterId == "first") {
                            started.complete(Unit)
                            gate.await()
                        }
                        sent += save
                        if (save.chapterId == "theirs") done.complete(Unit)
                    },
                    scope = scope,
                    currentAccount = { account },
                )

            sync.send(ProgressSave("n1", "first", 0.0))
            withTimeout(5_000) { started.await() }
            sync.send(ProgressSave("n1", "mine", 0.5))
            account = "kasun"
            sync.send(ProgressSave("n1", "theirs", 0.0))
            gate.complete(Unit)
            withTimeout(5_000) { done.await() }

            assertEquals(listOf("first", "theirs"), sent.map { it.chapterId })
            assertEquals("theirs", sync.latest("n1")?.chapterId)
        }

    @Test
    fun `nothing is queued or remembered while signed out`() {
        account = null
        val sync = ProgressSync(save = { error("must not send") }, scope = scope, currentAccount = { account })

        sync.send(ProgressSave("n1", "c1", 0.0))

        assertNull(sync.latest("n1"))
    }
}
