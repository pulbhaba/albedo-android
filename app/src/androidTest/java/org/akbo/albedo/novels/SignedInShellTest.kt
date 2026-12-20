package org.akbo.albedo.novels

import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.akbo.albedo.novels.domain.AppArea
import org.akbo.albedo.novels.ui.signedin.FORBIDDEN_TAG
import org.akbo.albedo.novels.ui.signedin.SignedInShell
import org.akbo.albedo.novels.ui.signedin.openArea
import org.akbo.albedo.novels.ui.theme.AlbedoTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SignedInShellTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private lateinit var navController: NavHostController

    private fun showShell(roles: Set<String>) {
        composeRule.setContent {
            AlbedoTheme {
                navController = rememberNavController()
                SignedInShell(roles = roles, navController = navController) { area, _ ->
                    Text("content:${area.name}")
                }
            }
        }
    }

    @Test
    fun aReaderStartsOnNovelsAndSeesOnlyReaderAreas() {
        showShell(Fixtures.reader)

        composeRule.onNodeWithText("content:NOVELS").assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.area_library)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.area_become_writer_short)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.area_account)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.area_my_novels)).assertDoesNotExist()
        composeRule.onNodeWithText(context.getString(R.string.area_admin)).assertDoesNotExist()
    }

    @Test
    fun anEditorStartsOnMyNovels() {
        showShell(Fixtures.editor)

        composeRule.onNodeWithText("content:MY_NOVELS").assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.area_novels)).assertDoesNotExist()
    }

    @Test
    fun navigatingToAnAreaTheRolesDoNotAllowShowsTheForbiddenState() {
        showShell(Fixtures.reader)

        composeRule.runOnIdle { navController.openArea(AppArea.ADMIN) }

        composeRule.onNodeWithTag(FORBIDDEN_TAG).assertIsDisplayed()
        composeRule.onNodeWithText("content:ADMIN").assertDoesNotExist()
        assertTrue(navController.currentDestination?.route == "area/ADMIN")
    }
}
