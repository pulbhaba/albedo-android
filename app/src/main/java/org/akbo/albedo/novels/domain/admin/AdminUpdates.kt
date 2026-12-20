package org.akbo.albedo.novels.domain.admin

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import org.akbo.albedo.novels.data.admin.AdminUserDto
import org.akbo.albedo.novels.data.admin.ModeratedNovelDto

/**
 * Changes the service confirmed on a detail screen, for the lists of the Admin area: a list updates
 * the one row instead of reloading its first page, so loaded pages and the scroll position stay.
 * One instance lives as long as the Admin area.
 */
class AdminUpdates {
    private val mutableUsers = MutableSharedFlow<AdminUserDto>(extraBufferCapacity = BUFFER)
    val users: SharedFlow<AdminUserDto> = mutableUsers.asSharedFlow()

    fun userChanged(user: AdminUserDto) {
        mutableUsers.tryEmit(user)
    }

    private val mutableNovels = MutableSharedFlow<ModeratedNovelDto>(extraBufferCapacity = BUFFER)
    val novels: SharedFlow<ModeratedNovelDto> = mutableNovels.asSharedFlow()

    /** A list row carries no chapters, so they are left out. */
    fun novelChanged(novel: ModeratedNovelDto) {
        mutableNovels.tryEmit(novel.copy(chapters = null))
    }

    private companion object {
        const val BUFFER = 64
    }
}
