package org.akbo.albedo.novels.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.StateFlow
import org.akbo.albedo.novels.data.api.ApiResult
import org.akbo.albedo.novels.data.auth.SessionScope
import org.akbo.albedo.novels.data.novels.NovelsRepository
import org.akbo.albedo.novels.domain.novels.LibraryController
import org.akbo.albedo.novels.domain.novels.LibraryState

/**
 * The Library screen. Every library request carries the session the screen was opened in, so a
 * request still on its way after a sign-out is never sent with the next account's token.
 */
class LibraryViewModel(
    novels: NovelsRepository,
    sessionGeneration: Long?,
) : ViewModel() {
    // With no session there is nothing to send: a generation no token has makes every request fail.
    private val session = SessionScope(sessionGeneration ?: NO_SESSION)

    private val controller =
        LibraryController(
            scope = viewModelScope,
            fetch = { novels.library(session) },
            setInLibrary = { novelId, inLibrary -> novels.setInLibrary(novelId, inLibrary, session) },
            firstChapter = { novelId ->
                when (val result = novels.chapters(novelId)) {
                    is ApiResult.Success -> ApiResult.Success(result.value.firstOrNull()?.chapterId)
                    is ApiResult.Failure -> result
                }
            },
        )

    val state: StateFlow<LibraryState> = controller.state

    init {
        controller.load()
    }

    fun retry() = controller.load()

    /** Pull to refresh. */
    fun refresh() = controller.refresh(userRefresh = true)

    /** The screen is shown again: changes made on the novel page or another device appear. */
    fun onShown() = controller.refresh(userRefresh = false)

    fun onLeft() = controller.leave()

    fun remove(novelId: String) = controller.remove(novelId)

    fun undo() = controller.undo()

    fun dismissUndo() = controller.dismissUndo()

    fun dismissMessage() = controller.dismissMessage()

    fun dismissRefreshError() = controller.dismissRefreshError()

    fun startReading(novelId: String) = controller.startReading(novelId)

    fun navigationHandled() = controller.navigationHandled()

    private companion object {
        const val NO_SESSION = -1L
    }
}
