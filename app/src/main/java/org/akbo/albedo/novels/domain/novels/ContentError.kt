package org.akbo.albedo.novels.domain.novels

import org.akbo.albedo.novels.data.api.ApiFailure

/** Why reader content could not be shown, in the terms the screens need. */
sealed interface ContentError {
    /** `404`: the novel or chapter does not exist or is not published. */
    data object NotFound : ContentError

    /** `403`: the account lacks the reader role (for example after it was revoked). */
    data object Forbidden : ContentError

    /** The service could not be reached. */
    data object Unreachable : ContentError

    /** The service answered with something the app cannot read. */
    data object Malformed : ContentError

    /** Another error status; [message] is the service's explanation, possibly empty. */
    data class Server(
        val status: Int,
        val message: String,
    ) : ContentError

    companion object {
        private const val FORBIDDEN = 403
        private const val NOT_FOUND = 404

        fun of(failure: ApiFailure): ContentError =
            when (failure) {
                ApiFailure.Network -> Unreachable
                ApiFailure.Malformed -> Malformed
                is ApiFailure.Http ->
                    when (failure.status) {
                        NOT_FOUND -> NotFound
                        FORBIDDEN -> Forbidden
                        else -> Server(failure.status, failure.message)
                    }
            }
    }
}
