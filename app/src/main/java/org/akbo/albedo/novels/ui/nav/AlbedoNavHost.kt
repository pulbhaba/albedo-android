package org.akbo.albedo.novels.ui.nav

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import kotlinx.serialization.Serializable
import org.akbo.albedo.novels.AppContainer
import org.akbo.albedo.novels.data.account.RoleRequestStatus
import org.akbo.albedo.novels.data.auth.SessionState
import org.akbo.albedo.novels.domain.AppArea
import org.akbo.albedo.novels.domain.Roles
import org.akbo.albedo.novels.domain.admin.PendingRequestsCounter
import org.akbo.albedo.novels.ui.account.AccountScreen
import org.akbo.albedo.novels.ui.account.AccountViewModel
import org.akbo.albedo.novels.ui.admin.AdminArea
import org.akbo.albedo.novels.ui.library.LibraryArea
import org.akbo.albedo.novels.ui.novels.NovelsArea
import org.akbo.albedo.novels.ui.signedin.SignedInShell
import org.akbo.albedo.novels.ui.signedout.CreateAccountScreen
import org.akbo.albedo.novels.ui.signedout.CreateAccountViewModel
import org.akbo.albedo.novels.ui.signedout.ForgotPasswordScreen
import org.akbo.albedo.novels.ui.signedout.ForgotPasswordViewModel
import org.akbo.albedo.novels.ui.signedout.SignedOutNotice
import org.akbo.albedo.novels.ui.signedout.SignedOutScreen
import org.akbo.albedo.novels.ui.writer.BecomeWriterScreen
import org.akbo.albedo.novels.ui.writer.BecomeWriterViewModel
import org.akbo.albedo.novels.ui.writer.WriterArea

@Serializable
object SignedOutRoute

@Serializable
object CreateAccountRoute

@Serializable
object ForgotPasswordRoute

/** Signed out: the start screen, sign-up and password reset. Signed in: the role-based areas. */
@Composable
fun AlbedoNavHost(
    container: AppContainer,
    onSignIn: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val session by container.session.state.collectAsStateWithLifecycle()
    when (val current = session) {
        is SessionState.SignedOut -> SignedOutNavHost(container, current, onSignIn, modifier)
        // A new account or new roles get a fresh navigation graph.
        is SessionState.SignedIn ->
            key(current.claims.username) {
                SignedInApp(container, current.claims.roles, modifier)
            }
    }
}

@Composable
private fun SignedOutNavHost(
    container: AppContainer,
    session: SessionState.SignedOut,
    onSignIn: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val navController = rememberNavController()
    val signInState by container.signIn.state.collectAsStateWithLifecycle()
    var accountCreated by rememberSaveable { mutableStateOf(false) }
    val notice =
        when {
            accountCreated -> SignedOutNotice.AccountCreated
            else -> session.reason?.let { SignedOutNotice.Ended(it) }
        }
    NavHost(navController = navController, startDestination = SignedOutRoute, modifier = modifier) {
        composable<SignedOutRoute> {
            SignedOutScreen(
                signInState = signInState,
                notice = notice,
                onSignIn = {
                    container.signIn.dismissError()
                    onSignIn()
                },
                onCreateAccount = { navController.navigate(CreateAccountRoute) },
                onForgotPassword = { navController.navigate(ForgotPasswordRoute) },
            )
        }
        composable<CreateAccountRoute> {
            val viewModel = viewModel { CreateAccountViewModel(container.publicAccountApi) }
            val state by viewModel.state.collectAsStateWithLifecycle()
            LaunchedEffect(state.registered) {
                if (state.registered) {
                    viewModel.registrationHandled()
                    accountCreated = true
                    navController.popBackStack(SignedOutRoute, inclusive = false)
                    onSignIn()
                }
            }
            CreateAccountScreen(
                state = state,
                onChange = viewModel::update,
                onSubmit = viewModel::submit,
                onBack = { navController.popBackStack() },
                onSignIn = {
                    navController.popBackStack(SignedOutRoute, inclusive = false)
                    onSignIn()
                },
            )
        }
        composable<ForgotPasswordRoute> {
            val viewModel = viewModel { ForgotPasswordViewModel(container.publicAccountApi) }
            val state by viewModel.state.collectAsStateWithLifecycle()
            ForgotPasswordScreen(
                state = state,
                onChange = viewModel::update,
                onSubmit = viewModel::submit,
                onBack = { navController.popBackStack() },
            )
        }
    }
}

@Composable
private fun SignedInApp(
    container: AppContainer,
    roles: Set<String>,
    modifier: Modifier = Modifier,
) {
    // Set when a screen asks for another area that the next roles will allow (an approved writer).
    var requestedArea by rememberSaveable { mutableStateOf<AppArea?>(null) }
    key(roles) {
        val start = requestedArea?.takeIf { it.isAllowed(roles) } ?: AppArea.start(roles)
        // The pending writer request count on the Admin tab, for this session and these roles only.
        val scope = rememberCoroutineScope()
        val pending =
            remember {
                if (Roles.ADMIN in roles) {
                    val admin = container.admin()
                    PendingRequestsCounter(scope) { admin.writerRequests(RoleRequestStatus.PENDING) }
                } else {
                    null
                }
            }
        // Reloaded whenever the app comes back, so requests sent meanwhile show on the tab.
        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { pending?.load() }
        val pendingCount = pending?.count?.collectAsStateWithLifecycle()?.value
        SignedInShell(
            roles = roles,
            startArea = start,
            modifier = modifier,
            badges = mapOf(AppArea.ADMIN to pendingCount),
        ) { area, openArea ->
            when (area) {
                AppArea.ACCOUNT -> {
                    val viewModel = viewModel { AccountViewModel(container.accountApi, container.session) }
                    val state by viewModel.state.collectAsStateWithLifecycle()
                    AccountScreen(
                        state = state,
                        onRetry = viewModel::load,
                        onProfileChange = viewModel::updateProfile,
                        onSaveProfile = viewModel::saveProfile,
                        onPasswordChange = viewModel::updatePassword,
                        onChangePassword = viewModel::changePassword,
                        onSignOut = viewModel::signOut,
                    )
                }
                AppArea.BECOME_WRITER -> {
                    val viewModel = viewModel { BecomeWriterViewModel(container.accountApi, container.session) }
                    val state by viewModel.state.collectAsStateWithLifecycle()
                    BecomeWriterScreen(
                        state = state,
                        onRetry = viewModel::load,
                        onRequest = viewModel::requestWriterAccess,
                        onRefreshAccess = {
                            // New roles rebuild the shell; it then opens on My novels if the writer role arrived.
                            requestedArea = AppArea.MY_NOVELS
                            viewModel.refreshAccess()
                        },
                    )
                }
                AppArea.NOVELS -> NovelsArea(container)
                AppArea.LIBRARY -> LibraryArea(container, onBrowseNovels = { openArea(AppArea.NOVELS) })
                AppArea.MY_NOVELS -> WriterArea(container)
                AppArea.ADMIN -> pending?.let { AdminArea(container, it) }
            }
        }
    }
}
