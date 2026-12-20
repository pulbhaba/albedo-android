package org.akbo.albedo.novels.data.novels

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import org.akbo.albedo.novels.domain.novels.ProgressSave
import org.akbo.albedo.novels.domain.novels.ProgressSink
import java.util.concurrent.ConcurrentHashMap

/**
 * Sends reading progress one save at a time, in order, on a scope that outlives the reader
 * screen, so the last save still goes out when the reader closes or the app goes to the
 * background. Failures are ignored: progress is best effort and the next save repeats it.
 *
 * Each save belongs to the account that made it: one still queued when another account signs in
 * is dropped, never sent with the new account's token. The last save per novel is also kept in
 * memory, so the novel page can show "Continue reading" before the server has answered.
 */
class ProgressSync(
    private val save: suspend (ProgressSave) -> Unit,
    scope: CoroutineScope,
    private val currentAccount: () -> String?,
) : ProgressSink {
    private class Pending(
        val account: String,
        val save: ProgressSave,
    )

    private val queue = Channel<Pending>(Channel.UNLIMITED)
    private val latest = ConcurrentHashMap<Pair<String, String>, ProgressSave>()

    init {
        scope.launch {
            for (pending in queue) {
                if (currentAccount() == pending.account) {
                    try {
                        save(pending.save)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        // Best effort: the next save repeats the place.
                    }
                }
            }
        }
    }

    override fun send(save: ProgressSave) {
        val account = currentAccount() ?: return
        latest[account to save.novelId] = save
        queue.trySend(Pending(account, save))
    }

    /** The last save this app made for [novelId] as the signed-in account, if any. */
    fun latest(novelId: String): ProgressSave? = currentAccount()?.let { latest[it to novelId] }

    companion object {
        /** A sync that saves through [repository]; failures are ignored. */
        fun with(
            repository: NovelsRepository,
            scope: CoroutineScope,
            currentAccount: () -> String?,
        ): ProgressSync =
            ProgressSync(
                save = { repository.saveProgress(it.novelId, it.chapterId, it.position) },
                scope = scope,
                currentAccount = currentAccount,
            )
    }
}
