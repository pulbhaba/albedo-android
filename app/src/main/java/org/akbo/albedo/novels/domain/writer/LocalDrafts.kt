package org.akbo.albedo.novels.domain.writer

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/** Text that is not on the server yet, kept on the device until a save succeeds. */
@Serializable
data class LocalDraft(
    val title: String,
    val body: String,
    /** `updatedAt` of the server draft this text was based on. */
    val baseUpdatedAt: String?,
    /** When the copy was written (epoch milliseconds). */
    val storedAt: Long,
)

/**
 * Where unsaved chapter text is kept between app runs. The production store encrypts each copy with
 * a Keystore key in app-private, no-backup storage. Calls block; [LocalCopies] runs them off the
 * main thread. A store never throws: a copy that cannot be read is absent.
 */
interface DraftStore {
    fun read(key: String): LocalDraft?

    fun write(
        key: String,
        draft: LocalDraft,
    )

    fun clear(key: String)
}

/** Keys of the local copies: one per account, novel and chapter. */
object DraftKeys {
    fun of(
        username: String,
        novelId: String,
        chapterId: String,
    ): String = "draft|$username|$novelId|$chapterId"

    /** Where an older copy waits while the writer decides to restore or discard it. */
    fun offered(key: String): String = "$key|offered"
}

/**
 * Writes local copies in order without blocking the caller: for each key only the latest request
 * (a copy, or null to clear it) is applied, one at a time on [io]. Runs on a scope that outlives the
 * editor, so a copy written while leaving still reaches the disk.
 */
class LocalCopies(
    private val store: DraftStore,
    scope: CoroutineScope,
    private val io: CoroutineDispatcher,
) {
    private val lock = Any()
    private val pending = LinkedHashMap<String, LocalDraft?>()

    /** The request being applied now, so a read meanwhile sees it. */
    private var writing: Pair<String, LocalDraft?>? = null
    private val wake = Channel<Unit>(Channel.CONFLATED)

    init {
        scope.launch {
            for (signal in wake) {
                while (true) {
                    val next =
                        synchronized(lock) {
                            val key = pending.keys.firstOrNull() ?: return@synchronized null
                            (key to pending.remove(key)).also { writing = it }
                        } ?: break
                    try {
                        withContext(io) {
                            val (key, draft) = next
                            if (draft == null) store.clear(key) else store.write(key, draft)
                        }
                    } finally {
                        synchronized(lock) { writing = null }
                    }
                }
            }
        }
    }

    fun write(
        key: String,
        draft: LocalDraft,
    ) = enqueue(key, draft)

    fun clear(key: String) = enqueue(key, null)

    /** The stored copy, after any write still queued for [key]. */
    suspend fun read(key: String): LocalDraft? {
        synchronized(lock) {
            if (key in pending) return pending[key]
            writing?.takeIf { it.first == key }?.let { return it.second }
        }
        return withContext(io) { store.read(key) }
    }

    private fun enqueue(
        key: String,
        draft: LocalDraft?,
    ) {
        synchronized(lock) {
            pending.remove(key)
            pending[key] = draft
        }
        wake.trySend(Unit)
    }
}
