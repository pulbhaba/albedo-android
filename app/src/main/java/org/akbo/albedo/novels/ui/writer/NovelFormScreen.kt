package org.akbo.albedo.novels.ui.writer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.akbo.albedo.novels.R
import org.akbo.albedo.novels.data.novels.CompletionStatus
import org.akbo.albedo.novels.domain.FormMessage
import org.akbo.albedo.novels.domain.novels.NovelFormat
import org.akbo.albedo.novels.domain.writer.GenreStatus
import org.akbo.albedo.novels.domain.writer.NovelField
import org.akbo.albedo.novels.domain.writer.NovelForm
import org.akbo.albedo.novels.domain.writer.NovelFormState
import org.akbo.albedo.novels.domain.writer.NovelForms
import org.akbo.albedo.novels.domain.writer.PageStatus
import org.akbo.albedo.novels.ui.components.BusyButton
import org.akbo.albedo.novels.ui.components.ErrorState
import org.akbo.albedo.novels.ui.components.FormTextField
import org.akbo.albedo.novels.ui.components.LoadingState
import org.akbo.albedo.novels.ui.components.Notice
import org.akbo.albedo.novels.ui.components.NoticeTone
import org.akbo.albedo.novels.ui.components.text
import org.akbo.albedo.novels.ui.novels.label

object NovelFormTags {
    const val TITLE = "novel-form-title"
    const val SYNOPSIS = "novel-form-synopsis"
    const val COVER_URL = "novel-form-cover-url"
    const val TAG_INPUT = "novel-form-tag-input"
    const val ISBN = "novel-form-isbn"
    const val MORE = "novel-form-more"
    const val SUBMIT = "novel-form-submit"
    const val DELETE = "novel-form-delete"
    const val DELETE_CONFIRM_TEXT = "novel-form-delete-text"
    const val DELETE_CONFIRM = "novel-form-delete-confirm"
    const val LEAVE_DISCARD = "novel-form-leave-discard"
}

/**
 * New novel and novel settings (one form): title, synopsis, cover URL, up to three genres, up to ten
 * tags, completion status and, under More, the ISBN. Errors show under their field. Settings add
 * [coverSection] (the cover upload) and deleting the novel after typing its title. Leaving with
 * unsaved changes asks first.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NovelFormScreen(
    state: NovelFormState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onRetryGenres: () -> Unit,
    onEdit: ((NovelForm) -> NovelForm) -> Unit,
    onSubmit: () -> Unit,
    onTagInput: (String) -> Unit,
    onCommitTags: () -> Unit,
    confirmsDelete: (String) -> Boolean,
    onDelete: (String) -> Unit,
    onDismissDeleteError: () -> Unit,
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    coverSection: (@Composable () -> Unit)? = null,
) {
    var askLeave by rememberSaveable { mutableStateOf(false) }
    val guardedBack = { if (state.dirty) askLeave = true else onBack() }
    BackHandler(enabled = state.dirty) { askLeave = true }
    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(
                            if (state.isNew) R.string.novel_form_new_title else R.string.novel_form_settings_title,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = guardedBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { padding ->
        when (state.status) {
            PageStatus.LOADING -> LoadingState(stringResource(R.string.dashboard_loading), Modifier.padding(padding))
            PageStatus.ERROR ->
                ErrorState(
                    title = stringResource(R.string.dashboard_error_title),
                    message = state.loadError?.writerMessage().orEmpty(),
                    onRetry = onRetry,
                    modifier = Modifier.padding(padding).padding(16.dp),
                )
            PageStatus.READY ->
                Column(
                    modifier =
                        Modifier
                            .padding(
                                padding,
                            ).fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    if (state.isNew) {
                        Text(
                            stringResource(R.string.novel_form_new_intro),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    FormFields(state, onEdit, onRetryGenres, onTagInput, onCommitTags)
                    if (state.isNew) {
                        Text(
                            stringResource(R.string.novel_form_cover_later),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    coverSection?.invoke()
                    state.submitError?.let {
                        val failed =
                            if (state.isNew) R.string.novel_form_create_failed else R.string.novel_form_save_failed
                        Notice(
                            title = stringResource(failed),
                            text = it.writerMessage(),
                            tone = NoticeTone.ERROR,
                        )
                    }
                    BusyButton(
                        label =
                            stringResource(
                                if (state.isNew) R.string.novel_form_create else R.string.novel_form_save,
                            ),
                        busyLabel =
                            stringResource(
                                if (state.isNew) R.string.novel_form_creating else R.string.novel_form_saving,
                            ),
                        busy = state.saving,
                        onClick = onSubmit,
                        modifier = Modifier.testTag(NovelFormTags.SUBMIT),
                    )
                    if (!state.isNew) {
                        DangerZone(state, confirmsDelete, onDelete, onDismissDeleteError)
                    }
                }
        }
    }
    if (askLeave) {
        AlertDialog(
            onDismissRequest = { askLeave = false },
            title = {
                Text(
                    stringResource(
                        if (state.isNew) R.string.novel_form_leave_new_title else R.string.novel_form_leave_title,
                    ),
                )
            },
            text = {
                Text(
                    stringResource(
                        if (state.isNew) R.string.novel_form_leave_new_body else R.string.novel_form_leave_body,
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        askLeave = false
                        onBack()
                    },
                    modifier = Modifier.testTag(NovelFormTags.LEAVE_DISCARD),
                ) { Text(stringResource(R.string.action_discard_changes)) }
            },
            dismissButton = {
                TextButton(
                    onClick = { askLeave = false },
                ) { Text(stringResource(R.string.action_keep_editing)) }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FormFields(
    state: NovelFormState,
    onEdit: ((NovelForm) -> NovelForm) -> Unit,
    onRetryGenres: () -> Unit,
    onTagInput: (String) -> Unit,
    onCommitTags: () -> Unit,
) {
    val form = state.form
    val errors = state.errors
    FormTextField(
        value = form.title,
        onValueChange = { value -> onEdit { it.copy(title = value) } },
        label = stringResource(R.string.novel_form_title),
        error = errors[NovelField.TITLE],
        testTag = NovelFormTags.TITLE,
    )
    MultilineField(
        value = form.synopsis,
        onValueChange = { value -> onEdit { it.copy(synopsis = value) } },
        label = stringResource(R.string.novel_form_synopsis),
        hint =
            stringResource(R.string.novel_form_synopsis_hint) + " " +
                stringResource(R.string.novel_form_count, form.synopsis.trim().length, NovelForms.MAX_SYNOPSIS_LENGTH),
        error = errors[NovelField.SYNOPSIS],
        testTag = NovelFormTags.SYNOPSIS,
    )
    FormTextField(
        value = form.coverUrl,
        onValueChange = { value -> onEdit { it.copy(coverUrl = value) } },
        label = stringResource(R.string.novel_form_cover_url),
        hint =
            if (state.novel?.coverImageUrl != null) {
                stringResource(R.string.novel_form_cover_url_hidden)
            } else {
                stringResource(R.string.novel_form_cover_url_hint)
            },
        error = errors[NovelField.COVER_URL],
        keyboardType = KeyboardType.Uri,
        testTag = NovelFormTags.COVER_URL,
    )
    GenreField(state, onEdit, onRetryGenres)
    TagField(form, state.tagInput, errors[NovelField.TAGS], onEdit, onTagInput, onCommitTags)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.novel_form_completion), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CompletionStatus.entries.forEach { status ->
                FilterChip(
                    selected = form.completion == status,
                    onClick = { onEdit { it.copy(completion = status) } },
                    label = { Text(status.label()) },
                )
            }
        }
    }
    var more by rememberSaveable { mutableStateOf(false) }
    val showMore = more || form.isbn.isNotBlank() || errors[NovelField.ISBN] != null
    if (showMore) {
        FormTextField(
            value = form.isbn,
            onValueChange = { value -> onEdit { it.copy(isbn = value) } },
            label = stringResource(R.string.novel_form_isbn),
            hint = stringResource(R.string.novel_form_isbn_hint),
            error = errors[NovelField.ISBN],
            imeAction = ImeAction.Done,
            testTag = NovelFormTags.ISBN,
        )
    } else {
        TextButton(onClick = { more = true }, modifier = Modifier.testTag(NovelFormTags.MORE)) {
            Text(stringResource(R.string.novel_form_more))
        }
    }
}

@Composable
private fun MultilineField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    hint: String,
    error: FormMessage?,
    testTag: String,
) {
    val errorText = error?.text()
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        minLines = 4,
        isError = errorText != null,
        supportingText = { Text(errorText ?: hint) },
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag(testTag)
                .then(if (errorText != null) Modifier.semantics { error(errorText) } else Modifier),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GenreField(
    state: NovelFormState,
    onEdit: ((NovelForm) -> NovelForm) -> Unit,
    onRetryGenres: () -> Unit,
) {
    val selected = state.form.genres
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.novel_form_genres), style = MaterialTheme.typography.titleSmall)
        when (state.genreStatus) {
            GenreStatus.LOADING ->
                Text(
                    stringResource(R.string.novel_form_genres_loading),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            GenreStatus.FAILED ->
                Row {
                    Text(
                        stringResource(R.string.novel_form_genres_failed),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onRetryGenres) { Text(stringResource(R.string.action_try_again)) }
                }
            GenreStatus.READY -> Unit
        }
        val known = state.genres.map { it.slug to it.name }
        // A genre the novel has that the list no longer offers (retired) stays visible and removable.
        val choices =
            known +
                selected.filter { slug -> known.none { it.first == slug } }.map { it to NovelFormat.slugInWords(it) }
        if (choices.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                choices.forEach { (slug, name) ->
                    val isSelected = slug in selected
                    FilterChip(
                        selected = isSelected,
                        onClick = { onEdit { it.copy(genres = NovelForms.toggleGenre(it.genres, slug)) } },
                        enabled = isSelected || selected.size < NovelForms.MAX_GENRES,
                        label = { Text(name) },
                    )
                }
            }
        }
        val errorText = state.errors[NovelField.GENRES]?.text()
        Text(
            errorText ?: stringResource(R.string.novel_form_genres_hint, NovelForms.MAX_GENRES),
            style = MaterialTheme.typography.bodySmall,
            color =
                if (errorText !=
                    null
                ) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagField(
    form: NovelForm,
    input: String,
    error: FormMessage?,
    onEdit: ((NovelForm) -> NovelForm) -> Unit,
    onInput: (String) -> Unit,
    onCommit: () -> Unit,
) {
    val full = form.tags.size >= NovelForms.MAX_TAGS
    val add = { if (input.isNotBlank() && !full) onCommit() }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.novel_form_tags), style = MaterialTheme.typography.titleSmall)
        if (form.tags.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                form.tags.forEach { tag ->
                    val removeLabel = stringResource(R.string.novel_form_remove_tag, tag)
                    InputChip(
                        selected = false,
                        onClick = { onEdit { it.copy(tags = it.tags - tag) } },
                        label = { Text(tag) },
                        trailingIcon = { Icon(painterResource(R.drawable.ic_close), contentDescription = null) },
                        modifier = Modifier.semantics { contentDescription = removeLabel },
                    )
                }
            }
        }
        val errorText = error?.text()
        OutlinedTextField(
            value = input,
            onValueChange = onInput,
            label = { Text(stringResource(R.string.novel_form_tag_input)) },
            enabled = !full,
            singleLine = true,
            isError = errorText != null,
            supportingText = {
                Text(
                    errorText
                        ?: if (full) {
                            stringResource(R.string.novel_form_tags_full, NovelForms.MAX_TAGS)
                        } else {
                            pluralStringResource(
                                R.plurals.novel_form_tags_hint,
                                NovelForms.MAX_TAGS,
                                NovelForms.MAX_TAGS,
                            )
                        },
                )
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { add() }),
            trailingIcon = {
                TextButton(
                    onClick = add,
                    enabled = input.isNotBlank() && !full,
                ) { Text(stringResource(R.string.action_add)) }
            },
            modifier =
                Modifier
                    .fillMaxWidth()
                    .testTag(NovelFormTags.TAG_INPUT)
                    // Leaving the field adds what was typed, like the web form.
                    .onFocusChanged { if (!it.isFocused && input.isNotBlank()) onCommit() }
                    .then(if (errorText != null) Modifier.semantics { error(errorText) } else Modifier),
        )
    }
}

/** Deleting the novel needs its title typed exactly. */
@Composable
private fun DangerZone(
    state: NovelFormState,
    confirmsDelete: (String) -> Boolean,
    onDelete: (String) -> Unit,
    onDismissDeleteError: () -> Unit,
) {
    var asking by rememberSaveable { mutableStateOf(false) }
    var typed by rememberSaveable { mutableStateOf("") }
    HorizontalDivider()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.novel_form_danger_zone),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            stringResource(R.string.novel_form_delete_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(
            onClick = {
                typed = ""
                onDismissDeleteError()
                asking = true
            },
            modifier = Modifier.testTag(NovelFormTags.DELETE),
        ) { Text(stringResource(R.string.novel_form_delete), color = MaterialTheme.colorScheme.error) }
    }
    if (asking) {
        val title = state.novel?.title.orEmpty()
        AlertDialog(
            onDismissRequest = { if (!state.deleting) asking = false },
            title = { Text(stringResource(R.string.novel_form_delete_title, title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.novel_form_delete_body))
                    OutlinedTextField(
                        value = typed,
                        onValueChange = { typed = it },
                        label = { Text(stringResource(R.string.novel_form_delete_type_title)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag(NovelFormTags.DELETE_CONFIRM_TEXT),
                    )
                    state.deleteError?.let {
                        Text(
                            stringResource(R.string.novel_form_delete_failed) + " " + it.writerMessage(),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { onDelete(typed) },
                    enabled = confirmsDelete(typed) && !state.deleting,
                    modifier = Modifier.testTag(NovelFormTags.DELETE_CONFIRM),
                ) {
                    Text(
                        stringResource(
                            if (state.deleting) R.string.novel_form_deleting else R.string.novel_form_delete,
                        ),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { asking = false }, enabled = !state.deleting) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}
