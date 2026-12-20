package org.akbo.albedo.novels.domain.writer

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import org.akbo.albedo.novels.data.api.ApiResult
import org.akbo.albedo.novels.data.novels.GenreDto
import org.akbo.albedo.novels.data.novels.ManuscriptDto
import org.akbo.albedo.novels.domain.FormErrors
import org.akbo.albedo.novels.domain.novels.ContentError

/** The genre choices: loading, loaded, or unavailable (the form still works without them). */
enum class GenreStatus { LOADING, READY, FAILED }

/** Where the form asks to go once a write is done. */
sealed interface NovelFormDone {
    data class Created(
        val novelId: String,
    ) : NovelFormDone

    /** The changes are saved (or there were none). */
    data object Saved : NovelFormDone

    data object Deleted : NovelFormDone
}

data class NovelFormState(
    /** Null for a new novel. */
    val novelId: String? = null,
    val status: PageStatus = PageStatus.READY,
    val loadError: ContentError? = null,
    /** The novel as last loaded or saved (settings only). */
    val novel: ManuscriptDto? = null,
    val form: NovelForm = NovelForm(),
    /** A tag typed but not added yet; Save and leaving the field add it. */
    val tagInput: String = "",
    /** What the form started from; the leave guard compares against it. */
    val original: NovelForm = NovelForm(),
    val errors: FormErrors<NovelField> = FormErrors(),
    /** A failure that belongs to no field. */
    val submitError: ContentError? = null,
    val saving: Boolean = false,
    val deleting: Boolean = false,
    val deleteError: ContentError? = null,
    val genres: List<GenreDto> = emptyList(),
    val genreStatus: GenreStatus = GenreStatus.LOADING,
    val done: NovelFormDone? = null,
) {
    val isNew: Boolean get() = novelId == null

    /** Leaving now would lose what the writer typed. */
    val dirty: Boolean
        get() = status == PageStatus.READY && (form != original || tagInput.isNotBlank()) && done == null
}

/**
 * The new novel and novel settings form (one form, like the web app), free of Android.
 *
 * Saving checks the service's rules first; a `400` naming a field shows the service's message under
 * it and a `409` marks the ISBN as used by another novel. Settings send only the changed fields. A
 * failed write keeps the form as typed and is never treated as done. Deleting needs the novel's
 * title typed exactly. Cancellation is silent.
 */
class NovelFormController(
    private val scope: CoroutineScope,
    private val novelId: String?,
    private val loadNovel: suspend (String) -> ApiResult<ManuscriptDto>,
    private val loadGenres: suspend () -> ApiResult<List<GenreDto>>,
    private val create: suspend (JsonObject) -> ApiResult<ManuscriptDto>,
    private val update: suspend (String, JsonObject) -> ApiResult<ManuscriptDto>,
    private val deleteNovel: suspend (String) -> ApiResult<Unit>,
) {
    private val mutableState =
        MutableStateFlow(
            NovelFormState(novelId = novelId, status = if (novelId == null) PageStatus.READY else PageStatus.LOADING),
        )
    val state: StateFlow<NovelFormState> = mutableState.asStateFlow()

    private var loadSequence = 0L

    fun start() {
        loadGenreChoices()
        if (novelId != null) load()
    }

    /** Loads the novel for settings (or again after a failure). */
    fun load() {
        val id = novelId ?: return
        val current = ++loadSequence
        mutableState.update { it.copy(status = PageStatus.LOADING, loadError = null) }
        scope.launch {
            val result = loadNovel(id)
            if (current != loadSequence) return@launch
            mutableState.update {
                when (result) {
                    is ApiResult.Success -> {
                        val form = NovelForm.from(result.value)
                        it.copy(status = PageStatus.READY, novel = result.value, form = form, original = form)
                    }
                    is ApiResult.Failure ->
                        it.copy(
                            status = PageStatus.ERROR,
                            loadError = ContentError.of(result.failure),
                        )
                }
            }
        }
    }

    fun loadGenreChoices() {
        mutableState.update { it.copy(genreStatus = GenreStatus.LOADING) }
        scope.launch {
            val result = loadGenres()
            mutableState.update {
                when (result) {
                    is ApiResult.Success -> it.copy(genres = result.value, genreStatus = GenreStatus.READY)
                    is ApiResult.Failure -> it.copy(genreStatus = GenreStatus.FAILED)
                }
            }
        }
    }

    /** The writer changed the form; the error of each changed field goes away. */
    fun edit(change: (NovelForm) -> NovelForm) {
        mutableState.update { state ->
            val form = change(state.form)
            val changed = NovelField.entries.filter { field -> value(form, field) != value(state.form, field) }
            state.copy(
                form = form,
                errors = state.errors.copy(fields = state.errors.fields - changed.toSet()),
                submitError = null,
            )
        }
    }

    fun editTagInput(text: String) {
        mutableState.update { it.copy(tagInput = text) }
    }

    /**
     * Adds the typed tags (comma-separated) to the form. More than the limit stay in the form so the
     * limit error shows instead of tags disappearing.
     */
    fun commitTags() {
        val typed = mutableState.value.tagInput
        if (typed.isBlank()) {
            if (typed.isNotEmpty()) mutableState.update { it.copy(tagInput = "") }
            return
        }
        edit { it.copy(tags = NovelForms.addTags(it.tags, typed)) }
        mutableState.update { it.copy(tagInput = "") }
    }

    fun submit() {
        // A tag typed without pressing Done or Add is part of what the writer saves.
        if (!mutableState.value.saving) commitTags()
        val state = mutableState.value
        if (state.saving || state.status != PageStatus.READY) return
        val errors = NovelForms.validate(state.form)
        if (!errors.isEmpty) {
            mutableState.update { it.copy(errors = errors, submitError = null) }
            return
        }
        val id = state.novelId
        val payload =
            if (id ==
                null
            ) {
                NovelForms.createPayload(state.form)
            } else {
                NovelForms.updatePayload(state.form, state.original)
            }
        if (id != null && payload.isEmpty()) {
            mutableState.update { it.copy(done = NovelFormDone.Saved) }
            return
        }
        val sent = state.form
        mutableState.update { it.copy(saving = true, errors = FormErrors(), submitError = null) }
        scope.launch {
            val result =
                try {
                    if (id == null) create(payload) else update(id, payload)
                } finally {
                    mutableState.update { it.copy(saving = false) }
                }
            mutableState.update { current ->
                when (result) {
                    is ApiResult.Success -> {
                        val saved = NovelForm.from(result.value)
                        // Typing during the save stays in the form; the baseline is what the service stored.
                        current.copy(
                            novel = result.value,
                            original = saved,
                            form = if (current.form == sent) saved else current.form,
                            done = if (id == null) NovelFormDone.Created(result.value.id) else NovelFormDone.Saved,
                        )
                    }
                    is ApiResult.Failure -> {
                        val fieldErrors = NovelForms.fieldErrors(result.failure)
                        if (fieldErrors != null) {
                            current.copy(errors = fieldErrors)
                        } else {
                            current.copy(submitError = ContentError.of(result.failure))
                        }
                    }
                }
            }
        }
    }

    /** Whether [typed] confirms deleting the novel: its title, ignoring surrounding spaces. */
    fun confirmsDelete(typed: String): Boolean {
        val title =
            mutableState.value.novel
                ?.title
                ?.trim() ?: return false
        return title.isNotEmpty() && typed.trim() == title
    }

    fun delete(typed: String) {
        val id = novelId ?: return
        val state = mutableState.value
        if (state.deleting || !confirmsDelete(typed)) return
        mutableState.update { it.copy(deleting = true, deleteError = null) }
        scope.launch {
            val result =
                try {
                    deleteNovel(id)
                } finally {
                    mutableState.update { it.copy(deleting = false) }
                }
            mutableState.update {
                when (result) {
                    is ApiResult.Success -> it.copy(done = NovelFormDone.Deleted)
                    is ApiResult.Failure -> it.copy(deleteError = ContentError.of(result.failure))
                }
            }
        }
    }

    /** The novel changed outside the form (a cover upload or removal); the form fields stay as typed. */
    fun novelChanged(novel: ManuscriptDto) {
        mutableState.update { it.copy(novel = novel) }
    }

    fun dismissDeleteError() {
        mutableState.update { it.copy(deleteError = null) }
    }

    /** The screen handled [NovelFormState.done]; a later save reports again. */
    fun doneHandled() {
        mutableState.update { it.copy(done = null) }
    }

    private fun value(
        form: NovelForm,
        field: NovelField,
    ): Any =
        when (field) {
            NovelField.TITLE -> form.title
            NovelField.SYNOPSIS -> form.synopsis
            NovelField.COVER_URL -> form.coverUrl
            NovelField.GENRES -> form.genres
            NovelField.TAGS -> form.tags
            NovelField.COMPLETION_STATUS -> form.completion
            NovelField.ISBN -> form.isbn
        }
}
