package org.akbo.albedo.novels.data.novels

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.akbo.albedo.novels.data.api.ApiClients
import org.akbo.albedo.novels.data.api.ApiFailure
import org.akbo.albedo.novels.data.api.ApiResult
import org.akbo.albedo.novels.data.api.ManuscriptsApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ManuscriptsRepositoryTest {
    private val server = MockWebServer()
    private lateinit var repository: ManuscriptsRepository

    @Before
    fun setUp() {
        server.start()
        val api =
            ApiClients.retrofit(server.url("/").toString(), ApiClients.httpClient()).create(ManuscriptsApi::class.java)
        repository = ManuscriptsRepository(api, session = null)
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
        if (body != null) {
            builder.body(body).addHeader("Content-Type", "application/json")
        }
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

    private fun sentJson(): JsonObject =
        ApiClients.json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject

    private val novelJson =
        """
        {"id":"n1","title":"The Lantern Road","status":"draft","synopsis":"","coverUrl":null,"coverImageUrl":null,
         "genres":["fantasy"],"tags":["quest"],"completionStatus":"ongoing","publishedChapterCount":0,
         "chapterCount":2,"draftChapterCount":2,"moderation":null}
        """.trimIndent()

    private fun chapterJson(
        id: String,
        order: Int,
        extra: String = "",
    ) = """{"chapterId":"$id","title":"Chapter $id","displayOrder":$order,"status":"draft",
           "hasUnpublishedChanges":false,"wordCount":12,"updatedAt":"2026-12-20T10:00:0${order}Z"$extra}"""

    @Test
    fun `novels sends the page and reads total, drafts and takedowns`() =
        runBlocking {
            val takenDown =
                novelJson.replace(
                    "\"moderation\":null",
                    "\"moderation\":{\"state\":\"taken_down\",\"reason\":\"Spam\",\"at\":\"2026-12-19T08:00:00Z\"}",
                )
            respond(200, """{"items":[$takenDown],"total":7,"limit":50,"offset":0}""")

            val page = success(repository.novels(offset = 0))

            val request = server.takeRequest()
            assertEquals("/manuscripts", request.url.encodedPath)
            assertEquals("50", request.url.queryParameter("limit"))
            assertEquals("0", request.url.queryParameter("offset"))
            assertEquals(7, page.total)
            assertTrue(page.items.single().isTakenDown)
            assertEquals(
                "Spam",
                page.items
                    .single()
                    .moderation
                    ?.reason,
            )
            assertFalse(page.items.single().isPublished)
        }

    @Test
    fun `only a 204 or an explicit empty items list is an empty list`() =
        runBlocking {
            respond(204)
            assertEquals(emptyList<ManuscriptDto>(), success(repository.novels(0)).items)
            respond(200, """{"items":[]}""")
            assertEquals(emptyList<ManuscriptChapterDto>(), success(repository.chapters("n1")))

            for (body in listOf("", "null", "[]", "{}", """{"items":null}""", "<html>Bad gateway</html>")) {
                respond(200, body)
                assertEquals("body '$body'", ApiFailure.Malformed, failure(repository.chapters("n1")))
            }
        }

    @Test
    fun `an object answer must be an object that decodes`() =
        runBlocking {
            respond(201, "")
            assertEquals(ApiFailure.Malformed, failure(repository.createChapter("n1")))
            respond(200, "[]")
            assertEquals(ApiFailure.Malformed, failure(repository.novel("n1")))
            // A chapter without its conflict token cannot be saved against later.
            respond(200, """{"chapterId":"c1","title":"One"}""")
            assertEquals(ApiFailure.Malformed, failure(repository.publish("n1", "c1")))
            // A draft without a body is not an empty draft.
            respond(200, chapterJson("c1", 1))
            assertEquals(ApiFailure.Malformed, failure(repository.chapter("n1", "c1")))
        }

    @Test
    fun `update sends null to clear fields and maps field errors and conflicts`() =
        runBlocking {
            respond(200, novelJson)
            val payload = JsonObject(mapOf("synopsis" to JsonNull, "title" to JsonPrimitive("New")))
            success(repository.update("n1", payload))
            val request = server.takeRequest()
            assertEquals("PATCH", request.method)
            assertEquals("/manuscripts/n1", request.url.encodedPath)
            val sent = ApiClients.json.parseToJsonElement(request.body!!.utf8()).jsonObject
            assertEquals(JsonNull, sent["synopsis"])
            assertEquals(JsonPrimitive("New"), sent["title"])

            respond(400, """{"error":"validation_error","message":"Unknown genre.","field":"genres"}""")
            assertEquals(ApiFailure.Http(400, "Unknown genre.", "genres"), failure(repository.update("n1", payload)))
            respond(409, """{"error":"conflict","message":"ISBN already used."}""")
            assertEquals(409, (failure(repository.update("n1", payload)) as ApiFailure.Http).status)
        }

    @Test
    fun `reorder sends every chapter id and reads the new order`() =
        runBlocking {
            respond(200, """{"items":[${chapterJson("b", 1)},${chapterJson("a", 2)}]}""")

            val chapters = success(repository.reorder("n1", listOf("b", "a")))

            server.takeRequest().let { request ->
                assertEquals("PUT", request.method)
                assertEquals("/manuscripts/n1/chapters/order", request.url.encodedPath)
                assertEquals("""{"chapterIds":["b","a"]}""", request.body!!.utf8())
            }
            assertEquals(listOf("b", "a"), chapters.map { it.chapterId })
        }

    @Test
    fun `save sends the whole body, the title and the base only when given`() =
        runBlocking {
            respond(200, chapterJson("c1", 1, ",\"body\":\"Text\",\"version\":2"))
            val draft = success(repository.saveChapter("n1", "c1", "Text", title = null, baseUpdatedAt = "t1"))
            assertEquals("Text", draft.body)
            assertEquals(
                mapOf("body" to "Text", "baseUpdatedAt" to "t1"),
                sentJson().mapValues {
                    (it.value as JsonPrimitive).content
                },
            )

            respond(200, chapterJson("c1", 1, ",\"body\":\"\",\"version\":2"))
            success(repository.saveChapter("n1", "c1", "", title = "Renamed", baseUpdatedAt = null))
            assertEquals(
                mapOf("body" to "", "title" to "Renamed"),
                sentJson().mapValues { (it.value as JsonPrimitive).content },
            )

            respond(409, """{"error":"conflict","message":"The chapter changed."}""")
            assertEquals(
                ApiFailure.Http(409, "The chapter changed."),
                failure(repository.saveChapter("n1", "c1", "x", title = null, baseUpdatedAt = "old")),
            )
        }

    @Test
    fun `deletes accept a 204 and report errors`() =
        runBlocking {
            respond(204)
            success(repository.deleteChapter("n1", "c1"))
            assertEquals("DELETE", server.takeRequest().method)
            respond(404, """{"error":"not_found","message":"Chapter not found."}""")
            assertEquals(404, (failure(repository.delete("n1")) as ApiFailure.Http).status)
        }

    @Test
    fun `a cover is uploaded as the raw body with its own type and progress`() =
        runBlocking {
            respond(200, novelJson.replace("\"coverImageUrl\":null", "\"coverImageUrl\":\"/covers/n1/abc.png\""))
            val bytes = ByteArray(40_000) { (it % 251).toByte() }
            val progress = mutableListOf<Float>()

            val novel = success(repository.uploadCover("n1", bytes, "image/png") { progress += it })

            val request = server.takeRequest()
            assertEquals("PUT", request.method)
            assertEquals("/manuscripts/n1/cover", request.url.encodedPath)
            assertEquals("image/png", request.headers["Content-Type"])
            assertEquals(bytes.toList(), request.body!!.toByteArray().toList())
            assertEquals(1f, progress.last())
            assertTrue(progress.size > 2)
            assertEquals("/covers/n1/abc.png", novel.coverImageUrl)

            respond(413, """{"error":"payload_too_large","message":"Too large.","field":"body"}""")
            assertEquals(413, (failure(repository.uploadCover("n1", bytes, "image/png")) as ApiFailure.Http).status)
        }

    @Test
    fun `the author's cover is bytes, or null without one`() =
        runBlocking {
            server.enqueue(
                MockResponse
                    .Builder()
                    .code(200)
                    .addHeader("Content-Type", "image/png")
                    .body(okio.Buffer().write(byteArrayOf(1, 2, 3)))
                    .build(),
            )
            assertEquals(listOf<Byte>(1, 2, 3), success(repository.ownerCover("n1"))?.toList())
            assertEquals("/manuscripts/n1/cover", server.takeRequest().url.encodedPath)
            respond(404, """{"error":"not_found","message":"No cover."}""")
            assertEquals(null, success(repository.ownerCover("n1")))
            respond(204)
            success(repository.removeCover("n1"))
        }
}
