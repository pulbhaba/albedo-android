package org.akbo.albedo.novels.domain.admin

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.akbo.albedo.novels.data.admin.ModerationGenreDto
import org.akbo.albedo.novels.data.api.ApiFailure
import org.akbo.albedo.novels.data.api.ApiResult
import org.akbo.albedo.novels.domain.novels.ContentError
import org.akbo.albedo.novels.domain.novels.ListStatus

/** A problem with a genre field: the app's own rule, or the service's message. */
sealed interface GenreFieldError {
    data class Rule(
        val problem: ModerationProblem,
    ) : GenreFieldError

    /** `409`: a genre with this slug exists (slugs are permanent, even when retired). */
    data class SlugTaken(
        val slug: String,
    ) : GenreFieldError

    /**
     * `400` naming this field: the service refused the value. The screen says so in the app's
     * language; [message] is the service's English text, kept for logs and tests.
     */
    data class Refused(
        val message: String,
    ) : GenreFieldError
}

/** The Add a genre form. The slug follows the name until the administrator edits it. */
data class GenreForm(
    val name: String = "",
    val slug: String = "",
    val slugEdited: Boolean = false,
    val nameError: GenreFieldError? = null,
    val slugError: GenreFieldError? = null,
    /** A refusal that belongs to no single field. */
    val formError: AdminError? = null,
)

/** A rename in progress. */
data class GenreRename(
    val slug: String,
    val name: String,
    val error: GenreFieldError? = null,
)

/** A refused change to one genre, shown on its row. */
data class GenreRowError(
    val slug: String,
    val error: AdminError,
)

/** A confirmed change, shown once. */
sealed interface GenreDone {
    val name: String

    data class Added(
        override val name: String,
    ) : GenreDone

    data class Renamed(
        override val name: String,
    ) : GenreDone

    data class Retired(
        override val name: String,
    ) : GenreDone

    data class Restored(
        override val name: String,
    ) : GenreDone
}

data class GenresState(
    val status: ListStatus = ListStatus.LOADING,
    val items: List<ModerationGenreDto> = emptyList(),
    val error: ContentError? = null,
    val refreshing: Boolean = false,
    val refreshError: ContentError? = null,
    val form: GenreForm = GenreForm(),
    val adding: Boolean = false,
    val renaming: GenreRename? = null,
    /** Genres with a change on its way; their controls wait. */
    val busy: Set<String> = emptySet(),
    /** A genre used by novels waiting for Retire to be confirmed. */
    val confirmRetire: ModerationGenreDto? = null,
    val rowError: GenreRowError? = null,
    val done: GenreDone? = null,
)

/**
 * Genres for administrators: the list (retired ones included, with novel counts), Add a genre
 * (slug and name checked first; `409` when the slug exists), Rename, Retire and bring back. Free of
 * Android so it runs in unit tests.
 *
 * - A change is shown only when the service confirms it; a refusal is shown on its row or field and
 *   the genre stays as it was. One change per genre at a time; Add waits while one add is running.
 * - Add works only once the list has loaded, and a new genre is merged only into a loaded list.
 * - Retiring a genre that novels use asks first; bringing one back never does.
 * - The list is empty only for a `204` or an explicit empty list. A refresh keeps the list; answers
 *   to an older load are dropped and a load that overlapped a change is sent again.
 * - Coroutine cancellation (the screen closing) is silent.
 */
class GenresController(
    private val scope: CoroutineScope,
    private val fetch: suspend () -> ApiResult<List<ModerationGenreDto>>,
    private val create: suspend (slug: String, name: String) -> ApiResult<ModerationGenreDto>,
    private val update: suspend (slug: String, name: String?, retired: Boolean?) -> ApiResult<ModerationGenreDto>,
) {
    private val mutableState = MutableStateFlow(GenresState())
    val state: StateFlow<GenresState> = mutableState.asStateFlow()

    private var loadJob: Job? = null
    private var sequence = 0L
    private var writes = 0L

    private val loaded: Boolean
        get() = mutableState.value.status == ListStatus.READY || mutableState.value.status == ListStatus.EMPTY

    fun load() {
        mutableState.update { it.copy(status = ListStatus.LOADING, error = null, refreshError = null) }
        start()
    }

    fun refresh(userRefresh: Boolean) {
        if (!loaded) {
            if (loadJob?.isActive != true) load()
            return
        }
        if (!userRefresh && loadJob?.isActive == true) return
        mutableState.update { it.copy(refreshing = userRefresh || it.refreshing) }
        start()
    }

    private fun start() {
        loadJob?.cancel()
        val current = ++sequence
        loadJob =
            scope.launch {
                var result: ApiResult<List<ModerationGenreDto>>
                do {
                    val writesBefore = writes
                    result = fetch()
                    if (current != sequence) return@launch
                } while (writesBefore != writes)
                mutableState.update { state ->
                    when (result) {
                        is ApiResult.Success -> {
                            val items = result.value.distinctBy { it.slug }
                            state.copy(
                                status = if (items.isEmpty()) ListStatus.EMPTY else ListStatus.READY,
                                items = items,
                                error = null,
                                refreshing = false,
                                refreshError = null,
                            )
                        }
                        is ApiResult.Failure -> {
                            val error = ContentError.of(result.failure)
                            if (state.status == ListStatus.READY || state.status == ListStatus.EMPTY) {
                                state.copy(refreshing = false, refreshError = error)
                            } else {
                                state.copy(
                                    status = ListStatus.ERROR,
                                    error = error,
                                    items = emptyList(),
                                    refreshing = false,
                                )
                            }
                        }
                    }
                }
            }
    }

    fun editName(name: String) {
        mutableState.update { state ->
            val form = state.form
            val slug = if (form.slugEdited) form.slug else ModerationRules.suggestSlug(name)
            state.copy(
                form =
                    form.copy(
                        name = name,
                        slug = slug,
                        nameError =
                            form.nameError?.let {
                                ModerationRules
                                    .nameProblem(
                                        name,
                                    )?.let(GenreFieldError::Rule)
                            },
                        slugError = if (form.slugEdited) form.slugError else null,
                        formError = null,
                    ),
            )
        }
    }

    fun editSlug(slug: String) {
        mutableState.update { state ->
            val form = state.form
            state.copy(
                form =
                    form.copy(
                        slug = slug,
                        slugEdited = slug.isNotEmpty(),
                        slugError =
                            form.slugError?.let {
                                ModerationRules
                                    .slugProblem(
                                        slug,
                                    )?.let(GenreFieldError::Rule)
                            },
                        formError = null,
                    ),
            )
        }
    }

    /** Adds the genre in the form; problems are shown on their fields and nothing is sent. */
    fun add() {
        val state = mutableState.value
        // Only into a loaded list: a new genre must not stand in for a list that never loaded.
        if (state.adding || !loaded) return
        val form = state.form
        val name = ModerationRules.genreName(form.name)
        val slug = form.slug.trim()
        val nameProblem = ModerationRules.nameProblem(name)
        val slugProblem = ModerationRules.slugProblem(slug)
        if (nameProblem != null || slugProblem != null) {
            mutableState.update {
                it.copy(
                    form =
                        form.copy(
                            nameError = nameProblem?.let(GenreFieldError::Rule),
                            slugError = slugProblem?.let(GenreFieldError::Rule),
                        ),
                )
            }
            return
        }
        mutableState.update { it.copy(adding = true, form = form.copy(formError = null), done = null) }
        scope.launch {
            val result =
                try {
                    create(slug, name)
                } finally {
                    writes++
                    mutableState.update { it.copy(adding = false) }
                }
            when (result) {
                is ApiResult.Success -> {
                    // The list may have failed to refresh into an error meanwhile: then load it again
                    // rather than show the new genre alone as if it were the whole list.
                    val merge = loaded
                    mutableState.update {
                        val items =
                            if (merge) {
                                it.items.filterNot { genre -> genre.slug == result.value.slug } + result.value
                            } else {
                                it.items
                            }
                        it.copy(
                            items = items,
                            status = if (merge) ListStatus.READY else it.status,
                            form = GenreForm(),
                            done = GenreDone.Added(result.value.name),
                        )
                    }
                    if (!merge) load()
                }
                is ApiResult.Failure ->
                    mutableState.update {
                        it.copy(
                            form = refusedForm(it.form, slug, result.failure),
                        )
                    }
            }
        }
    }

    private fun refusedForm(
        form: GenreForm,
        slug: String,
        failure: ApiFailure,
    ): GenreForm {
        val http = failure as? ApiFailure.Http
        return when {
            http?.status == CONFLICT -> form.copy(slugError = GenreFieldError.SlugTaken(slug))
            http?.status == BAD_REQUEST && http.field == "slug" ->
                form.copy(slugError = GenreFieldError.Refused(http.message))
            http?.status == BAD_REQUEST && http.field == "name" ->
                form.copy(nameError = GenreFieldError.Refused(http.message))
            else -> form.copy(formError = AdminError.of(failure))
        }
    }

    fun startRename(slug: String) {
        val state = mutableState.value
        val genre = state.items.firstOrNull { it.slug == slug } ?: return
        if (slug in state.busy) return
        mutableState.update { it.copy(renaming = GenreRename(slug, genre.name), rowError = null) }
    }

    fun editRename(name: String) {
        mutableState.update { state ->
            val renaming = state.renaming ?: return@update state
            val error = renaming.error?.let { ModerationRules.nameProblem(name)?.let(GenreFieldError::Rule) }
            state.copy(renaming = renaming.copy(name = name, error = error))
        }
    }

    fun cancelRename() {
        mutableState.update { it.copy(renaming = null) }
    }

    /** Saves the rename; an unchanged name just closes the editor. */
    fun saveRename() {
        val state = mutableState.value
        val renaming = state.renaming ?: return
        if (renaming.slug in state.busy) return
        val genre = state.items.firstOrNull { it.slug == renaming.slug } ?: return
        val name = ModerationRules.genreName(renaming.name)
        ModerationRules.nameProblem(name)?.let { problem ->
            mutableState.update { it.copy(renaming = renaming.copy(error = GenreFieldError.Rule(problem))) }
            return
        }
        if (name == genre.name) {
            mutableState.update { it.copy(renaming = null) }
            return
        }
        change(genre, name = name, retired = null) { GenreDone.Renamed(it.name) }
    }

    /** Retires or brings back a genre; retiring one that novels use asks first. */
    fun setRetired(
        slug: String,
        retired: Boolean,
    ) {
        val state = mutableState.value
        val genre = state.items.firstOrNull { it.slug == slug } ?: return
        if (slug in state.busy || genre.retired == retired) return
        if (retired && genre.novelCount > 0) {
            mutableState.update { it.copy(confirmRetire = genre, rowError = null) }
            return
        }
        retire(genre, retired)
    }

    fun confirmRetire() {
        val genre = mutableState.value.confirmRetire ?: return
        mutableState.update { it.copy(confirmRetire = null) }
        if (genre.slug in mutableState.value.busy) return
        retire(genre, retired = true)
    }

    fun dismissRetire() {
        mutableState.update { it.copy(confirmRetire = null) }
    }

    private fun retire(
        genre: ModerationGenreDto,
        retired: Boolean,
    ) = change(genre, name = null, retired = retired) {
        if (retired) GenreDone.Retired(it.name) else GenreDone.Restored(it.name)
    }

    private fun change(
        genre: ModerationGenreDto,
        name: String?,
        retired: Boolean?,
        done: (ModerationGenreDto) -> GenreDone,
    ) {
        val slug = genre.slug
        mutableState.update { it.copy(busy = it.busy + slug, rowError = null, done = null) }
        scope.launch {
            val result =
                try {
                    update(slug, name, retired)
                } finally {
                    writes++
                    mutableState.update { it.copy(busy = it.busy - slug) }
                }
            when (result) {
                is ApiResult.Success ->
                    mutableState.update { state ->
                        state.copy(
                            items = state.items.map { if (it.slug == slug) result.value else it },
                            renaming = state.renaming?.takeUnless { name != null && it.slug == slug },
                            done = done(result.value),
                        )
                    }
                is ApiResult.Failure -> {
                    val http = result.failure as? ApiFailure.Http
                    mutableState.update { state ->
                        val renaming = state.renaming
                        if (name != null && renaming?.slug == slug && http?.status == BAD_REQUEST) {
                            state.copy(renaming = renaming.copy(error = GenreFieldError.Refused(http.message)))
                        } else {
                            state.copy(rowError = GenreRowError(slug, AdminError.of(result.failure)))
                        }
                    }
                    if (http?.status == NOT_FOUND) refresh(userRefresh = false)
                }
            }
        }
    }

    fun doneShown() {
        mutableState.update { it.copy(done = null) }
    }

    fun dismissRowError() {
        mutableState.update { it.copy(rowError = null) }
    }

    fun dismissRefreshError() {
        mutableState.update { it.copy(refreshError = null) }
    }

    private companion object {
        const val BAD_REQUEST = 400
        const val NOT_FOUND = 404
        const val CONFLICT = 409
    }
}
