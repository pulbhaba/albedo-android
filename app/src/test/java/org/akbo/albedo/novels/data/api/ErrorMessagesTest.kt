package org.akbo.albedo.novels.data.api

import kotlinx.coroutines.runBlocking
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException

class ErrorMessagesTest {
    @Test
    fun `reads the auth service message`() {
        assertEquals(
            "This username is not available.",
            ErrorMessages.fromBody(
                """{"message":"This username is not available.","statusCode":409,"data":{"error":"409 CONFLICT"}}""",
            ),
        )
    }

    @Test
    fun `falls back to the nested and top-level error`() {
        assertEquals("409 CONFLICT", ErrorMessages.fromBody("""{"message":" ","data":{"error":"409 CONFLICT"}}"""))
        assertEquals("Too many requests", ErrorMessages.fromBody("""{"error":"Too many requests"}"""))
    }

    @Test
    fun `keeps short plain text and drops HTML and empty bodies`() {
        assertEquals("Bad request", ErrorMessages.fromBody("Bad request"))
        assertEquals("", ErrorMessages.fromBody("<html><body>502</body></html>"))
        assertEquals("", ErrorMessages.fromBody(""))
        assertEquals("", ErrorMessages.fromBody(null))
        assertEquals("", ErrorMessages.fromBody("[]"))
    }

    @Test
    fun `apiCall maps HTTP, network and malformed failures`() =
        runBlocking {
            val http =
                apiCall<Unit> {
                    throw HttpException(Response.error<Unit>(429, """{"error":"Too many requests"}""".toResponseBody()))
                }
            val network = apiCall<Unit> { throw IOException("offline") }
            val malformed = apiCall { ApiClients.json.decodeFromString(HealthResponse.serializer(), "<html>") }
            val unbuildable =
                apiCall<Unit> { throw IllegalArgumentException("@Path parameters shouldn't perform path traversal") }

            assertEquals(ApiResult.Failure(ApiFailure.Http(429, "Too many requests")), http)
            assertEquals(ApiResult.Failure(ApiFailure.Network), network)
            assertEquals(ApiResult.Failure(ApiFailure.Malformed), malformed)
            assertEquals(ApiResult.Failure(ApiFailure.Malformed), unbuildable)
        }

    @Test(expected = kotlinx.coroutines.CancellationException::class)
    fun `apiCall lets cancellation through`() {
        runBlocking { apiCall<Unit> { throw kotlinx.coroutines.CancellationException("stop") } }
    }
}
