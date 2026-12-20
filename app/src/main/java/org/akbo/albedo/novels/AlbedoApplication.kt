package org.akbo.albedo.novels

import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import org.akbo.albedo.novels.config.AppConfig

/** Holds the [AppContainer] for the whole process and configures cover image loading. */
class AlbedoApplication :
    Application(),
    SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this, AppConfig.fromBuildConfig())
        // The network is back: send reading progress that did not reach the server.
        getSystemService(ConnectivityManager::class.java)?.registerDefaultNetworkCallback(
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = container.progressSync.retry()
            },
        )
    }

    /** Covers load through the app's plain HTTP client, which never sends the session's token. */
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader
            .Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { container.imageClient })) }
            .crossfade(true)
            .build()
}
