package org.akbo.albedo.novels

import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Bitmap
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.akbo.albedo.novels.data.admin.AdminUserDto
import org.akbo.albedo.novels.data.admin.UserFilters
import org.akbo.albedo.novels.data.auth.SignInState
import org.akbo.albedo.novels.data.auth.SignOutReason
import org.akbo.albedo.novels.domain.AppArea
import org.akbo.albedo.novels.domain.FormErrors
import org.akbo.albedo.novels.domain.Message
import org.akbo.albedo.novels.domain.RegistrationField
import org.akbo.albedo.novels.domain.RegistrationForm
import org.akbo.albedo.novels.domain.ResetOutcome
import org.akbo.albedo.novels.domain.admin.GenresState
import org.akbo.albedo.novels.domain.admin.ModeratedNovelState
import org.akbo.albedo.novels.domain.admin.PagedListState
import org.akbo.albedo.novels.domain.admin.UserDetailState
import org.akbo.albedo.novels.domain.admin.WriterRequestsState
import org.akbo.albedo.novels.domain.asForm
import org.akbo.albedo.novels.domain.novels.LibraryState
import org.akbo.albedo.novels.domain.novels.RemovedNovel
import org.akbo.albedo.novels.domain.writer.DashboardState
import org.akbo.albedo.novels.domain.writer.EditorState
import org.akbo.albedo.novels.domain.writer.MyNovelsState
import org.akbo.albedo.novels.domain.writer.NovelFormState
import org.akbo.albedo.novels.ui.account.AccountScreen
import org.akbo.albedo.novels.ui.admin.AdminHome
import org.akbo.albedo.novels.ui.admin.AdminSection
import org.akbo.albedo.novels.ui.admin.AdminUserScreen
import org.akbo.albedo.novels.ui.admin.AdminUsersSection
import org.akbo.albedo.novels.ui.admin.GenresSection
import org.akbo.albedo.novels.ui.admin.ModeratedChapterScreen
import org.akbo.albedo.novels.ui.admin.ModeratedNovelScreen
import org.akbo.albedo.novels.ui.admin.ModeratedNovelsSection
import org.akbo.albedo.novels.ui.admin.WriterRequestsSection
import org.akbo.albedo.novels.ui.library.LibraryScreen
import org.akbo.albedo.novels.ui.novels.CatalogScreen
import org.akbo.albedo.novels.ui.novels.CatalogState
import org.akbo.albedo.novels.ui.novels.ContentsPanel
import org.akbo.albedo.novels.ui.novels.LocalNovelsBaseUrl
import org.akbo.albedo.novels.ui.novels.NovelScreen
import org.akbo.albedo.novels.ui.novels.NovelState
import org.akbo.albedo.novels.ui.novels.ReaderScreen
import org.akbo.albedo.novels.ui.novels.ReaderSettingsPanel
import org.akbo.albedo.novels.ui.novels.ReaderState
import org.akbo.albedo.novels.ui.novels.ReadingTheme
import org.akbo.albedo.novels.ui.signedin.PlaceholderScreen
import org.akbo.albedo.novels.ui.signedin.SignedInShell
import org.akbo.albedo.novels.ui.signedin.openArea
import org.akbo.albedo.novels.ui.signedout.CreateAccountScreen
import org.akbo.albedo.novels.ui.signedout.CreateAccountState
import org.akbo.albedo.novels.ui.signedout.ForgotPasswordScreen
import org.akbo.albedo.novels.ui.signedout.ForgotPasswordState
import org.akbo.albedo.novels.ui.signedout.SignedOutNotice
import org.akbo.albedo.novels.ui.signedout.SignedOutScreen
import org.akbo.albedo.novels.ui.theme.AlbedoTheme
import org.akbo.albedo.novels.ui.writer.BecomeWriterScreen
import org.akbo.albedo.novels.ui.writer.ChapterEditorScreen
import org.akbo.albedo.novels.ui.writer.CoverSection
import org.akbo.albedo.novels.ui.writer.MyNovelsScreen
import org.akbo.albedo.novels.ui.writer.NovelDashboardScreen
import org.akbo.albedo.novels.ui.writer.NovelFormScreen
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Locale

/**
 * Renders screens with fixture states and saves PNGs to the app's `files/screenshots` for the pull
 * request. CI pulls them with `run-as`; the assertions live in the other tests.
 *
 * With the instrumentation argument `-e locale si`, the screens render in that language (strings,
 * plurals, dates and numbers) and the files are named `<name>-si.png`.
 */
@RunWith(AndroidJUnit4::class)
class ScreenshotCapture {
    @get:Rule
    val composeRule = createComposeRule()

    private val locale: Locale? =
        InstrumentationRegistry.getArguments().getString("locale")?.let(Locale::forLanguageTag)
    private val defaultLocale = Locale.getDefault()

    /** Dates and relative times format with the default locale, as they do on a device set to the language. */
    @Before
    fun useLocale() {
        locale?.let(Locale::setDefault)
    }

    @After
    fun restoreLocale() {
        Locale.setDefault(defaultLocale)
    }

    /** The app's theme, with resources in the requested language. */
    @Composable
    private fun Themed(content: @Composable () -> Unit) {
        val locale = locale
        if (locale == null) {
            AlbedoTheme { content() }
            return
        }
        val configuration = Configuration(LocalConfiguration.current).apply { setLocale(locale) }
        val activity = LocalContext.current
        val resources = activity.createConfigurationContext(configuration).resources
        // A wrapper of the activity, so the photo picker and back handling still find it.
        val context =
            object : ContextWrapper(activity) {
                override fun getResources(): Resources = resources
            }
        CompositionLocalProvider(
            LocalContext provides context,
            LocalConfiguration provides configuration,
            LocalResources provides resources,
        ) {
            AlbedoTheme { content() }
        }
    }

    private fun capture(
        name: String,
        content: @Composable () -> Unit,
    ) {
        composeRule.setContent { Themed { content() } }
        save(name)
    }

    /** Like [capture], but saves the open dialog, which lives in its own window. */
    private fun captureDialog(
        name: String,
        content: @Composable () -> Unit,
    ) {
        composeRule.setContent { Themed { content() } }
        save(name, dialog = true)
    }

    private fun save(
        name: String,
        dialog: Boolean = false,
    ) {
        composeRule.waitForIdle()
        val node = if (dialog) composeRule.onNode(isDialog()) else composeRule.onRoot()
        val bitmap = node.captureToImage().asAndroidBitmap()
        val directory =
            File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir, "screenshots").apply {
                mkdirs()
            }
        val suffix = locale?.let { "-" + it.toLanguageTag() } ?: ""
        File(directory, "$name$suffix.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun signedOut() =
        capture("signed-out") {
            SignedOutScreen(signInState = SignInState.Idle, onSignIn = {}, onCreateAccount = {}, onForgotPassword = {})
        }

    @Test
    fun signedOutAfterPasswordChange() =
        capture("signed-out-password-changed") {
            SignedOutScreen(
                signInState = SignInState.Idle,
                notice = SignedOutNotice.Ended(SignOutReason.PASSWORD_CHANGED),
                onSignIn = {},
                onCreateAccount = {},
                onForgotPassword = {},
            )
        }

    @Test
    fun createAccountWithErrors() =
        capture("create-account") {
            CreateAccountScreen(
                state =
                    CreateAccountState(
                        form = RegistrationForm(username = "me", emailAddress = "nimali@example.org"),
                        errors =
                            FormErrors(
                                fields =
                                    mapOf(
                                        RegistrationField.USERNAME to Message.USERNAME_NOT_AVAILABLE.asForm(),
                                        RegistrationField.PASSWORD to Message.PASSWORD_RULE.asForm(),
                                    ),
                                form = Message.RATE_LIMITED.asForm(),
                            ),
                    ),
                onChange = {},
                onSubmit = {},
                onBack = {},
                onSignIn = {},
            )
        }

    @Test
    fun forgotPasswordSent() =
        capture("forgot-password") {
            ForgotPasswordScreen(
                state = ForgotPasswordState(username = "nimali_reads", outcome = ResetOutcome.SENT),
                onChange = {},
                onSubmit = {},
                onBack = {},
            )
        }

    @Test
    fun readerAccount() =
        capture("account") {
            SignedInShell(roles = Fixtures.reader, startArea = AppArea.ACCOUNT) { _, _ ->
                AccountScreen(
                    state = Fixtures.accountState,
                    onRetry = {},
                    onProfileChange = {},
                    onSaveProfile = {},
                    onPasswordChange = {},
                    onChangePassword = {},
                    onSignOut = {},
                )
            }
        }

    @Test
    fun becomeWriterPending() =
        capture("become-writer-pending") {
            SignedInShell(roles = Fixtures.reader, startArea = AppArea.BECOME_WRITER) { _, _ ->
                BecomeWriterScreen(
                    state = Fixtures.pendingWriterRequest,
                    onRetry = {},
                    onRequest = {},
                    onRefreshAccess = {},
                )
            }
        }

    @Composable
    private fun WriterShell(content: @Composable () -> Unit) =
        SignedInShell(roles = Fixtures.editor, startArea = AppArea.MY_NOVELS) { _, _ -> content() }

    @Composable
    private fun MyNovels(state: MyNovelsState) =
        MyNovelsScreen(
            state = state,
            onRetry = {},
            onRefresh = {},
            onLoadMore = {},
            onDismissRefreshError = {},
            onNewNovel = {},
            onOpenNovel = {},
        )

    @Composable
    private fun Dashboard(state: DashboardState) =
        NovelDashboardScreen(
            state = state,
            onBack = {},
            onRetry = {},
            onRefresh = {},
            onSettings = {},
            onNewChapter = {},
            onMove = { _, _ -> },
            onAction = { _, _ -> },
            onMessageShown = {},
            onDismissRefreshError = {},
        )

    @Composable
    private fun Form(state: NovelFormState) =
        NovelFormScreen(
            state = state,
            onBack = {},
            onRetry = {},
            onRetryGenres = {},
            onEdit = {},
            onSubmit = {},
            onTagInput = {},
            onCommitTags = {},
            confirmsDelete = { false },
            onDelete = {},
            onDismissDeleteError = {},
        )

    @Test
    fun editorHome() = capture("editor-home") { WriterShell { MyNovels(WriterFixtures.myNovels) } }

    @Test
    fun myNovelsEmpty() = capture("my-novels-empty") { WriterShell { MyNovels(WriterFixtures.myNovelsEmpty) } }

    @Test
    fun novelDashboard() = capture("novel-dashboard") { WriterShell { Dashboard(WriterFixtures.dashboard) } }

    @Test
    fun novelDashboardTakenDown() =
        capture("novel-dashboard-taken-down") { WriterShell { Dashboard(WriterFixtures.dashboardTakenDown) } }

    @Test
    fun novelDashboardEmpty() =
        capture("novel-dashboard-empty") {
            WriterShell { Dashboard(WriterFixtures.dashboardEmpty) }
        }

    @Test
    fun newNovelWithErrors() = capture("novel-form-errors") { WriterShell { Form(WriterFixtures.newNovelWithErrors) } }

    @Composable
    private fun Editor(state: EditorState) =
        ChapterEditorScreen(
            state = state,
            onBack = {},
            onRetryLoad = {},
            onTitle = {},
            onTitleFocus = {},
            onBody = {},
            onRetrySave = {},
            onRestore = {},
            onDiscardCopy = {},
            onRetryCopies = {},
            onKeepMine = {},
            onLoadSaved = {},
            onPublish = {},
            onUnpublish = {},
            onConfirm = {},
            onDismissConfirm = {},
            onLeaveAnyway = {},
            onStay = {},
            onMessageShown = {},
        )

    @Test
    fun chapterEditor() = capture("chapter-editor") { WriterShell { Editor(WriterFixtures.editor) } }

    @Test
    fun chapterEditorOffline() =
        capture("chapter-editor-offline") { WriterShell { Editor(WriterFixtures.editorOffline) } }

    @Test
    fun coverUploading() =
        capture("cover-uploading") {
            WriterShell {
                androidx.compose.material3.Surface {
                    CoverSection(
                        novel = WriterFixtures.saltAndSilk,
                        state = WriterFixtures.coverUploading,
                        onPick = {},
                        onCancel = {},
                        onRemove = {},
                    )
                }
            }
        }

    @Test
    fun novelSettings() = capture("novel-settings") { WriterShell { Form(WriterFixtures.settingsIsbnTaken) } }

    @Test
    fun readerOpensAdmin() {
        lateinit var navController: NavHostController
        composeRule.setContent {
            Themed {
                navController = rememberNavController()
                SignedInShell(
                    roles = Fixtures.reader,
                    navController = navController,
                ) { area, _ -> PlaceholderScreen(area) }
            }
        }
        composeRule.runOnIdle { navController.openArea(AppArea.ADMIN) }
        save("forbidden")
    }

    @Composable
    private fun LibraryShell(state: LibraryState) =
        SignedInShell(roles = Fixtures.reader, startArea = AppArea.LIBRARY) { _, _ ->
            LibraryScreen(
                state = state,
                onRetry = {},
                onRefresh = {},
                onOpenNovel = {},
                onContinue = { _, _ -> },
                onStart = {},
                onRemove = {},
                onUndo = {},
                onUndoDismissed = {},
                onMessageShown = {},
                onDismissRefreshError = {},
                onBrowseNovels = {},
            )
        }

    @Test
    fun library() = capture("library") { LibraryShell(NovelFixtures.library) }

    @Test
    fun libraryEmpty() = capture("library-empty") { LibraryShell(NovelFixtures.libraryEmpty) }

    @Test
    fun libraryError() = capture("library-error") { LibraryShell(NovelFixtures.libraryError) }

    @Test
    fun libraryRefreshFailed() = capture("library-refresh-failed") { LibraryShell(NovelFixtures.libraryRefreshFailed) }

    @Test
    fun libraryUndo() {
        // The snackbar would time out if the clock ran freely.
        composeRule.mainClock.autoAdvance = false
        val removed = NovelFixtures.libraryItems.first()
        composeRule.setContent {
            Themed {
                LibraryShell(
                    NovelFixtures.library.copy(
                        items = NovelFixtures.libraryItems.drop(1),
                        undo = RemovedNovel(removed, 0),
                    ),
                )
            }
        }
        composeRule.mainClock.advanceTimeBy(1_000)
        save("library-undo")
    }

    @Composable
    private fun ReaderShell(content: @Composable () -> Unit) =
        SignedInShell(roles = Fixtures.reader, startArea = AppArea.NOVELS) { _, _ -> content() }

    @Composable
    private fun Catalog(state: CatalogState) =
        CatalogScreen(
            state = state,
            onSearchChange = {},
            onSearch = {},
            onGenre = {},
            onStatus = {},
            onSort = {},
            onClearFilters = {},
            onRetry = {},
            onLoadMore = {},
            onRetryLoadMore = {},
            onOpenNovel = {},
        )

    @Composable
    private fun Novel(state: NovelState) =
        NovelScreen(state = state, onBack = {}, onRetry = {}, onOpenChapter = {}, onToggleLibrary = {})

    @Composable
    private fun ChapterReader(state: ReaderState) =
        ReaderScreen(
            state = state,
            onBack = {},
            onOpenChapter = {},
            onRetry = {},
            onRetryContents = {},
            onUserScrolled = {},
            onBackground = {},
            onSettingsChange = {},
        )

    @Test
    fun catalog() = capture("catalog") { ReaderShell { Catalog(NovelFixtures.catalog) } }

    @Test
    fun catalogNoMatch() = capture("catalog-no-match") { ReaderShell { Catalog(NovelFixtures.catalogNoMatch) } }

    @Test
    fun catalogError() = capture("catalog-error") { ReaderShell { Catalog(NovelFixtures.catalogError) } }

    @Test
    fun novel() = capture("novel") { ReaderShell { Novel(NovelFixtures.novel) } }

    @Test
    fun novelNotFound() = capture("novel-not-found") { ReaderShell { Novel(NovelFixtures.novelNotFound) } }

    @Test
    fun reader() = capture("reader") { ChapterReader(NovelFixtures.readerMiddle) }

    @Test
    fun readerSinhalaChapter() = capture("reader-sinhala-chapter") { ChapterReader(NovelFixtures.readerSinhala) }

    @Test
    fun readerLastChapter() = capture("reader-last-chapter-sepia") { ChapterReader(NovelFixtures.readerLast) }

    @Test
    fun readerContents() =
        capture("reader-contents") {
            ReadingTheme(NovelFixtures.readerMiddle.settings.theme) {
                Surface { ContentsPanel(NovelFixtures.readerMiddle, onOpenChapter = {}, onRetry = {}) }
            }
        }

    @Test
    fun readerSettings() =
        capture("reader-settings") {
            ReadingTheme(NovelFixtures.readerLast.settings.theme) {
                Surface { ReaderSettingsPanel(NovelFixtures.readerLast.settings, onChange = {}) }
            }
        }

    @Composable
    private fun AdminShell(
        section: AdminSection? = AdminSection.USERS,
        content: @Composable () -> Unit,
    ) = SignedInShell(
        roles = AdminFixtures.admin,
        startArea = AppArea.ADMIN,
        badges = mapOf(AppArea.ADMIN to 2),
    ) { _, _ ->
        if (section == null) {
            content()
        } else {
            AdminHome(section = section, pendingCount = 2, onSection = {}) { content() }
        }
    }

    @Composable
    private fun AdminUsers(state: PagedListState<AdminUserDto, UserFilters>) =
        AdminUsersSection(
            state = state,
            onFilters = {},
            onRetry = {},
            onRefresh = {},
            onLoadMore = {},
            onDismissRefreshError = {},
            onOpenUser = {},
        )

    @Composable
    private fun AdminUser(state: UserDetailState) =
        AdminUserScreen(
            username = state.user?.username.orEmpty(),
            state = state,
            onBack = {},
            onRetry = {},
            onRefresh = {},
            onChange = {},
            onConfirm = {},
            onDismissConfirm = {},
            onDismissRefreshError = {},
        )

    @Composable
    private fun Requests(state: WriterRequestsState) =
        WriterRequestsSection(
            state = state,
            pendingCount = 2,
            onFilter = {},
            onRetry = {},
            onRefresh = {},
            onApprove = {},
            onReject = {},
            onReason = {},
            onSubmit = {},
            onCancel = {},
            onDismissMessage = {},
            onDismissRefreshError = {},
        )

    @Test
    fun adminUsers() = capture("admin-users") { AdminShell { AdminUsers(AdminFixtures.usersState) } }

    @Test
    fun adminUser() = capture("admin-user") { AdminShell(section = null) { AdminUser(AdminFixtures.userState) } }

    @Test
    fun adminUserLastAdmin() =
        capture("admin-user-last-admin") { AdminShell(section = null) { AdminUser(AdminFixtures.ownAccountRefused) } }

    @Test
    fun adminUserConfirmDisable() =
        captureDialog(
            "admin-user-confirm-disable",
        ) { AdminShell(section = null) { AdminUser(AdminFixtures.confirmDisable) } }

    @Test
    fun adminRequests() =
        capture("admin-requests") { AdminShell(AdminSection.REQUESTS) { Requests(AdminFixtures.requestsState) } }

    @Test
    fun adminRequestReject() =
        captureDialog(
            "admin-request-reject",
        ) { AdminShell(AdminSection.REQUESTS) { Requests(AdminFixtures.rejectDialog) } }

    @Composable
    private fun Moderated(content: @Composable () -> Unit) =
        CompositionLocalProvider(LocalNovelsBaseUrl provides "http://10.0.2.2:8000") { content() }

    @Test
    fun adminNovels() =
        capture("admin-novels") {
            AdminShell(AdminSection.NOVELS) {
                Moderated {
                    ModeratedNovelsSection(
                        state = ModerationFixtures.novels,
                        onFilters = {},
                        onRetry = {},
                        onRefresh = {},
                        onLoadMore = {},
                        onDismissRefreshError = {},
                        onOpenNovel = {},
                    )
                }
            }
        }

    @Composable
    private fun ModeratedNovel(state: ModeratedNovelState) =
        Moderated {
            ModeratedNovelScreen(
                state = state,
                onBack = {},
                onRetry = {},
                onRefresh = {},
                onTakedown = {},
                onRestore = {},
                onReason = {},
                onConfirm = {},
                onDismissDialog = {},
                onDoneShown = {},
                onDismissRefreshError = {},
                onOpenChapter = {},
            )
        }

    @Test
    fun adminNovelTakenDown() =
        capture(
            "admin-novel-taken-down",
        ) { AdminShell(section = null) { ModeratedNovel(ModerationFixtures.novelTakenDown) } }

    @Test
    fun adminNovelTakedownDialog() =
        captureDialog("admin-novel-takedown") {
            AdminShell(section = null) { ModeratedNovel(ModerationFixtures.takedownDialog) }
        }

    @Test
    fun adminChapter() =
        capture("admin-chapter") {
            AdminShell(section = null) {
                ModeratedChapterScreen(
                    state = ModerationFixtures.chapter,
                    onBack = {},
                    onRetry = {},
                    onPrevious = {},
                    onNext = {},
                )
            }
        }

    @Composable
    private fun Genres(state: GenresState) =
        GenresSection(
            state = state,
            onName = {},
            onSlug = {},
            onAdd = {},
            onStartRename = {},
            onRename = {},
            onSaveRename = {},
            onCancelRename = {},
            onRetired = { _, _ -> },
            onConfirmRetire = {},
            onDismissRetire = {},
            onRetry = {},
            onRefresh = {},
            onDismissDone = {},
            onDismissRowError = {},
            onDismissRefreshError = {},
        )

    @Test
    fun adminGenres() =
        capture("admin-genres") { AdminShell(AdminSection.GENRES) { Genres(ModerationFixtures.genresSlugTaken) } }

    @Test
    fun adminGenreRetire() =
        captureDialog("admin-genre-retire") {
            AdminShell(AdminSection.GENRES) { Genres(ModerationFixtures.genresConfirmRetire) }
        }
}
