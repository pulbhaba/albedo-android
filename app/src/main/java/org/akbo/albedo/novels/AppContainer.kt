package org.akbo.albedo.novels

import okhttp3.OkHttpClient
import org.akbo.albedo.novels.config.AppConfig
import org.akbo.albedo.novels.data.api.ApiClients
import org.akbo.albedo.novels.data.api.NovelsApi

/** Manual dependency container: builds shared clients once and hands them to screens. */
class AppContainer(
    val config: AppConfig,
) {
    private val httpClient: OkHttpClient by lazy { ApiClients.httpClient() }

    val novelsApi: NovelsApi by lazy {
        ApiClients.retrofit(config.novelsBaseUrl, httpClient).create(NovelsApi::class.java)
    }
}
