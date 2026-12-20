package org.akbo.albedo.novels.ui.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.akbo.albedo.novels.R
import org.akbo.albedo.novels.data.admin.ModerationGenreDto
import org.akbo.albedo.novels.domain.admin.AdminError
import org.akbo.albedo.novels.domain.admin.GenreDone
import org.akbo.albedo.novels.domain.admin.GenreFieldError
import org.akbo.albedo.novels.domain.admin.GenresState
import org.akbo.albedo.novels.domain.novels.ListStatus
import org.akbo.albedo.novels.ui.components.BusyButton
import org.akbo.albedo.novels.ui.components.EmptyState
import org.akbo.albedo.novels.ui.components.ErrorState
import org.akbo.albedo.novels.ui.components.LoadingState
import org.akbo.albedo.novels.ui.components.Notice
import org.akbo.albedo.novels.ui.components.NoticeTone

object GenresTags {
    const val LIST = "genres-list"
    const val NAME = "genres-name"
    const val SLUG = "genres-slug"
    const val ADD = "genres-add"
    const val GENRE = "genres-genre"
    const val RENAME = "genres-rename"
    const val RENAME_FIELD = "genres-rename-field"
    const val SAVE_RENAME = "genres-save-rename"
    const val CONFIRM_RETIRE = "genres-confirm-retire"
    const val DONE = "genres-done"
    const val ROW_ERROR = "genres-row-error"
    const val REFRESH_FAILED = "genres-refresh-failed"

    fun retired(slug: String) = "genres-retired-$slug"
}

/**
 * Genres: Add a genre (name and a permanent slug, suggested from the name), and per genre its
 * slug, name, novel count, Rename and a Retired switch. Every change is shown only when the
 * service confirms it; a genre's controls wait while its change is on its way.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GenresSection(
    state: GenresState,
    onName: (String) -> Unit,
    onSlug: (String) -> Unit,
    onAdd: () -> Unit,
    onStartRename: (String) -> Unit,
    onRename: (String) -> Unit,
    onSaveRename: () -> Unit,
    onCancelRename: () -> Unit,
    onRetired: (slug: String, retired: Boolean) -> Unit,
    onConfirmRetire: () -> Unit,
    onDismissRetire: () -> Unit,
    onRetry: () -> Unit,
    onRefresh: () -> Unit,
    onDismissDone: () -> Unit,
    onDismissRowError: () -> Unit,
    onDismissRefreshError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PullToRefreshBox(isRefreshing = state.refreshing, onRefresh = onRefresh, modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().testTag(GenresTags.LIST),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "header") {
                AdminHeader(
                    title = stringResource(R.string.admin_genres_title),
                    description = stringResource(R.string.admin_genres_intro),
                )
            }
            item(key = "add") { AddGenre(state, onName, onSlug, onAdd) }
            state.done?.let { done ->
                item(key = "done") {
                    Notice(
                        text = doneText(done),
                        tone = NoticeTone.SUCCESS,
                        modifier = Modifier.testTag(GenresTags.DONE).semantics { liveRegion = LiveRegionMode.Polite },
                    ) { TextButton(onClick = onDismissDone) { Text(stringResource(R.string.action_close)) } }
                }
            }
            state.refreshError?.let { error ->
                item(key = "refresh-failed") {
                    Notice(
                        title = stringResource(R.string.admin_genres_refresh_failed),
                        text = error.adminMessage(),
                        tone = NoticeTone.WARNING,
                        modifier = Modifier.testTag(GenresTags.REFRESH_FAILED),
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = onRefresh) { Text(stringResource(R.string.action_try_again)) }
                            TextButton(onClick = onDismissRefreshError) { Text(stringResource(R.string.action_close)) }
                        }
                    }
                }
            }
            when (state.status) {
                ListStatus.LOADING ->
                    item(key = "loading") { LoadingState(stringResource(R.string.admin_genres_loading)) }
                ListStatus.ERROR ->
                    item(key = "error") {
                        ErrorState(
                            title = stringResource(R.string.admin_genres_error),
                            message = state.error?.adminMessage().orEmpty(),
                            onRetry = onRetry,
                        )
                    }
                ListStatus.EMPTY ->
                    item(key = "empty") {
                        EmptyState(
                            title = stringResource(R.string.admin_genres_empty),
                            body = stringResource(R.string.admin_genres_empty_body),
                        )
                    }
                ListStatus.READY ->
                    items(state.items, key = { it.slug }) { genre ->
                        GenreRow(
                            genre = genre,
                            state = state,
                            onStartRename = { onStartRename(genre.slug) },
                            onRename = onRename,
                            onSaveRename = onSaveRename,
                            onCancelRename = onCancelRename,
                            onRetired = { onRetired(genre.slug, it) },
                            onDismissRowError = onDismissRowError,
                        )
                    }
            }
        }
    }
    state.confirmRetire?.let { genre ->
        AlertDialog(
            onDismissRequest = onDismissRetire,
            title = { Text(stringResource(R.string.admin_genre_retire_title, genre.name)) },
            text = {
                Text(pluralStringResource(R.plurals.admin_genre_retire_body, genre.novelCount, genre.novelCount))
            },
            confirmButton = {
                TextButton(onClick = onConfirmRetire, modifier = Modifier.testTag(GenresTags.CONFIRM_RETIRE)) {
                    Text(stringResource(R.string.admin_genre_retire), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = onDismissRetire) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
private fun doneText(done: GenreDone): String =
    when (done) {
        is GenreDone.Added -> stringResource(R.string.admin_genre_added, done.name)
        is GenreDone.Renamed -> stringResource(R.string.admin_genre_renamed, done.name)
        is GenreDone.Retired -> stringResource(R.string.admin_genre_retired_done, done.name)
        is GenreDone.Restored -> stringResource(R.string.admin_genre_restored_done, done.name)
    }

/** [slugField] picks the wording of a refusal: the slug, or the name. */
@Composable
private fun GenreFieldError.text(slugField: Boolean = false): String =
    when (this) {
        is GenreFieldError.Rule -> moderationProblemText(problem)
        is GenreFieldError.SlugTaken -> stringResource(R.string.admin_genre_slug_taken, slug)
        is GenreFieldError.Refused ->
            stringResource(if (slugField) R.string.admin_genre_slug_refused else R.string.admin_genre_name_refused)
    }

@Composable
private fun AddGenre(
    state: GenresState,
    onName: (String) -> Unit,
    onSlug: (String) -> Unit,
    onAdd: () -> Unit,
) {
    val form = state.form
    SectionCard(
        title = stringResource(R.string.admin_genre_add_title),
        subtitle = stringResource(R.string.admin_genre_add_subtitle),
    ) {
        val nameError = form.nameError?.text()
        val slugError = form.slugError?.text(slugField = true)
        OutlinedTextField(
            value = form.name,
            onValueChange = onName,
            label = { Text(stringResource(R.string.admin_genre_name)) },
            placeholder = { Text(stringResource(R.string.admin_genre_name_placeholder)) },
            singleLine = true,
            enabled = !state.adding,
            isError = nameError != null,
            supportingText = nameError?.let { { Text(it) } },
            modifier =
                Modifier
                    .fillMaxWidth()
                    .testTag(GenresTags.NAME)
                    .then(if (nameError != null) Modifier.semantics { error(nameError) } else Modifier),
        )
        OutlinedTextField(
            value = form.slug,
            onValueChange = onSlug,
            label = { Text(stringResource(R.string.admin_genre_slug)) },
            placeholder = { Text(stringResource(R.string.admin_genre_slug_placeholder)) },
            singleLine = true,
            enabled = !state.adding,
            isError = slugError != null,
            supportingText = { Text(slugError ?: stringResource(R.string.admin_genre_slug_hint)) },
            modifier =
                Modifier
                    .fillMaxWidth()
                    .testTag(GenresTags.SLUG)
                    .then(if (slugError != null) Modifier.semantics { error(slugError) } else Modifier),
        )
        form.formError?.let {
            Text(
                it.message(stringResource(R.string.admin_genre_add_failed)),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
            )
        }
        BusyButton(
            label = stringResource(R.string.admin_genre_add),
            busyLabel = stringResource(R.string.admin_saving),
            busy = state.adding,
            onClick = onAdd,
            // Genres are added to a loaded list only.
            enabled = state.status == ListStatus.READY || state.status == ListStatus.EMPTY,
            modifier = Modifier.testTag(GenresTags.ADD),
        )
    }
}

@Composable
private fun GenreRow(
    genre: ModerationGenreDto,
    state: GenresState,
    onStartRename: () -> Unit,
    onRename: (String) -> Unit,
    onSaveRename: () -> Unit,
    onCancelRename: () -> Unit,
    onRetired: (Boolean) -> Unit,
    onDismissRowError: () -> Unit,
) {
    val busy = genre.slug in state.busy
    val renaming = state.renaming?.takeIf { it.slug == genre.slug }
    Card(modifier = Modifier.fillMaxWidth().testTag(GenresTags.GENRE)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(genre.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        genre.slug,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (genre.retired) ToneBadge(stringResource(R.string.admin_genre_retired), BadgeTone.WARNING)
                if (busy) CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            }
            Text(
                pluralStringResource(R.plurals.admin_genre_used_by, genre.novelCount, genre.novelCount),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (renaming != null) {
                val renameError = renaming.error?.text()
                OutlinedTextField(
                    value = renaming.name,
                    onValueChange = onRename,
                    label = { Text(stringResource(R.string.admin_genre_new_name, genre.name)) },
                    singleLine = true,
                    enabled = !busy,
                    isError = renameError != null,
                    supportingText = renameError?.let { { Text(it) } },
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .testTag(GenresTags.RENAME_FIELD)
                            .then(if (renameError != null) Modifier.semantics { error(renameError) } else Modifier),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        onClick = onCancelRename,
                        enabled = !busy,
                    ) { Text(stringResource(R.string.action_cancel)) }
                    TextButton(
                        onClick = onSaveRename,
                        enabled = !busy,
                        modifier = Modifier.testTag(GenresTags.SAVE_RENAME),
                    ) { Text(stringResource(R.string.admin_genre_save)) }
                }
            } else {
                val renameLabel = stringResource(R.string.admin_genre_rename_for, genre.name)
                val retiredLabel = stringResource(R.string.admin_genre_retired_switch, genre.name)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = onStartRename,
                        enabled = !busy && state.renaming == null,
                        modifier = Modifier.testTag(GenresTags.RENAME).semantics { contentDescription = renameLabel },
                    ) { Text(stringResource(R.string.admin_genre_rename)) }
                    Row(
                        modifier =
                            Modifier
                                .weight(1f)
                                .testTag(GenresTags.retired(genre.slug))
                                .toggleable(
                                    value = genre.retired,
                                    enabled = !busy,
                                    role = Role.Switch,
                                    onValueChange = { onRetired(!genre.retired) },
                                ).semantics { contentDescription = retiredLabel },
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(stringResource(R.string.admin_genre_retired), style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = genre.retired, onCheckedChange = null, enabled = !busy)
                    }
                }
            }
            state.rowError?.takeIf { it.slug == genre.slug }?.let { rowError ->
                val text =
                    if (rowError.error == AdminError.NotFound) {
                        stringResource(R.string.admin_genre_gone)
                    } else {
                        rowError.error.message(stringResource(R.string.admin_change_failed))
                    }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier =
                            Modifier
                                .weight(1f)
                                .testTag(GenresTags.ROW_ERROR)
                                .semantics { liveRegion = LiveRegionMode.Assertive },
                    )
                    TextButton(onClick = onDismissRowError) { Text(stringResource(R.string.action_close)) }
                }
            }
        }
    }
}
