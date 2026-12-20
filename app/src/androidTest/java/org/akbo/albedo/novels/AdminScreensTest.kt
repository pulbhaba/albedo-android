package org.akbo.albedo.novels

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.akbo.albedo.novels.data.admin.AdminUserDto
import org.akbo.albedo.novels.data.admin.UserFilters
import org.akbo.albedo.novels.domain.AppArea
import org.akbo.albedo.novels.domain.Roles
import org.akbo.albedo.novels.domain.admin.AdminRole
import org.akbo.albedo.novels.domain.admin.PagedListState
import org.akbo.albedo.novels.domain.admin.UserChange
import org.akbo.albedo.novels.domain.admin.UserDetailState
import org.akbo.albedo.novels.domain.admin.WriterRequestsState
import org.akbo.albedo.novels.domain.novels.ContentError
import org.akbo.albedo.novels.domain.novels.ListStatus
import org.akbo.albedo.novels.domain.writer.PageStatus
import org.akbo.albedo.novels.ui.admin.AdminHome
import org.akbo.albedo.novels.ui.admin.AdminSection
import org.akbo.albedo.novels.ui.admin.AdminTags
import org.akbo.albedo.novels.ui.admin.AdminUserScreen
import org.akbo.albedo.novels.ui.admin.AdminUserTags
import org.akbo.albedo.novels.ui.admin.AdminUsersSection
import org.akbo.albedo.novels.ui.admin.AdminUsersTags
import org.akbo.albedo.novels.ui.admin.WriterRequestsSection
import org.akbo.albedo.novels.ui.admin.WriterRequestsTags
import org.akbo.albedo.novels.ui.components.StateTags
import org.akbo.albedo.novels.ui.signedin.FORBIDDEN_TAG
import org.akbo.albedo.novels.ui.signedin.SignedInShell
import org.akbo.albedo.novels.ui.signedin.areaTabTag
import org.akbo.albedo.novels.ui.signedin.openArea
import org.akbo.albedo.novels.ui.theme.AlbedoTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The administration screens rendered from fixture states; no server involved. */
@RunWith(AndroidJUnit4::class)
class AdminScreensTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun string(
        id: Int,
        vararg args: Any,
    ): String = context.getString(id, *args)

    private val events = mutableListOf<String>()

    private fun show(content: @Composable () -> Unit) = composeRule.setContent { AlbedoTheme { content() } }

    @Composable
    private fun Users(state: PagedListState<AdminUserDto, UserFilters>) =
        AdminUsersSection(
            state = state,
            onFilters = { events += "filters:$it" },
            onRetry = { events += "retry" },
            onRefresh = {},
            onLoadMore = { events += "more" },
            onDismissRefreshError = {},
            onOpenUser = { events += "open:$it" },
        )

    @Composable
    private fun User(state: UserDetailState) =
        AdminUserScreen(
            username = state.user?.username ?: "ghost",
            state = state,
            onBack = {},
            onRetry = {},
            onRefresh = {},
            onChange = { events += "change:$it" },
            onConfirm = { events += "confirm" },
            onDismissConfirm = { events += "dismiss" },
            onDismissRefreshError = {},
        )

    @Composable
    private fun Requests(state: WriterRequestsState) =
        WriterRequestsSection(
            state = state,
            pendingCount = 2,
            onFilter = { events += "filter:$it" },
            onRetry = {},
            onRefresh = {},
            onApprove = { events += "approve:$it" },
            onReject = { events += "reject:$it" },
            onReason = {},
            onSubmit = { events += "submit" },
            onCancel = {},
            onDismissMessage = {},
            onDismissRefreshError = {},
        )

    @Test
    fun adminOnlyAccountSeesOnlyAdminAndAccount() {
        show { SignedInShell(roles = AdminFixtures.admin) { area, _ -> Text("content:${area.name}") } }
        composeRule.onNodeWithText("content:ADMIN").assertIsDisplayed()
        composeRule.onNodeWithTag(areaTabTag(AppArea.ADMIN)).assertIsDisplayed()
        composeRule.onNodeWithTag(areaTabTag(AppArea.ACCOUNT)).assertIsDisplayed()
        for (area in listOf(AppArea.NOVELS, AppArea.LIBRARY, AppArea.BECOME_WRITER, AppArea.MY_NOVELS)) {
            composeRule.onAllNodesWithTag(areaTabTag(area)).assertCountEquals(0)
        }
    }

    @Test
    fun readersCannotOpenAdmin() {
        lateinit var navController: NavHostController
        show {
            navController = rememberNavController()
            SignedInShell(roles = setOf(Roles.USER), navController = navController) { area, _ ->
                Text("content:${area.name}")
            }
        }
        composeRule.onAllNodesWithTag(areaTabTag(AppArea.ADMIN)).assertCountEquals(0)
        composeRule.runOnIdle { navController.openArea(AppArea.ADMIN) }
        composeRule.onNodeWithTag(FORBIDDEN_TAG).assertIsDisplayed()
    }

    @Test
    fun adminTabShowsThePendingCount() {
        show {
            SignedInShell(roles = AdminFixtures.admin, badges = mapOf(AppArea.ADMIN to 3)) { area, _ ->
                Text("content:${area.name}")
            }
        }
        composeRule.onNodeWithText("3", useUnmergedTree = true).assertExists()
        val label = context.resources.getQuantityString(R.plurals.admin_pending_count, 3, 3)
        composeRule
            .onNode(
                hasTestTag(areaTabTag(AppArea.ADMIN)) and
                    SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, label),
            ).assertExists()
    }

    @Test
    fun sectionTabsSwitchAndNameThePendingCount() {
        show { AdminHome(section = AdminSection.USERS, pendingCount = 2, onSection = { events += "section:$it" }) {} }
        val label =
            string(R.string.admin_requests_title) + ", " +
                context.resources.getQuantityString(R.plurals.admin_pending_count, 2, 2)
        composeRule.onNode(hasContentDescription(label)).performClick()
        assertEquals(listOf("section:REQUESTS"), events)
        composeRule.onNodeWithTag(AdminTags.section(AdminSection.USERS)).assertIsDisplayed()
    }

    @Test
    fun usersListShowsRowsBadgesAndTotal() {
        show { Users(AdminFixtures.usersState) }
        composeRule.onNodeWithTag(AdminUsersTags.COUNT).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.admin_showing_of, 4, 42)).assertIsDisplayed()
        composeRule.onNode(hasTestTag(AdminUsersTags.USER) and hasText("admin")).assertIsDisplayed()
        composeRule.onNodeWithTag(AdminUsersTags.LIST).performScrollToNode(hasText("old_account"))
        composeRule.onNodeWithText(string(R.string.admin_no_roles)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.admin_locked)).assertIsDisplayed()
        composeRule.onNodeWithTag(AdminUsersTags.LIST).performScrollToNode(hasTestTag(AdminUsersTags.LOAD_MORE))
        composeRule.onNodeWithTag(AdminUsersTags.LOAD_MORE).performClick()
        assertEquals(listOf("more"), events)
    }

    @Test
    fun usersRowsAreLabelledWithTheUsername() {
        show { Users(AdminFixtures.usersState) }
        composeRule
            .onNode(hasTestTag(AdminUsersTags.USER) and hasText("kasun_writes"))
            .assert(
                SemanticsMatcher("click label") {
                    it.config.getOrNull(SemanticsActions.OnClick)?.label ==
                        string(R.string.admin_users_manage, "kasun_writes")
                },
            ).performClick()
        assertEquals(listOf("open:kasun_writes"), events)
    }

    @Test
    fun filteredEmptyListOffersClearFilters() {
        show { Users(AdminFixtures.usersNoMatch) }
        composeRule.onNodeWithText(string(R.string.admin_users_no_match)).assertIsDisplayed()
        composeRule.onNodeWithTag(AdminUsersTags.CLEAR_FILTERS).performClick()
        assertEquals(listOf("filters:${UserFilters()}"), events)
    }

    @Test
    fun loadErrorIsDistinctFromEmpty() {
        show {
            Users(
                PagedListState(
                    filters = UserFilters(),
                    status = ListStatus.ERROR,
                    error = ContentError.Malformed,
                ),
            )
        }
        composeRule.onNodeWithTag(StateTags.ERROR).assertIsDisplayed()
        composeRule.onAllNodesWithTag(StateTags.EMPTY).assertCountEquals(0)
    }

    @Test
    fun roleSwitchesShowTheServerStateAndNameTheUser() {
        show { User(AdminFixtures.userState) }
        composeRule.onNodeWithTag(AdminUserTags.role(AdminRole.READER)).assertIsOn()
        composeRule.onNodeWithTag(AdminUserTags.role(AdminRole.WRITER)).assertIsOff()
        composeRule
            .onNode(
                hasContentDescription(string(R.string.admin_role_switch, string(R.string.role_editor), "nimali_reads")),
            ).performClick()
        assertEquals(listOf("change:${UserChange.Role(AdminRole.WRITER, granted = true)}"), events)
        // Still off: only the service's answer moves the switch.
        composeRule.onNodeWithTag(AdminUserTags.role(AdminRole.WRITER)).assertIsOff()
    }

    @Test
    fun everySwitchWaitsWhileAChangeSaves() {
        show { User(AdminFixtures.savingWriter) }
        AdminRole.entries.forEach { composeRule.onNodeWithTag(AdminUserTags.role(it)).assertIsNotEnabled() }
        composeRule.onNodeWithTag(AdminUserTags.ENABLED).assertIsNotEnabled()
    }

    @Test
    fun lastAdminRefusalIsShownOnOwnAccount() {
        show { User(AdminFixtures.ownAccountRefused) }
        composeRule.onNodeWithTag(AdminUserTags.OWN_ACCOUNT).assertIsDisplayed()
        composeRule
            .onNodeWithText("The last enabled administrator cannot lose ROLE_ADMIN.")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag(AdminUserTags.role(AdminRole.ADMINISTRATOR)).assertIsOn().assertIsEnabled()
    }

    @Test
    fun disablingAsksFirst() {
        show { User(AdminFixtures.confirmDisable) }
        composeRule.onNodeWithText(string(R.string.admin_confirm_disable_title)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.admin_confirm_disable_body, "nimali_reads")).assertIsDisplayed()
        composeRule.onNodeWithTag(AdminUserTags.CONFIRM).performClick()
        assertEquals(listOf("confirm"), events)
    }

    @Test
    fun missingAccountShowsNotFound() {
        show {
            User(
                UserDetailState(
                    status = PageStatus.ERROR,
                    error = ContentError.NotFound,
                ),
            )
        }
        composeRule.onNodeWithText(string(R.string.admin_user_not_found)).assertIsDisplayed()
    }

    @Test
    fun pendingRequestsCanBeApprovedOrRejectedByName() {
        show { Requests(AdminFixtures.requestsState) }
        composeRule
            .onNode(hasContentDescription(string(R.string.admin_request_approve_for, "nimali_reads")))
            .performClick()
        composeRule
            .onNode(hasContentDescription(string(R.string.admin_request_reject_for, "ruwan")))
            .performClick()
        assertEquals(listOf("approve:7", "reject:8"), events)
    }

    @Test
    fun aRequestOnItsWayCannotBeResolvedTwice() {
        show { Requests(AdminFixtures.requestsBusy) }
        composeRule
            .onNode(
                hasContentDescription(string(R.string.admin_request_approve_for, "ruwan")),
            ).assertIsNotEnabled()
        composeRule
            .onNode(
                hasContentDescription(string(R.string.admin_request_reject_for, "ruwan")),
            ).assertIsNotEnabled()
        composeRule
            .onNode(hasContentDescription(string(R.string.admin_request_approve_for, "nimali_reads")))
            .assertIsEnabled()
    }

    @Test
    fun rejectDialogTakesAnOptionalReason() {
        show { Requests(AdminFixtures.rejectDialog) }
        composeRule.onNodeWithText(string(R.string.admin_request_reject_title, "nimali_reads")).assertIsDisplayed()
        composeRule.onNodeWithText("Please add a writing sample.").assertIsDisplayed()
        composeRule.onNodeWithTag(WriterRequestsTags.SUBMIT).performClick()
        assertEquals(listOf("submit"), events)
    }

    @Test
    fun resolvedRequestsShowTheDecision() {
        show { Requests(AdminFixtures.rejected) }
        composeRule.onNodeWithTag(WriterRequestsTags.MESSAGE).assertIsDisplayed()
        composeRule.onNodeWithText("Please add a writing sample.").assertIsDisplayed()
        composeRule.onAllNodesWithTag(WriterRequestsTags.APPROVE).assertCountEquals(0)
    }

    @Test
    fun emptyPendingListSaysNothingIsWaiting() {
        show { Requests(WriterRequestsState(status = ListStatus.EMPTY)) }
        composeRule.onNodeWithText(string(R.string.admin_requests_none_pending)).assertIsDisplayed()
    }
}
