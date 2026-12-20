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

/** What reading a stored copy found. */
sealed interface DraftRead {
    data object Missing : DraftRead

    data class Found(
        val draft: LocalDraft,
    ) : DraftRead

    /**
     * A copy exists but cannot be opened now (for example a busy or locked Keystore). It is never
     * deleted: the store sets it aside, and [DraftStore.setAside] tries it again later.
     */
    data object Unreadable : DraftRead
}

/** A copy that could not be opened earlier, kept under its own [id]. */
data class SetAsideCopy(
    val id: String,
    val read: DraftRead,
)

/**
 * Where unsaved chapter text is kept between app runs. The production store encrypts each copy with
 * a Keystore key in app-private, no-backup storage. Calls block; [LocalCopies] runs them off the
 * main thread. A store never throws, and it never deletes a copy it could not read: only [clear]
 * (an explicit discard, or text the server confirmed) and [dropSetAside] remove copies.
 */
interface DraftStore {
    /** The copy under [key]; an unreadable one is moved aside (see [setAside]) and reported. */
    fun read(key: String): DraftRead

    fun write(
        key: String,
        draft: LocalDraft,
    )

    fun clear(key: String)

    /** Copies of [key] that could not be opened before, tried again now. */
    fun setAside(key: String): List<SetAsideCopy>

    fun dropSetAside(
        key: String,
        id: String,
    )

    /** Removes every copy of a novel's chapters (the novel was deleted). */
    fun clearNovel(
        username: String,
        novelId: String,
    )
}

/** Keys of the local copies: one per account, novel and chapter. */
object DraftKeys {
    private const val PREFIX = "draft"

    fun of(
        username: String,
        novelId: String,
        chapterId: String,
    ): String = "$PREFIX|$username|$novelId|$chapterId"

    /** Where an older copy waits while the writer decides to restore or discard it. */
    fun offered(key: String): String = "$key|offered"

    /** The account and novel a key belongs to ("username|novelId"), for removing a novel's copies. */
    fun novelOf(key: String): String =
        key
            .split('|')
            .drop(1)
            .take(2)
            .joinToString("|")

    fun novel(
        username: String,
        novelId: String,
    ): String = "$username|$novelId"
}

/**
 * Applies changes to local copies in order without blocking the caller, one at a time on [io]. For
 * each key only the latest write or clear is kept. Runs on a scope that outlives the editor, so a
 * copy written while leaving still reaches the disk.
 */
class LocalCopies(
    private val store: DraftStore,
    scope: CoroutineScope,
    private val io: CoroutineDispatcher,
) {
    private sealed interface Op {
        data class Write(
            val draft: LocalDraft,
        ) : Op

        data object Clear : Op

        data class Drop(
            val key: String,
            val id: String,
        ) : Op

        data class ClearNovel(
            val username: String,
            val novelId: String,
        ) : Op
    }

    private val lock = Any()
    private val pending = LinkedHashMap<String, Op>()

    /** The request being applied now, so a read meanwhile sees it. */
    private var writing: Pair<String, Op>? = null
    private val wake = Channel<Unit>(Channel.CONFLATED)

    init {
        scope.launch {
            for (signal in wake) {
                while (true) {
                    val next =
                        synchronized(lock) {
                            val key = pending.keys.firstOrNull() ?: return@synchronized null
                            (key to pending.getValue(key)).also {
                                pending.remove(key)
                                writing = it
                            }
                        } ?: break
                    try {
                        withContext(io) { apply(next.first, next.second) }
                    } finally {
                        synchronized(lock) { writing = null }
                    }
                }
            }
        }
    }

    private fun apply(
        key: String,
        op: Op,
    ) {
        when (op) {
            is Op.Write -> store.write(key, op.draft)
            Op.Clear -> store.clear(key)
            is Op.Drop -> store.dropSetAside(op.key, op.id)
            is Op.ClearNovel -> store.clearNovel(op.username, op.novelId)
        }
    }

    fun write(
        key: String,
        draft: LocalDraft,
    ) = enqueue(key, Op.Write(draft))

    fun clear(key: String) = enqueue(key, Op.Clear)

    /** Removes a chapter's copies, including the offered one (the chapter is gone). */
    fun clearChapter(key: String) {
        clear(key)
        clear(DraftKeys.offered(key))
    }

    fun clearNovel(
        username: String,
        novelId: String,
    ) = enqueue("novel|$username|$novelId", Op.ClearNovel(username, novelId))

    /** Drops a set-aside copy after the queued changes before it (for example writing it as the offered copy). */
    fun dropSetAside(
        key: String,
        id: String,
    ) = enqueue("drop|$key|$id", Op.Drop(key, id))

    /** The stored copy, after any change still queued for [key]. */
    suspend fun read(key: String): DraftRead {
        synchronized(lock) {
            val op = pending[key] ?: writing?.takeIf { it.first == key }?.second
            when (op) {
                is Op.Write -> return DraftRead.Found(op.draft)
                Op.Clear -> return DraftRead.Missing
                else -> Unit
            }
        }
        return withContext(io) { store.read(key) }
    }

    suspend fun setAside(key: String): List<SetAsideCopy> = withContext(io) { store.setAside(key) }

    private fun enqueue(
        key: String,
        op: Op,
    ) {
        synchronized(lock) {
            pending.remove(key)
            pending[key] = op
        }
        wake.trySend(Unit)
    }
}
