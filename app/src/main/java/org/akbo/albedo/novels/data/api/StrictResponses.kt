package org.akbo.albedo.novels.data.api

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import retrofit2.Response

/**
 * Strict readers for raw response bodies, used inside [apiCall] so every throw maps to an
 * [ApiFailure]. Error statuses throw [retrofit2.HttpException]. A list is empty only for a `204`
 * or an explicit empty list; an empty `200`, `null`, HTML or another shape throws
 * [SerializationException], so a broken answer is never an empty list or a write that looks done.
 */
object StrictResponses {
    private const val NO_CONTENT = 204
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

    /** The text of a list answer: null for a `204`; any other success must have a body. */
    fun listText(response: Response<ResponseBody>): String? {
        val success = response.successOrThrow()
        val text = success.body()?.use { it.string() }
        if (success.code() == NO_CONTENT) {
            return null
        }
        if (text.isNullOrBlank()) {
            throw SerializationException("Empty response body")
        }
        return text
    }

    /** An object answer: it must be a JSON object that decodes; a `204` or a blank body throws. */
    fun <T> decode(
        response: Response<ResponseBody>,
        serializer: KSerializer<T>,
        json: Json = ApiClients.json,
    ): T = json.decodeFromJsonElement(serializer, objectBody(response, json))

    /** The JSON object of an answer; a `204`, a blank body or another JSON shape throws. */
    fun objectBody(
        response: Response<ResponseBody>,
        json: Json = ApiClients.json,
    ): JsonObject {
        val text = response.successOrThrow().body()?.use { it.string() }
        if (text.isNullOrBlank()) {
            throw SerializationException("Empty response body")
        }
        return json.parseToJsonElement(text) as? JsonObject ?: throw SerializationException("Expected an object")
    }

    /** A JSON array answer (`[...]`): `204` is empty; anything but an array throws. */
    fun <T> array(
        response: Response<ResponseBody>,
        serializer: KSerializer<T>,
        json: Json = ApiClients.json,
    ): List<T> {
        val text = listText(response) ?: return emptyList()
        val items = json.parseToJsonElement(text) as? JsonArray ?: throw SerializationException("Expected an array")
        return json.decodeFromJsonElement(ListSerializer(serializer), items)
    }

    /** A write without a body: any success status; the body, if any, is ignored. */
    fun done(response: Response<ResponseBody>) {
        response.successOrThrow().body()?.close()
    }

    fun JsonObject.asBody(json: Json = ApiClients.json): RequestBody =
        json.encodeToString(JsonObject.serializer(), this).toRequestBody(JSON_MEDIA_TYPE)
}
