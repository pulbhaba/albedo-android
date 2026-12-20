package org.akbo.albedo.novels

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import org.akbo.albedo.novels.ui.nav.AlbedoNavHost
import org.akbo.albedo.novels.ui.theme.AlbedoTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AlbedoTheme {
                AlbedoNavHost()
            }
        }
    }
}
