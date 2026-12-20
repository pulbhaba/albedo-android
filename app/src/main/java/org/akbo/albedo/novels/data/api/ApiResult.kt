package org.akbo.albedo.novels.data.api

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import retrofit2.HttpException
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

/** Why a call failed, in the terms screens need. */
sealed interface ApiFailure {
    /** The service could not be reached. */
    data object Network : ApiFailure

    /**
     * The service answered with an error status; [message] is its explanation, possibly empty, and
     * [field] the request field a novels `400 validation_error` names.
     */
    data class Http(
        val status: Int,
        val message: String,
        val field: String? = null,
    ) : ApiFailure

    /**
     * The service answered with a body the app cannot read, or the request could not be built
     * (for example a path segment Retrofit refuses).
     */
    data object Malformed : ApiFailure
}

sealed interface ApiResult<out T> {
    data class Success<T>(
        val value: T,
    ) : ApiResult<T>

    data class Failure(
        val failure: ApiFailure,
    ) : ApiResult<Nothing>
}

/**
 * Runs a Retrofit call and maps its failures, so no call can crash a screen; coroutine
 * cancellation still propagates.
 */
suspend fun <T> apiCall(block: suspend () -> T): ApiResult<T> =
    try {
        ApiResult.Success(block())
    } catch (error: HttpException) {
        val body = error.response()?.errorBody()?.use { runCatching { it.string() }.getOrNull() }
        val failure = ApiFailure.Http(error.code(), ErrorMessages.fromBody(body), ErrorMessages.fieldFromBody(body))
        ApiResult.Failure(failure)
    } catch (_: IOException) {
        ApiResult.Failure(ApiFailure.Network)
    } catch (_: SerializationException) {
        ApiResult.Failure(ApiFailure.Malformed)
    } catch (error: RuntimeException) {
        // CancellationException is a RuntimeException too and must keep cancelling.
        if (error is CancellationException) throw error
        ApiResult.Failure(ApiFailure.Malformed)
    }

/** Throws [HttpException] for an error [retrofit2.Response] so [apiCall] maps it. */
fun <T> retrofit2.Response<T>.successOrThrow(): retrofit2.Response<T> =
    if (isSuccessful) this else throw HttpException(this)

object ErrorMessages {
    private const val MAX_TEXT_LENGTH = 300

    /**
     * The human-readable message of an error body. Auth answers `{"message", "statusCode",
     * "data": {"error"}}`, novels `{"error", "message"}`, the rate limiter `{"error"}`; some
     * errors are plain text. HTML error pages and other unreadable bodies give an empty string.
     */
    fun fromBody(body: String?): String {
        val text = body?.trim().orEmpty()
        if (text.isEmpty()) {
            return ""
        }
        val json = runCatching { ApiClients.json.parseToJsonElement(text) }.getOrNull()
        if (json is JsonObject) {
            return json.string("message")
                ?: (json["data"] as? JsonObject)?.string("error")
                ?: json.string("error")
                ?: ""
        }
        if (json is JsonPrimitive && json.isString) {
            return json.content.trim()
        }
        return if (json == null && !text.startsWith("<") && text.length <= MAX_TEXT_LENGTH) text else ""
    }

    /** The `field` of a novels `400 validation_error` body, or null. */
    fun fieldFromBody(body: String?): String? {
        val text = body?.trim().orEmpty()
        if (!text.startsWith("{")) {
            return null
        }
        val json = runCatching { ApiClients.json.parseToJsonElement(text) }.getOrNull() as? JsonObject
        return json?.string("field")
    }

    private fun JsonObject.string(name: String): String? =
        (this[name] as? JsonPrimitive)
            ?.takeIf { it.isString }
            ?.contentOrNull
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
}
