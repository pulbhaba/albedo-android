package org.akbo.albedo.novels.ui.signedin

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import org.akbo.albedo.novels.R
import org.akbo.albedo.novels.domain.AppArea

val AppArea.route: String get() = "area/$name"

@get:StringRes
val AppArea.label: Int
    get() =
        when (this) {
            AppArea.NOVELS -> R.string.area_novels
            AppArea.LIBRARY -> R.string.area_library
            AppArea.BECOME_WRITER -> R.string.area_become_writer
            AppArea.MY_NOVELS -> R.string.area_my_novels
            AppArea.ADMIN -> R.string.area_admin
            AppArea.ACCOUNT -> R.string.area_account
        }

/** The bottom bar label, short enough to fit five tabs. */
@get:StringRes
private val AppArea.tabLabel: Int
    get() = if (this == AppArea.BECOME_WRITER) R.string.area_become_writer_short else label

@get:DrawableRes
private val AppArea.icon: Int
    get() =
        when (this) {
            AppArea.NOVELS -> R.drawable.ic_area_novels
            AppArea.LIBRARY -> R.drawable.ic_area_library
            AppArea.BECOME_WRITER -> R.drawable.ic_area_become_writer
            AppArea.MY_NOVELS -> R.drawable.ic_area_my_novels
            AppArea.ADMIN -> R.drawable.ic_area_admin
            AppArea.ACCOUNT -> R.drawable.ic_area_account
        }

const val FORBIDDEN_TAG = "forbidden"

/** The test tag of an area's tab in the bottom bar. */
fun areaTabTag(area: AppArea): String = "area-tab-${area.name.lowercase()}"

/** Opens an area; a destination the roles do not allow shows the forbidden state. */
fun NavHostController.openArea(area: AppArea) {
    navigate(area.route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/**
 * The signed-in app: a bottom bar with the areas [roles] allow and a destination for every area.
 * Every destination is guarded, so navigating to an area the roles do not allow (for example after
 * a role was revoked) shows the forbidden state instead of the screen. The graph is built for one
 * set of roles: callers key the shell on the roles so a token refresh with new roles rebuilds it.
 */
@Composable
fun SignedInShell(
    roles: Set<String>,
    modifier: Modifier = Modifier,
    startArea: AppArea = AppArea.start(roles),
    navController: NavHostController = rememberNavController(),
    /** Counts shown on an area's tab, such as pending writer requests on Admin; zero or null shows none. */
    badges: Map<AppArea, Int?> = emptyMap(),
    areaContent: @Composable (area: AppArea, openArea: (AppArea) -> Unit) -> Unit,
) {
    val allowed = AppArea.allowed(roles)
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route
    val openArea: (AppArea) -> Unit = { navController.openArea(it) }
    Scaffold(
        modifier = modifier.fillMaxSize(),
        bottomBar = {
            NavigationBar {
                allowed.forEach { area ->
                    val count = badges[area]?.takeIf { it > 0 }
                    val badgeLabel = count?.let { pluralStringResource(R.plurals.admin_pending_count, it, it) }
                    NavigationBarItem(
                        selected = currentRoute == area.route,
                        onClick = { openArea(area) },
                        icon = {
                            if (count != null) {
                                BadgedBox(badge = { Badge { Text(count.toString()) } }) {
                                    Icon(painterResource(area.icon), contentDescription = null)
                                }
                            } else {
                                Icon(painterResource(area.icon), contentDescription = null)
                            }
                        },
                        label = { Text(stringResource(area.tabLabel), maxLines = 1) },
                        modifier =
                            Modifier
                                .testTag(areaTabTag(area))
                                .then(
                                    if (badgeLabel != null) {
                                        Modifier.semantics { stateDescription = badgeLabel }
                                    } else {
                                        Modifier
                                    },
                                ),
                    )
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = startArea.route,
            modifier = Modifier.padding(padding),
        ) {
            AppArea.entries.forEach { area ->
                composable(area.route) {
                    if (area.isAllowed(roles)) {
                        areaContent(area, openArea)
                    } else {
                        ForbiddenScreen(onGoToStart = { openArea(AppArea.start(roles)) })
                    }
                }
            }
        }
    }
}

@Composable
fun ForbiddenScreen(
    onGoToStart: () -> Unit,
    modifier: Modifier = Modifier,
) {
    CenteredMessage(
        title = stringResource(R.string.forbidden_title),
        body = stringResource(R.string.forbidden_body),
        modifier = modifier.testTag(FORBIDDEN_TAG),
    ) {
        Button(onClick = onGoToStart) { Text(stringResource(R.string.forbidden_action)) }
    }
}

/** Areas delivered by later issues. */
@Composable
fun PlaceholderScreen(
    area: AppArea,
    modifier: Modifier = Modifier,
) {
    CenteredMessage(
        title = stringResource(area.label),
        body = stringResource(R.string.placeholder_body),
        modifier = modifier,
    )
}

@Composable
private fun CenteredMessage(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    action: @Composable () -> Unit = {},
) {
    Column(
        modifier = modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Text(
            body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        action()
    }
}
