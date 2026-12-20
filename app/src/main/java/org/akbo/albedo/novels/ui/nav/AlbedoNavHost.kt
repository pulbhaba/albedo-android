package org.akbo.albedo.novels.ui.nav

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import kotlinx.serialization.Serializable
import org.akbo.albedo.novels.ui.signedout.SignedOutScreen

/** Destinations; each feature adds its own. */
@Serializable
object SignedOutRoute

@Composable
fun AlbedoNavHost(modifier: Modifier = Modifier) {
    val navController = rememberNavController()
    NavHost(
        navController = navController,
        startDestination = SignedOutRoute,
        modifier = modifier,
    ) {
        composable<SignedOutRoute> {
            SignedOutScreen()
        }
    }
}
