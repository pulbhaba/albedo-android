package org.akbo.albedo.novels.data.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ApiClientsTest {
    @Test
    fun `adds a trailing slash to the base URL`() {
        assertEquals("http://10.0.2.2:8000/", ApiClients.withTrailingSlash("http://10.0.2.2:8000"))
    }

    @Test
    fun `keeps a base URL that already ends with a slash`() {
        assertEquals("https://example.org/api/", ApiClients.withTrailingSlash("https://example.org/api/"))
    }

    @Test
    fun `retrofit resolves endpoints against a base URL without a trailing slash`() {
        val retrofit = ApiClients.retrofit("http://10.0.2.2:8000", ApiClients.httpClient())

        assertEquals("http://10.0.2.2:8000/health", retrofit.baseUrl().resolve("health").toString())
    }

    @Test
    fun `decodes the health response and ignores unknown fields`() {
        val body = """{"status":"ok","service":"albedo-novel-service","version":"1"}"""

        val health = ApiClients.json.decodeFromString(HealthResponse.serializer(), body)

        assertEquals(HealthResponse(status = "ok", service = "albedo-novel-service"), health)
    }

    @Test
    fun `treats a missing optional field as null`() {
        val health = ApiClients.json.decodeFromString(HealthResponse.serializer(), """{"status":"ok"}""")

        assertNull(health.service)
    }
}
