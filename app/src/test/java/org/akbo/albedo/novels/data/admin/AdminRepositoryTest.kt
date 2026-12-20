package org.akbo.albedo.novels.data.admin

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.akbo.albedo.novels.data.api.AdminApi
import org.akbo.albedo.novels.data.api.ApiClients
import org.akbo.albedo.novels.data.api.ApiFailure
import org.akbo.albedo.novels.data.api.ApiResult
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AdminRepositoryTest {
    private val server = MockWebServer()
    private lateinit var repository: AdminRepository

    @Before
    fun setUp() {
        server.start()
        val api = ApiClients.retrofit(server.url("/").toString(), ApiClients.httpClient()).create(AdminApi::class.java)
        repository = AdminRepository(api, session = null)
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun respond(
        code: Int,
        body: String? = null,
    ) {
        val builder = MockResponse.Builder().code(code)
        if (body != null) builder.body(body).addHeader("Content-Type", "application/json")
        server.enqueue(builder.build())
    }

    private fun <T> success(result: ApiResult<T>): T {
        assertTrue("expected success, got $result", result is ApiResult.Success)
        return (result as ApiResult.Success).value
    }

    private fun failure(result: ApiResult<*>): ApiFailure {
        assertTrue("expected failure, got $result", result is ApiResult.Failure)
        return (result as ApiResult.Failure).failure
    }

    private val alice =
        """{"id":1,"username":"alice","displayName":"Alice","emailAddress":"a@example.com",""" +
            """"roles":["ROLE_ADMIN","ROLE_USER"],"enabled":true,"locked":false,"createdTime":"2026-12-20T10:15:30.123456"}"""

    @Test
    fun `users sends the filters and reads the page with its total`() =
        runBlocking {
            respond(200, """{"items":[$alice],"total":41,"page":2,"size":20}""")
            val page =
                success(repository.users(UserFilters(query = "  ali ", role = "ROLE_ADMIN", enabled = false), page = 2))
            val url = server.takeRequest().url
            assertEquals("/admin/users", url.encodedPath)
            assertEquals("ali", url.queryParameter("query"))
            assertEquals("ROLE_ADMIN", url.queryParameter("role"))
            assertEquals("false", url.queryParameter("enabled"))
            assertEquals("2", url.queryParameter("page"))
            assertEquals("20", url.queryParameter("size"))
            assertEquals(41, page.total)
            assertEquals("alice", page.items.single().username)
            assertEquals("Alice", page.items.single().name)
        }

    @Test
    fun `users leaves out empty filters`() =
        runBlocking {
            respond(200, """{"items":[],"total":0,"page":0,"size":20}""")
            success(repository.users(UserFilters(query = "   "), page = 0))
            val url = server.takeRequest().url
            assertEquals(null, url.queryParameter("query"))
            assertEquals(null, url.queryParameter("role"))
            assertEquals(null, url.queryParameter("enabled"))
        }

    @Test
    fun `only a 204 or an explicit empty page is empty`() =
        runBlocking {
            respond(204)
            assertTrue(success(repository.users(UserFilters(), 0)).items.isEmpty())
            respond(200, """{"items":[],"total":0}""")
            assertTrue(success(repository.users(UserFilters(), 0)).items.isEmpty())
            for (body in listOf("", "null", "[]", "{}", """{"items":null}""", "<html></html>")) {
                respond(200, body)
                assertEquals(body, ApiFailure.Malformed, failure(repository.users(UserFilters(), 0)))
            }
        }

    @Test
    fun `a user without enabled or roles is malformed`() =
        runBlocking {
            respond(200, """{"username":"bob","roles":[]}""")
            assertEquals(ApiFailure.Malformed, failure(repository.user("bob")))
            respond(200, "")
            assertEquals(ApiFailure.Malformed, failure(repository.user("bob")))
        }

    @Test
    fun `role changes use PUT and DELETE and answer the user`() =
        runBlocking {
            respond(200, alice)
            assertTrue(ROLE in success(repository.setRole("alice", ROLE, granted = true)).roles)
            val grant = server.takeRequest()
            assertEquals("PUT", grant.method)
            assertEquals("/admin/users/alice/roles/ROLE_ADMIN", grant.url.encodedPath)

            respond(200, alice.replace("\"ROLE_ADMIN\",", ""))
            assertFalse(ROLE in success(repository.setRole("alice", ROLE, granted = false)).roles)
            assertEquals("DELETE", server.takeRequest().method)
        }

    @Test
    fun `the last-admin 409 keeps the service message`() =
        runBlocking {
            respond(
                409,
                """{"message":"The last enabled administrator cannot lose ROLE_ADMIN.","statusCode":409,""" +
                    """"data":{"error":"409 The last enabled administrator cannot lose ROLE_ADMIN."}}""",
            )
            val failure = failure(repository.setRole("alice", ROLE, granted = false)) as ApiFailure.Http
            assertEquals(409, failure.status)
            assertEquals("The last enabled administrator cannot lose ROLE_ADMIN.", failure.message)
        }

    @Test
    fun `enabled is sent as a JSON boolean`() =
        runBlocking {
            respond(200, alice.replace("\"enabled\":true", "\"enabled\":false"))
            assertFalse(success(repository.setEnabled("alice", enabled = false)).enabled)
            val request = server.takeRequest()
            assertEquals("PUT", request.method)
            assertEquals("/admin/users/alice/enabled", request.url.encodedPath)
            val body = ApiClients.json.parseToJsonElement(request.body!!.utf8()).jsonObject
            assertEquals(JsonPrimitive(false), body["enabled"])
        }

    @Test
    fun `a 204 or an empty answer to a change is never treated as done`() =
        runBlocking {
            respond(204)
            assertEquals(ApiFailure.Malformed, failure(repository.setEnabled("alice", enabled = true)))
            respond(200, "")
            assertEquals(ApiFailure.Malformed, failure(repository.setRole("alice", ROLE, granted = true)))
        }

    @Test
    fun `writer requests are a strict array filtered by status`() =
        runBlocking {
            respond(
                200,
                """[{"id":7,"username":"bob","firstName":"Bob","requestedRole":"ROLE_EDITOR",""" +
                    """"evidence":"I write","status":"PENDING"}]""",
            )
            val requests = success(repository.writerRequests("PENDING"))
            assertEquals("PENDING", server.takeRequest().url.queryParameter("status"))
            assertEquals("7", requests.single().id)
            assertEquals("Bob", requests.single().name)

            respond(204)
            assertTrue(success(repository.writerRequests("PENDING")).isEmpty())
            respond(200, "[]")
            assertTrue(success(repository.writerRequests("PENDING")).isEmpty())
            for (body in listOf("", "null", "{}", """{"items":[]}""", "<html></html>")) {
                respond(200, body)
                assertEquals(body, ApiFailure.Malformed, failure(repository.writerRequests("PENDING")))
            }
        }

    @Test
    fun `resolving sends the trimmed reason or none`() =
        runBlocking {
            val approved = """{"id":7,"username":"bob","status":"APPROVED","resolutionReason":"Welcome"}"""
            respond(200, approved)
            assertEquals("APPROVED", success(repository.resolve("7", approve = true, reason = "  Welcome ")).status)
            val approve = server.takeRequest()
            assertEquals("/admin/promotions/7/approve", approve.url.encodedPath)
            assertEquals(
                JsonPrimitive("Welcome"),
                ApiClients.json.parseToJsonElement(approve.body!!.utf8()).jsonObject["reason"],
            )

            respond(200, approved.replace("APPROVED", "REJECTED"))
            success(repository.resolve("7", approve = false, reason = "   "))
            val reject = server.takeRequest()
            assertEquals("/admin/promotions/7/reject", reject.url.encodedPath)
            assertEquals("{}", reject.body!!.utf8())
        }

    private companion object {
        const val ROLE = "ROLE_ADMIN"
    }
}
