package org.akbo.albedo.novels.data.novels

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.akbo.albedo.novels.data.api.ApiClients
import org.akbo.albedo.novels.data.api.ApiFailure
import org.akbo.albedo.novels.data.api.ApiResult
import org.akbo.albedo.novels.data.api.NovelsApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class NovelsRepositoryTest {
    private val server = MockWebServer()
    private lateinit var repository: NovelsRepository

    @Before
    fun setUp() {
        server.start()
        val api = ApiClients.retrofit(server.url("/").toString(), ApiClients.httpClient()).create(NovelsApi::class.java)
        repository = NovelsRepository(api)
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

    private val novelJson =
        """
        {"id":"n1","title":"The Lantern Road","authorId":"u1","authorName":"Nimali P.","status":"published",
         "synopsis":"A road.\nA lantern.","coverUrl":null,"coverImageUrl":"/covers/n1/abc.webp",
         "genres":["fantasy"],"tags":["quest"],"completionStatus":"ongoing","publishedChapterCount":3,
         "latestChapterPublishedAt":"2026-12-18T10:00:00Z","favoriteCount":4,"extra":"ignored"}
        """.trimIndent()

    @Test
    fun `catalog sends the query and reads the page`() =
        runBlocking {
            respond(200, """{"items":[$novelJson],"total":41,"limit":20,"offset":0}""")

            val page = success(repository.catalog(mapOf("q" to "lantern road", "sort" to "updated", "offset" to "0")))

            val request = server.takeRequest()
            assertEquals("/novels", request.url.encodedPath)
            assertEquals("lantern road", request.url.queryParameter("q"))
            assertEquals("updated", request.url.queryParameter("sort"))
            assertEquals(41, page.total)
            assertEquals("The Lantern Road", page.items.single().title)
            assertEquals(CompletionStatus.ONGOING, page.items.single().completion)
        }

    @Test
    fun `catalog counts the items when total is missing or not a count`() =
        runBlocking {
            respond(200, """{"items":[$novelJson],"total":"many"}""")

            assertEquals(1, success(repository.catalog(emptyMap())).total)
        }

    @Test
    fun `numeric IDs read as text`() =
        runBlocking {
            respond(200, """{"items":[{"id":42,"title":"Numbers"}],"total":1}""")

            assertEquals("42", success(repository.catalog(emptyMap())).items.single().id)
        }

    @Test
    fun `a 204 or an explicit empty page is an empty list`() =
        runBlocking {
            respond(204)
            respond(200, """{"items":[]}""")
            respond(204)

            assertTrue(success(repository.catalog(emptyMap())).items.isEmpty())
            assertTrue(success(repository.genres()).isEmpty())
            assertTrue(success(repository.chapters("n1")).isEmpty())
        }

    @Test
    fun `an empty 200 or null body is malformed, never empty`() =
        runBlocking {
            respond(200, "")
            respond(200, "  ")
            respond(200, "null")

            assertEquals(ApiResult.Failure(ApiFailure.Malformed), repository.catalog(emptyMap()))
            assertEquals(ApiResult.Failure(ApiFailure.Malformed), repository.genres())
            assertEquals(ApiResult.Failure(ApiFailure.Malformed), repository.chapters("n1"))
        }

    @Test
    fun `a list body without an items array is malformed, never empty`() =
        runBlocking {
            respond(200, """{"novels":[]}""")
            // The reader endpoints answer pages, so a bare array is another shape.
            respond(200, "[]")
            respond(200, "<html>proxy error</html>")
            respond(200, """{"items":{}}""")
            respond(200, """{"items":[{"title":"No id"}]}""")

            repeat(2) { assertEquals(ApiResult.Failure(ApiFailure.Malformed), repository.catalog(emptyMap())) }
            assertEquals(ApiResult.Failure(ApiFailure.Malformed), repository.genres())
            assertEquals(ApiResult.Failure(ApiFailure.Malformed), repository.chapters("n1"))
            assertEquals(ApiResult.Failure(ApiFailure.Malformed), repository.catalog(emptyMap()))
        }

    @Test
    fun `a 400 keeps the field it names`() =
        runBlocking {
            respond(400, """{"error":"validation_error","message":"Unknown genre","field":"genre"}""")

            val failure = (repository.catalog(mapOf("genre" to "gone")) as ApiResult.Failure).failure

            assertEquals(ApiFailure.Http(400, "Unknown genre", "genre"), failure)
        }

    @Test
    fun `the novel carries library membership and progress`() =
        runBlocking {
            val detail =
                novelJson.dropLast(1) +
                    ""","inLibrary":true,"progress":{"novelId":"n1","chapterId":"c2","chapterNumber":2,""" +
                    """"position":0.4,"updatedAt":"2026-12-19T08:00:00Z"}}"""
            respond(200, detail)

            val novel = success(repository.novel("n1"))

            assertEquals("/novels/n1", server.takeRequest().url.encodedPath)
            assertTrue(novel.inLibrary)
            assertEquals(ReadingProgressDto("c2", 2, 0.4, "2026-12-19T08:00:00Z"), novel.progress)
        }

    @Test
    fun `path segments are encoded`() =
        runBlocking {
            respond(404, """{"error":"not_found","message":"Novel not found"}""")

            val result = repository.novel("a/b c")

            assertEquals("/novels/a%2Fb%20c", server.takeRequest().url.encodedPath)
            assertEquals(ApiResult.Failure(ApiFailure.Http(404, "Novel not found")), result)
        }

    @Test
    fun `chapters and chapter content`() =
        runBlocking {
            respond(
                200,
                """{"items":[{"chapterId":"c1","title":"Departure","number":1,"publishedAt":"2026-12-01T00:00:00Z",""" +
                    """"lastPublishedAt":"2026-12-01T00:00:00Z","wordCount":1200,"status":"published"}]}""",
            )
            respond(
                200,
                """{"novelTitle":"The Lantern Road","chapterId":"c1","title":"Departure","number":1,""" +
                    """"totalPublishedChapters":3,"previousChapterId":null,"nextChapterId":"c2","body":"One.\n\nTwo."}""",
            )

            val chapters = success(repository.chapters("n1"))
            val content = success(repository.chapter("n1", "c1"))

            assertEquals(listOf("c1"), chapters.map { it.chapterId })
            assertEquals(
                "/novels/n1/chapters/c1",
                server
                    .run {
                        takeRequest()
                        takeRequest()
                    }.url.encodedPath,
            )
            assertEquals("c2", content.nextChapterId)
            assertNull(content.previousChapterId)
        }

    @Test
    fun `a chapter answer without a body is malformed`() =
        runBlocking {
            respond(200, "")

            assertEquals(ApiResult.Failure(ApiFailure.Malformed), repository.chapter("n1", "c1"))
        }

    @Test
    fun `progress 204 and 404 mean no progress`() =
        runBlocking {
            respond(204)
            respond(404, """{"error":"not_found","message":"No progress"}""")

            assertNull(success(repository.progress("n1")))
            assertNull(success(repository.progress("n1")))
        }

    @Test
    fun `progress 200 is read, and a blank or unreadable body is an error`() =
        runBlocking {
            respond(200, """{"novelId":"n1","chapterId":"c3","chapterNumber":3,"position":null,"updatedAt":"x"}""")
            respond(200, """{"novelId":"n1"}""")
            respond(200, "")
            respond(200, "null")
            respond(500, """{"error":"internal","message":"Boom"}""")

            assertEquals(ReadingProgressDto("c3", 3, null, "x"), success(repository.progress("n1")))
            repeat(3) { assertEquals(ApiResult.Failure(ApiFailure.Malformed), repository.progress("n1")) }
            assertEquals(ApiResult.Failure(ApiFailure.Http(500, "Boom")), repository.progress("n1"))
        }

    @Test
    fun `saving progress sends the chapter and position`() =
        runBlocking {
            respond(200, """{"novelId":"n1","chapterId":"c2","chapterNumber":2,"position":0.25}""")
            respond(200, """{"novelId":"n1","chapterId":"c2","chapterNumber":2,"position":null}""")

            success(repository.saveProgress("n1", "c2", 0.25))
            success(repository.saveProgress("n1", "c2", null))

            val first = server.takeRequest()
            assertEquals("PUT", first.method)
            assertEquals("/novels/n1/progress", first.url.encodedPath)
            assertEquals("""{"chapterId":"c2","position":0.25}""", first.body?.utf8())
            assertFalse(
                server
                    .takeRequest()
                    .body!!
                    .utf8()
                    .contains("0.25"),
            )
        }

    @Test
    fun `library toggle uses PUT and DELETE`() =
        runBlocking {
            respond(200, "{}")
            respond(204)
            respond(503, "")

            success(repository.setInLibrary("n1", true))
            success(repository.setInLibrary("n1", false))
            val failed = repository.setInLibrary("n1", true)

            val add = server.takeRequest()
            val remove = server.takeRequest()
            assertEquals("PUT /library/n1/favorite", "${add.method} ${add.url.encodedPath}")
            assertEquals("DELETE /library/n1/favorite", "${remove.method} ${remove.url.encodedPath}")
            assertEquals(ApiResult.Failure(ApiFailure.Http(503, "")), failed)
        }

    @Test
    fun `library items read with and without progress`() =
        runBlocking {
            respond(
                200,
                """
                {"items":[
                  {"novel":$novelJson,"favoritedAt":"2026-12-01T09:00:00Z",
                   "progress":{"novelId":"n1","chapterId":"c2","chapterNumber":2,"position":0.5,"updatedAt":"2026-12-10T08:00:00Z"},
                   "latestChapter":{"chapterId":"c3","number":3,"title":"The Ferry","publishedAt":"2026-12-18T10:00:00Z"},
                   "unreadChapterCount":1},
                  {"novel":{"id":7,"title":"Quiet Harbour","publishedChapterCount":0},"progress":null,
                   "latestChapter":null,"unreadChapterCount":0}
                ]}
                """.trimIndent(),
            )

            val items = success(repository.library())

            assertEquals("GET /library", server.takeRequest().let { "${it.method} ${it.url.encodedPath}" })
            val reading = items[0]
            assertEquals("n1", reading.novel.id)
            assertEquals("c2", reading.progress!!.chapterId)
            assertEquals(2, reading.progress!!.chapterNumber)
            assertEquals(LatestChapterDto("c3", 3, "The Ferry", "2026-12-18T10:00:00Z"), reading.latestChapter)
            assertEquals(1, reading.unreadChapterCount)
            val unstarted = items[1]
            assertEquals("7", unstarted.novel.id)
            assertNull(unstarted.progress)
            assertNull(unstarted.latestChapter)
        }

    @Test
    fun `an empty library is only a 204 or an explicit empty list`() =
        runBlocking {
            respond(204)
            respond(200, """{"items":[]}""")
            respond(200, "")
            respond(200, "null")
            respond(200, """{"novels":[]}""")
            respond(200, """{"items":[{"progress":null}]}""")

            assertEquals(emptyList<LibraryItemDto>(), success(repository.library()))
            assertEquals(emptyList<LibraryItemDto>(), success(repository.library()))
            repeat(4) { assertEquals(ApiResult.Failure(ApiFailure.Malformed), repository.library()) }
        }

    @Test
    fun `an unreachable service is a network failure`() =
        runBlocking {
            server.close()

            assertEquals(ApiResult.Failure(ApiFailure.Network), repository.catalog(emptyMap()))
        }
}
