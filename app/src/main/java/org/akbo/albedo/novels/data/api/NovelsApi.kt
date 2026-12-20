package org.akbo.albedo.novels.data.api

import kotlinx.serialization.Serializable
import retrofit2.http.GET

/** The novels service. Feature endpoints are added with their features. */
interface NovelsApi {
    /** Public liveness check; needs no token. */
    @GET("health")
    suspend fun health(): HealthResponse
}

@Serializable
data class HealthResponse(
    val status: String,
    val service: String? = null,
)
