package org.akbo.albedo.novels.data.novels

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import org.akbo.albedo.novels.data.api.ApiFailure
import org.akbo.albedo.novels.data.api.ApiResult
import org.akbo.albedo.novels.data.auth.SessionScope
import org.akbo.albedo.novels.domain.novels.ProgressSave
import org.akbo.albedo.novels.domain.novels.ProgressSink
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/** What became of one attempt to send a save. */
enum class SaveOutcome {
    /** The server stored it, or refused it for good (a draft or unknown chapter): stop sending it. */
    DONE,

    /** It did not arrive (offline, timeout, server error): keep it and send it again later. */
    RETRY,
}

/**
 * Sends reading progress on a scope that outlives the reader screen, so the last place still goes
 * out after the reader closes or the app goes to the background.
 *
 * The latest unsent save per novel is kept until the server accepts it (last write wins): a save
 * that fails stays pending and is sent again on the next save, on [retry] (the app coming to the
 * foreground, the network coming back) or when a newer place replaces it. Saves are sent oldest
 * first, one at a time.
 *
 * Each save belongs to the session that made it ([SessionManager][org.akbo.albedo.novels.data.auth.SessionManager]
 * generation): saves of an earlier session are dropped, and the request itself carries a
 * [SessionScope] so it is never sent with a later session's token.
 */
class ProgressSync(
    private val save: suspend (ProgressSave, SessionScope) -> SaveOutcome,
    scope: CoroutineScope,
    private val currentSession: () -> Long?,
) : ProgressSink {
    private data class Key(
        val session: Long,
        val novelId: String,
    )

    private class Entry(
        val save: ProgressSave,
        val sequence: Long,
    )

    private val pending = ConcurrentHashMap<Key, Entry>()
    private val sequence = AtomicLong()
    private val wake = Channel<Unit>(Channel.CONFLATED)

    init {
        scope.launch {
            for (signal in wake) {
                drain()
            }
        }
    }

    override fun send(save: ProgressSave) {
        val session = currentSession() ?: return
        pending[Key(session, save.novelId)] = Entry(save, sequence.incrementAndGet())
        wake.trySend(Unit)
    }

    /** Sends the saves that have not reached the server yet. */
    fun retry() {
        wake.trySend(Unit)
    }

    /**
     * The place this device saved for [novelId] that the server has not accepted yet. It is newer
     * than anything the server has for this session; once accepted the server's progress is used.
     */
    fun unsent(novelId: String): ProgressSave? = currentSession()?.let { pending[Key(it, novelId)]?.save }

    private suspend fun drain() {
        val session = currentSession()
        pending.keys.removeAll { it.session != session }
        if (session == null) return
        val ordered = pending.entries.sortedBy { it.value.sequence }
        for ((key, entry) in ordered) {
            val outcome =
                try {
                    save(entry.save, SessionScope(session))
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    SaveOutcome.RETRY
                }
            if (outcome == SaveOutcome.RETRY) {
                // Probably offline: keep everything for the next trigger.
                return
            }
            // A newer place saved meanwhile stays pending.
            pending.remove(key, entry)
        }
    }

    companion object {
        private const val TIMEOUT = 408
        private const val TOO_MANY_REQUESTS = 429
        private const val SERVER_ERROR = 500
        private const val UNAUTHORIZED = 401

        /** Whether a failed save can succeed later; a `404` (draft or unknown chapter) cannot. */
        fun outcomeOf(result: ApiResult<Unit>): SaveOutcome =
            when (result) {
                is ApiResult.Success -> SaveOutcome.DONE
                is ApiResult.Failure ->
                    when (val failure = result.failure) {
                        ApiFailure.Network -> SaveOutcome.RETRY
                        ApiFailure.Malformed -> SaveOutcome.DONE
                        is ApiFailure.Http ->
                            if (failure.status == TIMEOUT ||
                                failure.status == TOO_MANY_REQUESTS ||
                                failure.status >= SERVER_ERROR ||
                                failure.status == UNAUTHORIZED
                            ) {
                                SaveOutcome.RETRY
                            } else {
                                SaveOutcome.DONE
                            }
                    }
            }

        /** A sync that saves through [repository]. */
        fun with(
            repository: NovelsRepository,
            scope: CoroutineScope,
            currentSession: () -> Long?,
        ): ProgressSync =
            ProgressSync(
                save = { save, session ->
                    outcomeOf(repository.saveProgress(save.novelId, save.chapterId, save.position, session))
                },
                scope = scope,
                currentSession = currentSession,
            )
    }
}
