package org.akbo.albedo.novels.domain.writer

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.akbo.albedo.novels.data.api.ApiFailure
import org.akbo.albedo.novels.data.api.ApiResult
import org.akbo.albedo.novels.data.novels.ChapterDraftDto
import org.akbo.albedo.novels.domain.novels.ContentError

/** The editor's current text. */
data class EditorText(
    val title: String,
    val body: String,
)

/** What the saver knows of the server's draft. */
data class SavedDraft(
    val title: String,
    val body: String,
    val updatedAt: String,
)

/** One `PUT .../chapters/{id}`: the whole body, the title when it changed, and the conflict check. */
data class SaveRequest(
    val body: String,
    val title: String?,
    /** Null when the writer chose to keep their text over a newer version. */
    val baseUpdatedAt: String?,
)

enum class SaveStatus {
    IDLE,
    SAVING,
    SAVED,

    /** The save did not arrive (offline, timeout, server error); it is tried again with backoff. */
    OFFLINE,

    /** The chapter changed elsewhere since it was loaded; the writer decides. */
    CONFLICT,

    /** The service refused the save; the text is kept on the device. */
    ERROR,
}

data class SaveState(
    val status: SaveStatus = SaveStatus.IDLE,
    /** Text changed since the last save started. */
    val dirty: Boolean = false,
    /** When the last save succeeded (epoch milliseconds). */
    val savedAt: Long? = null,
    /** Failed attempts in a row while offline. */
    val attempts: Int = 0,
    /** Why the last save was refused ([SaveStatus.ERROR]). */
    val error: ContentError? = null,
) {
    /** Leaving now would lose text that is not on the server. */
    val unsaved: Boolean get() = dirty || status == SaveStatus.SAVING
}

/** The outcome of [ChapterSaver.runAction]. */
sealed interface ActionResult<out T> {
    data class Done<T>(
        val value: T,
    ) : ActionResult<T>

    data class Failed(
        val failure: ApiFailure,
    ) : ActionResult<Nothing>

    /** Pending text could not be saved, so the action was not sent. */
    data object Unsaved : ActionResult<Nothing>
}

/**
 * Saves one chapter's working draft (a port of the web app's `ChapterSaver`).
 *
 * - Autosave runs [autosaveDelay] after typing stops; at most one request is in flight, later ones
 *   wait and are merged, and each sends the `updatedAt` returned by the previous one as
 *   `baseUpdatedAt`. Unchanged text is not sent.
 * - A request that does not arrive (offline, `408`, `429`, `5xx`) is tried again after
 *   [retryDelay]; a `409` stops the queue in [SaveStatus.CONFLICT] until the writer keeps their
 *   text ([overwrite], sent without `baseUpdatedAt`) or loads the saved version ([reset]). Any
 *   other refusal stops in [SaveStatus.ERROR]. A failed save is never treated as saved.
 * - Unsaved text is copied to [copies] after every failure and whenever asked ([persistLocal]); the
 *   copy is cleared once everything is on the server. An older copy offered for restoring waits
 *   under a separate key until the writer decides.
 * - [runAction] (publish, unpublish) waits for pending saves, holds new ones until the action
 *   answers, and takes the action's `updatedAt` as the next conflict check.
 * - Answers that arrive after [reset] or [dispose] are ignored; cancellation is silent.
 *
 * Not thread-safe: call it from the thread [scope] runs on (the main thread in the app).
 */
class ChapterSaver(
    private val scope: CoroutineScope,
    private val send: suspend (SaveRequest) -> ApiResult<ChapterDraftDto>,
    private val text: () -> EditorText,
    draft: SavedDraft,
    private val copies: LocalCopies?,
    private val storageKey: String,
    /** False while the writer is still typing the title; it is saved on blur. */
    private val titleReady: () -> Boolean = { true },
    private val onState: (SaveState) -> Unit = {},
    private val onSaved: (ChapterDraftDto) -> Unit = {},
    private val onConflict: () -> Unit = {},
    private val now: () -> Long = System::currentTimeMillis,
    private val autosaveDelay: Long = AUTOSAVE_DELAY,
    private val retryDelay: (attempts: Int) -> Long = ::backoff,
    /** A save refused the title (`400 field: title`); the body is saved without it. */
    private val onTitleRefused: (message: String) -> Unit = {},
    /** Waits; tests pass a manual clock. */
    private val sleep: suspend (Long) -> Unit = { delay(it) },
) {
    var state: SaveState = SaveState()
        private set

    private var saved: SavedDraft = draft
    private var overwriting = false
    private var wantTitle = false
    private var again = false
    private var running: Deferred<Boolean>? = null
    private var held: CompletableDeferred<Unit>? = null
    private var generation = 0
    private var timer: Job? = null

    /** A title the service refused; it is not sent again until the writer changes it. */
    private var refusedTitle: String? = null

    val baseUpdatedAt: String get() = saved.updatedAt

    val isOverwriting: Boolean get() = overwriting

    val busy: Boolean get() = running != null

    fun bodyChanged(): Boolean = text().body != saved.body

    /** The title differs from the saved one (it may still be unsaved after a refusal). */
    fun titlePending(): Boolean {
        val title = text().title.trim()
        return title.isNotEmpty() && title != saved.title
    }

    private fun titleSendable(): Boolean = titlePending() && text().title.trim() != refusedTitle

    fun hasChanges(): Boolean = bodyChanged() || titlePending()

    /** Nothing would be lost by leaving now. */
    fun isClean(): Boolean = !hasChanges() && running == null

    /** The writer changed the text. */
    fun edit() {
        if (hasChanges()) update(state.copy(dirty = true))
        when {
            state.status == SaveStatus.CONFLICT && !overwriting -> Unit
            // Offline: typing does not shorten the backoff already waiting.
            state.status == SaveStatus.OFFLINE && timer != null -> Unit
            else -> schedule(autosaveDelay)
        }
    }

    /**
     * Restores a copy kept on the device. A copy made from an older version of the chapter is saved
     * against that older version, so the service answers `409` and the writer chooses; newer text
     * saved elsewhere is never overwritten silently.
     */
    fun restoreFrom(copy: LocalDraft) {
        copy.baseUpdatedAt?.let { saved = saved.copy(updatedAt = it) }
    }

    /** Replaces the baseline with a draft from the server (load, "Load the saved version"). */
    fun reset(draft: SavedDraft) {
        cancelTimer()
        generation++
        saved = draft
        overwriting = false
        wantTitle = false
        refusedTitle = null
        update(SaveState())
    }

    /** Stops timers and ignores answers still on their way. */
    fun dispose() {
        cancelTimer()
        generation++
    }

    /** Saves what is pending; completes with true when everything the writer typed is on the server. */
    fun request(includeTitle: Boolean = false): Deferred<Boolean> {
        cancelTimer()
        if (includeTitle) wantTitle = true
        again = true
        return running ?: scope.async { loop() }.also { running = it }
    }

    /** Saves now, including the title. */
    suspend fun flush(): Boolean = request(includeTitle = true).await()

    /** "Keep my text": saves without the conflict check until a save succeeds. */
    suspend fun overwrite(): Boolean {
        overwriting = true
        return flush()
    }

    /**
     * Runs [action] once pending saves are done; saves wait meanwhile, and [updatedAtOf] of the
     * action's answer becomes the next save's conflict check. With [requireSaved], answers
     * [ActionResult.Unsaved] instead of running the action when pending text could not be saved.
     */
    suspend fun <T> runAction(
        requireSaved: Boolean,
        updatedAtOf: (T) -> String?,
        action: suspend () -> ApiResult<T>,
    ): ActionResult<T> {
        var allSaved: Boolean
        // A save can be requested while waiting; loop until the queue is idle.
        do {
            allSaved = flush()
        } while (running != null)
        if (requireSaved && !allSaved) return ActionResult.Unsaved
        val release = CompletableDeferred<Unit>()
        held = release
        try {
            return when (val result = action()) {
                is ApiResult.Success -> {
                    updatedAtOf(result.value)?.let { saved = saved.copy(updatedAt = it) }
                    ActionResult.Done(result.value)
                }
                is ApiResult.Failure -> ActionResult.Failed(result.failure)
            }
        } finally {
            held = null
            release.complete(Unit)
        }
    }

    private suspend fun loop(): Boolean {
        try {
            while (again) {
                again = false
                held?.await()
                if (!saveOnce()) break
            }
        } finally {
            running = null
        }
        return !hasChanges() && state.status != SaveStatus.CONFLICT
    }

    /** One request. False stops the queue (failure, conflict, or reset). */
    private suspend fun saveOnce(): Boolean {
        if (state.status == SaveStatus.CONFLICT && !overwriting) return false
        val current = text()
        val sendTitle = titleSendable() && (wantTitle || overwriting || titleReady())
        if (current.body == saved.body && !sendTitle) return true

        val startedOn = generation
        val overwrite = overwriting
        val title = if (sendTitle) current.title.trim() else null
        update(state.copy(status = SaveStatus.SAVING, dirty = false, error = null))
        val result = send(SaveRequest(current.body, title, if (overwrite) null else saved.updatedAt))
        if (startedOn != generation) return false

        return when (result) {
            is ApiResult.Success -> {
                val draft = result.value
                saved = SavedDraft(draft.title, draft.body, draft.updatedAt)
                overwriting = false
                if (title != null) wantTitle = false
                update(state.copy(status = SaveStatus.SAVED, savedAt = now(), attempts = 0, error = null))
                onSaved(draft)
                if (hasChanges()) {
                    update(state.copy(dirty = true))
                    persistLocal()
                    if (bodyChanged() && !again) schedule(autosaveDelay)
                } else {
                    copies?.clear(storageKey)
                }
                true
            }
            is ApiResult.Failure -> {
                persistLocal()
                val failure = result.failure
                if (title != null &&
                    failure is ApiFailure.Http &&
                    failure.status == BAD_REQUEST &&
                    failure.field == "title"
                ) {
                    // The title alone was refused: say so, and save the body without it.
                    refusedTitle = title
                    onTitleRefused(failure.message)
                    again = true
                    update(state.copy(status = SaveStatus.IDLE, dirty = true))
                    return true
                }
                when (classify(failure)) {
                    Failure.CONFLICT ->
                        if (overwrite) {
                            // Another save slipped in while overwriting: keep the choice and try again.
                            offline()
                        } else {
                            update(state.copy(status = SaveStatus.CONFLICT, dirty = true, attempts = 0))
                            onConflict()
                        }
                    Failure.OFFLINE -> offline()
                    Failure.ERROR ->
                        update(
                            state.copy(
                                status = SaveStatus.ERROR,
                                dirty = true,
                                attempts = 0,
                                error = ContentError.of(result.failure),
                            ),
                        )
                }
                false
            }
        }
    }

    private fun offline() {
        update(state.copy(status = SaveStatus.OFFLINE, dirty = true, attempts = state.attempts + 1))
        schedule(retryDelay(state.attempts))
    }

    /** Copies unsaved text to the device, or clears the copy when nothing is unsaved. */
    fun persistLocal() {
        val copies = copies ?: return
        if (hasChanges()) {
            val current = text()
            copies.write(storageKey, LocalDraft(current.title, current.body, saved.updatedAt, now()))
        } else {
            copies.clear(storageKey)
        }
    }

    /**
     * The copy to offer when a chapter opens: the newest stored copy that differs from the server
     * draft (including copies that could not be opened before), moved to the offered key so new
     * typing cannot overwrite it. A copy that still cannot be opened is kept and reported.
     */
    suspend fun takeOfferedCopy(server: EditorText): OfferedCopy {
        val copies = copies ?: return OfferedCopy(null, unreadable = false)
        val offeredKey = DraftKeys.offered(storageKey)
        val main = copies.read(storageKey)
        val offered = copies.read(offeredKey)
        val aside =
            copies.setAside(storageKey) + copies.setAside(offeredKey).map { it.copy(id = OFFERED_ASIDE + it.id) }
        val found =
            (listOf(main, offered) + aside.map { it.read })
                .mapNotNull { (it as? DraftRead.Found)?.draft }
        val copy = found.filter { shouldOffer(it, server) }.maxByOrNull { it.storedAt }
        // The offered copy is written before anything it replaces is removed.
        if (copy != null) {
            copies.write(offeredKey, copy)
        } else if (offered is DraftRead.Found) {
            copies.clear(offeredKey)
        }
        if (main is DraftRead.Found) copies.clear(storageKey)
        // A set-aside copy goes only once it is the offered copy, or it holds nothing the server lacks.
        aside
            .filter { entry ->
                val found = (entry.read as? DraftRead.Found)?.draft
                found != null && (found == copy || !shouldOffer(found, server))
            }.forEach { entry ->
                if (entry.id.startsWith(OFFERED_ASIDE)) {
                    copies.dropSetAside(offeredKey, entry.id.removePrefix(OFFERED_ASIDE))
                } else {
                    copies.dropSetAside(storageKey, entry.id)
                }
            }
        val unreadable =
            main == DraftRead.Unreadable ||
                offered == DraftRead.Unreadable ||
                aside.any { it.read == DraftRead.Unreadable }
        return OfferedCopy(copy, unreadable)
    }

    /** Keeps the editor's current text as the offered copy (before loading another version). */
    fun offerCurrentText(): LocalDraft? {
        if (!hasChanges()) return null
        val current = text()
        val copy = LocalDraft(current.title, current.body, saved.updatedAt, now())
        copies?.write(DraftKeys.offered(storageKey), copy)
        return copy
    }

    /** The writer restored or discarded the offered copy. */
    fun settleOfferedCopy() {
        copies?.clear(DraftKeys.offered(storageKey))
    }

    private fun update(next: SaveState) {
        state = next
        onState(next)
    }

    private fun schedule(delayMillis: Long) {
        cancelTimer()
        timer =
            scope.launch {
                sleep(delayMillis)
                timer = null
                request()
            }
    }

    private fun cancelTimer() {
        timer?.cancel()
        timer = null
    }

    private enum class Failure { CONFLICT, OFFLINE, ERROR }

    private fun classify(failure: ApiFailure): Failure =
        when (failure) {
            ApiFailure.Network -> Failure.OFFLINE
            ApiFailure.Malformed -> Failure.ERROR
            is ApiFailure.Http ->
                when {
                    failure.status == CONFLICT -> Failure.CONFLICT
                    failure.status in RETRIED || failure.status >= SERVER_ERROR -> Failure.OFFLINE
                    else -> Failure.ERROR
                }
        }

    companion object {
        const val AUTOSAVE_DELAY = 2_000L
        private const val OFFERED_ASIDE = "offered:"
        private const val CONFLICT = 409
        private const val BAD_REQUEST = 400
        private const val TIMEOUT = 408
        private const val TOO_MANY_REQUESTS = 429
        private const val SERVER_ERROR = 500
        private val RETRIED = setOf(TIMEOUT, TOO_MANY_REQUESTS)
        private const val FIRST_RETRY = 2_000L
        private const val MAX_RETRY = 30_000L

        /** Wait before the next offline retry: 2 s doubling up to 30 s. */
        fun backoff(attempts: Int): Long {
            val doublings = (attempts - 1).coerceIn(0, 4)
            return minOf(MAX_RETRY, FIRST_RETRY shl doublings)
        }

        /** A stored copy worth offering: it differs from what the server has. */
        fun shouldOffer(
            local: LocalDraft,
            server: EditorText,
        ): Boolean = local.body != server.body || (local.title.isNotBlank() && local.title != server.title)
    }
}

/** What [ChapterSaver.takeOfferedCopy] found on the device. */
data class OfferedCopy(
    val copy: LocalDraft?,
    /** A copy exists that cannot be opened now; it is kept and tried again later. */
    val unreadable: Boolean,
)
