package org.akbo.albedo.novels.data.novels

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.akbo.albedo.novels.data.api.ApiResult

/** The genre list, loaded once per session and shared by the catalog and novel pages; failures are retried. */
class GenreCache(
    private val load: suspend () -> ApiResult<List<GenreDto>>,
) {
    private val mutex = Mutex()
    private var genres: List<GenreDto>? = null

    suspend fun get(): ApiResult<List<GenreDto>> =
        mutex.withLock {
            genres?.let { return@withLock ApiResult.Success(it) }
            load().also { if (it is ApiResult.Success) genres = it.value }
        }
}
