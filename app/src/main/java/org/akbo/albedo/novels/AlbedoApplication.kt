package org.akbo.albedo.novels

import android.app.Application
import org.akbo.albedo.novels.config.AppConfig

/** Holds the [AppContainer] for the whole process. */
class AlbedoApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this, AppConfig.fromBuildConfig())
    }
}
