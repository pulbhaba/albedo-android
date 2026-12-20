package org.akbo.albedo.novels.data.admin

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.akbo.albedo.novels.data.api.ApiClients
import org.akbo.albedo.novels.data.api.ApiFailure
import org.akbo.albedo.novels.data.api.ApiResult
import org.akbo.albedo.novels.data.api.ModerationApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ModerationRepositoryTest {
    private val server = MockWebServer()
    private lateinit var repository: ModerationRepository

    @Before
    fun setUp() {
        server.start()
        val api =
            ApiClients.retrofit(server.url("/").toString(), ApiClients.httpClient()).create(ModerationApi::class.java)
        repository = ModerationRepository(api, session = null)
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

    private fun novel(extra: String = "") =
        """{"id":"n1","title":"Moon","authorId":"u1","authorName":"Kasun","status":"published",""" +
            """"publishedChapterCount":2,"favoriteCount":5,""" +
            """"moderation":{"state":"taken_down","reason":"Copied","at":"2026-12-20T10:00:00Z","by":"admin"}$extra}"""

    @Test
    fun `novels sends q, state, limit and offset and reads the total`() =
        runBlocking {
            respond(200, """{"items":[${novel()}],"total":21,"limit":20,"offset":20}""")
            val page = success(repository.novels(NovelFilters(query = " moon ", state = "taken_down"), page = 1))
            val url = server.takeRequest().url
            assertEquals("/moderation/novels", url.encodedPath)
            assertEquals("moon", url.queryParameter("q"))
            assertEquals("taken_down", url.queryParameter("state"))
            assertEquals("20", url.queryParameter("limit"))
            assertEquals("20", url.queryParameter("offset"))
            assertEquals(21, page.total)
            val item = page.items.single()
            assertTrue(item.isTakenDown)
            assertEquals("admin", item.moderation.by)
        }

    @Test
    fun `only a 204 or an explicit empty page is empty`() =
        runBlocking {
            respond(204)
            assertTrue(success(repository.novels(NovelFilters(), 0)).items.isEmpty())
            respond(200, """{"items":[],"total":0,"limit":20,"offset":0}""")
            assertTrue(success(repository.novels(NovelFilters(), 0)).items.isEmpty())
            for (body in listOf("", "null", "[]", "{}", """{"items":null}""", "<html></html>")) {
                respond(200, body)
                assertEquals(body, ApiFailure.Malformed, failure(repository.novels(NovelFilters(), 0)))
            }
        }

    @Test
    fun `a novel without moderation, or a detail without chapters, is malformed`() =
        runBlocking {
            respond(200, """{"items":[{"id":"n1","title":"Moon"}],"total":1}""")
            assertEquals(ApiFailure.Malformed, failure(repository.novels(NovelFilters(), 0)))
            respond(200, novel())
            assertEquals(ApiFailure.Malformed, failure(repository.novel("n1")))
            respond(200, novel(""","chapters":[{"number":1,"chapterId":"c1","title":"One"}]"""))
            assertEquals("c1", success(repository.novel("n1")).chapters!!.single().chapterId)
        }

    @Test
    fun `takedown sends the trimmed reason and restore sends nothing`() =
        runBlocking {
            respond(200, novel())
            success(repository.takedown("n1", "  Copied \n"))
            val takedown = server.takeRequest()
            assertEquals("POST", takedown.method)
            assertEquals("/moderation/novels/n1/takedown", takedown.url.encodedPath)
            assertEquals(
                JsonPrimitive("Copied"),
                ApiClients.json.parseToJsonElement(takedown.body!!.utf8()).jsonObject["reason"],
            )

            respond(200, novel().replace("taken_down", "published"))
            success(repository.restore("n1"))
            assertEquals("/moderation/novels/n1/restore", server.takeRequest().url.encodedPath)
        }

    @Test
    fun `a 400 on the reason keeps its field and message`() =
        runBlocking {
            respond(400, """{"error":"validation_error","message":"Reason is required.","field":"reason"}""")
            assertEquals(
                ApiFailure.Http(400, "Reason is required.", field = "reason"),
                failure(repository.takedown("n1", "x")),
            )
        }

    @Test
    fun `an empty answer to an action is never treated as done`() =
        runBlocking {
            respond(204)
            assertEquals(ApiFailure.Malformed, failure(repository.restore("n1")))
            respond(200, "")
            assertEquals(ApiFailure.Malformed, failure(repository.takedown("n1", "x")))
        }

    @Test
    fun `genres are read strictly and changes send only their fields`() =
        runBlocking {
            respond(200, """{"items":[{"slug":"fantasy","name":"Fantasy","retired":true,"novelCount":3}]}""")
            val genre = success(repository.genres()).single()
            assertTrue(genre.retired)
            assertEquals(3, genre.novelCount)
            respond(200, """{"items":[]}""")
            assertTrue(success(repository.genres()).isEmpty())
            for (body in listOf("", "[]", "{}", """{"items":[{"slug":"x"}]}""")) {
                respond(200, body)
                assertEquals(body, ApiFailure.Malformed, failure(repository.genres()))
            }
            server.takeRequest()
            repeat(5) { server.takeRequest() }

            respond(201, """{"slug":"poetry","name":"Poetry","retired":false,"novelCount":0}""")
            success(repository.createGenre("poetry", "Poetry"))
            val create = ApiClients.json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject
            assertEquals(JsonPrimitive("poetry"), create["slug"])
            assertEquals(JsonPrimitive("Poetry"), create["name"])

            respond(200, """{"slug":"poetry","name":"Poetry","retired":true,"novelCount":0}""")
            success(repository.updateGenre("poetry", retired = true))
            val patch = server.takeRequest()
            assertEquals("PATCH", patch.method)
            assertEquals("/moderation/genres/poetry", patch.url.encodedPath)
            assertEquals("""{"retired":true}""", patch.body!!.utf8())
        }

    @Test
    fun `an existing slug answers 409`() =
        runBlocking {
            respond(409, """{"error":"conflict","message":"Genre already exists."}""")
            assertEquals(409, (failure(repository.createGenre("fantasy", "Fantasy")) as ApiFailure.Http).status)
        }
}
