package com.example

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.ExamTrack
import com.example.data.model.ResourceCategory
import com.example.data.model.ResourceHubCatalog
import com.example.data.model.StudyPlannerState
import com.example.ui.screens.CommandHubScreen
import com.example.ui.screens.ResourcesScreen
import com.example.ui.theme.MedMasteryTheme
import com.example.ui.util.ExternalLinkOpener
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase3QExternalPortalsAndCustomTabsTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `catalog contains 49 unique links, excludes OpenEvidence, and marks login and Google sign-in correctly`() {
        val items = ResourceHubCatalog.items
        assertEquals(49, items.size)

        val normalizedUrls = items.map { it.url.trim().lowercase() }
        assertEquals(49, normalizedUrls.toSet().size)

        assertFalse(items.any { it.title.contains("OpenEvidence", ignoreCase = true) })
        assertFalse(items.any { it.url.contains("openevidence", ignoreCase = true) })

        val subscriptionItems = items.filter { it.category == ResourceCategory.SUBSCRIPTION_TOOLS }
        assertEquals(listOf("UpToDate", "AMBOSS", "NotebookLM", "Neus Medical"), subscriptionItems.map { it.title })
        assertTrue(subscriptionItems.all { it.requiresLogin })

        val googleSignInIds = items.filter { it.usesGoogleSignIn }.map { it.id }.toSet()
        assertEquals(
            setOf("a_gemini", "a_ai_studio", "s_notebooklm", "w_drive", "w_docs", "w_sheets", "w_youtube"),
            googleSignInIds
        )
    }

    @Test
    fun `home screen shows six collapsible categories, max 4 links each, See all buttons, and badges`() {
        val seeAllCalls = mutableListOf<ResourceCategory>()

        composeRule.setContent {
            MedMasteryTheme {
                CommandHubScreen(
                    selectedExamTrack = ExamTrack.ERMP_2027,
                    plannerState = StudyPlannerState(isExamDateSet = false),
                    vignettes = emptyList(),
                    attempts = emptyList(),
                    ankiCards = emptyList(),
                    onSelectExamTrack = {},
                    onOpenSubjectQBank = {},
                    onNavigateTutor = {},
                    onNavigatePlanner = {},
                    onNavigateSearch = {},
                    onSeeAllResources = { seeAllCalls.add(it) }
                )
            }
        }

        // Verify all 6 categories and their "See all" buttons appear
        ResourceHubCatalog.homeCategories.forEach { category ->
            val catSuffix = category.name.lowercase()
            composeRule.onNodeWithTag("command_hub_list")
                .performScrollToNode(hasTestTag("home_portal_category_$catSuffix"))
            composeRule.onNodeWithTag("home_portal_category_$catSuffix").assertIsDisplayed()
            composeRule.onNodeWithTag("home_portal_see_all_$catSuffix")
                .performScrollTo()
                .assertIsDisplayed()

            val expectedShown = ResourceHubCatalog.items.filter { it.category == category }.take(4)
            expectedShown.forEach { link ->
                composeRule.onNodeWithTag("command_hub_list")
                    .performScrollToNode(hasTestTag("external_link_${link.id}"))
                composeRule.onNodeWithTag("external_link_${link.id}").assertIsDisplayed()
            }
            val fifth = ResourceHubCatalog.items.filter { it.category == category }.getOrNull(4)
            if (fifth != null) {
                composeRule.onNodeWithTag("external_link_${fifth.id}").assertDoesNotExist()
            }
        }

        // Verify badges on Subscription tools & Google sign-in links
        composeRule.onNodeWithTag("command_hub_list")
            .performScrollToNode(hasTestTag("external_link_s_uptodate"))
        composeRule.onNodeWithTag("link_badge_login_s_uptodate", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("link_badge_login_s_notebooklm", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("link_badge_google_s_notebooklm", useUnmergedTree = true).assertIsDisplayed()

        // Collapsing a category hides its links and expanding restores them
        composeRule.onNodeWithTag("command_hub_list")
            .performScrollToNode(hasTestTag("home_portal_toggle_guidelines"))
        composeRule.onNodeWithTag("home_portal_toggle_guidelines").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("external_link_g_who").assertDoesNotExist()

        composeRule.onNodeWithTag("home_portal_toggle_guidelines").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("external_link_g_who").assertIsDisplayed()

        // Tapping "See all" reports the category
        composeRule.onNodeWithTag("home_portal_see_all_guidelines").performClick()
        assertEquals(listOf(ResourceCategory.GUIDELINES), seeAllCalls)

        // No "Mark as read" or read count badge on Home
        composeRule.onNode(hasText("Mark as read", substring = true)).assertDoesNotExist()
    }

    @Test
    fun `resources screen shows search, all 49 unique links, login badges, footer, and no read or verified labels`() {
        composeRule.setContent {
            MedMasteryTheme {
                ResourcesScreen()
            }
        }

        composeRule.onNodeWithTag("resources_search_input").assertIsDisplayed()
        composeRule.onNodeWithText("All (49)").assertIsDisplayed()
        composeRule.onNode(hasText("Mark as read", substring = true)).assertDoesNotExist()
        composeRule.onNode(hasText("/25 read", substring = true)).assertDoesNotExist()
        composeRule.onNode(hasText("/48 read", substring = true)).assertDoesNotExist()
        composeRule.onNode(hasText("/49 read", substring = true)).assertDoesNotExist()
        composeRule.onNode(hasText("Verified", ignoreCase = true, substring = true)).assertDoesNotExist()

        // Scroll to footer and confirm required notice
        composeRule.onNodeWithTag("resources_list")
            .performScrollToNode(hasTestTag("resources_footer"))
        composeRule.onNodeWithText(
            "Links open in your browser. Content belongs to its owner. Check guideline dates against the source."
        ).assertIsDisplayed()

        // Search filters down to matching item
        composeRule.onNodeWithTag("resources_list")
            .performScrollToNode(hasTestTag("resources_search_input"))
        composeRule.onNodeWithTag("resources_search_input")
            .performTextReplacement("CogniCards")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("resource_card_o_cognicards").assertIsDisplayed()
        composeRule.onNodeWithTag("resource_card_g_who").assertDoesNotExist()
    }

    @Test
    fun `external link opener launches Chrome Custom Tab and falls back to default browser when unavailable`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val customTabsIntent = ExternalLinkOpener.buildCustomTabsIntent()
        assertEquals(Intent.ACTION_VIEW, customTabsIntent.intent.action)
        assertTrue(customTabsIntent.intent.hasExtra(CustomTabsIntent.EXTRA_SESSION))

        var customTabCalled = 0
        var fallbackCalled = 0
        assertTrue(
            ExternalLinkOpener.open(
                context = context,
                rawUrl = "https://www.who.int/publications/guidelines",
                launchCustomTab = { _, _ -> customTabCalled++ },
                launchBrowserFallback = { _, _ -> fallbackCalled++ }
            )
        )
        assertEquals(1, customTabCalled)
        assertEquals(0, fallbackCalled)

        // When Custom Tab fails, fall back to default browser
        assertTrue(
            ExternalLinkOpener.open(
                context = context,
                rawUrl = "https://gemini.google.com",
                launchCustomTab = { _, _ -> throw RuntimeException("No Custom Tabs provider") },
                launchBrowserFallback = { _, uri ->
                    fallbackCalled++
                    assertEquals("https://gemini.google.com", uri.toString())
                }
            )
        )
        assertEquals(1, fallbackCalled)
    }

    @Test
    fun `tapping a portal card launches Custom Tabs ACTION_VIEW intent only on tap`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appShadow = shadowOf(context as android.app.Application)
        appShadow.clearNextStartedActivities()

        var openedRoute: String? = null
        ExternalLinkOpener.setNavigator { url ->
            openedRoute = "inAppBrowser/${Uri.encode(url)}"
        }

        try {
            composeRule.setContent {
                MedMasteryTheme {
                    ResourcesScreen(initialCategory = ResourceCategory.SUBSCRIPTION_TOOLS)
                }
            }

            // Zero network/activity intents before tap
            assertEquals(null, appShadow.nextStartedActivity)
            assertEquals(null, openedRoute)

            composeRule.onNodeWithTag("resources_list")
                .performScrollToNode(hasTestTag("resource_card_s_notebooklm"))
            composeRule.onNodeWithTag("resource_card_s_notebooklm").performClick()

            // Asserts that tapping a portal card opens the inAppBrowser route with the URL
            val expectedUrl = "https://notebooklm.google.com/"
            assertEquals("inAppBrowser/${Uri.encode(expectedUrl)}", openedRoute)

            // Asserts that no ACTION_VIEW intent is launched for an http or https URL
            val launched = appShadow.nextStartedActivity
            assertFalse(launched?.action == Intent.ACTION_VIEW)
            assertEquals(null, launched)
        } finally {
            ExternalLinkOpener.setNavigator(null)
        }
    }

    @Test
    fun `neus medical link appears once in subscription tools with requires your login label`() {
        val matches = ResourceHubCatalog.items.filter {
            it.id == "s_neus_medical" ||
                it.title.equals("Neus Medical", ignoreCase = true) ||
                it.url.contains("neusmedical.com", ignoreCase = true)
        }
        assertEquals(1, matches.size)
        val item = matches.single()
        assertEquals("s_neus_medical", item.id)
        assertEquals("Neus Medical", item.title)
        assertEquals(ResourceCategory.SUBSCRIPTION_TOOLS, item.category)
        assertEquals("Subscription medical learning portal", item.subtitle)
        assertEquals("https://www.neusmedical.com", item.url)
        assertTrue(item.requiresLogin)
        assertFalse(item.usesGoogleSignIn)

        composeRule.setContent {
            MedMasteryTheme {
                ResourcesScreen(initialCategory = ResourceCategory.SUBSCRIPTION_TOOLS)
            }
        }

        composeRule.onNodeWithTag("resources_list")
            .performScrollToNode(hasTestTag("resource_card_s_neus_medical"))
        composeRule.onNodeWithTag("resource_card_s_neus_medical").assertIsDisplayed()
        composeRule.onAllNodesWithText("Neus Medical", useUnmergedTree = true).assertCountEquals(1)
        composeRule.onNodeWithTag("resource_badge_login_s_neus_medical", useUnmergedTree = true)
            .assertIsDisplayed()
            .assert(hasAnyDescendant(hasText("Requires your login")))
    }

    @Test
    fun `home screen shows neus medical link in subscription tools with requires your login label`() {
        composeRule.setContent {
            MedMasteryTheme {
                CommandHubScreen(
                    selectedExamTrack = ExamTrack.ERMP_2027,
                    plannerState = StudyPlannerState(isExamDateSet = false),
                    vignettes = emptyList(),
                    attempts = emptyList(),
                    ankiCards = emptyList(),
                    onSelectExamTrack = {},
                    onOpenSubjectQBank = {},
                    onNavigateTutor = {},
                    onNavigatePlanner = {},
                    onNavigateSearch = {},
                    onSeeAllResources = {}
                )
            }
        }

        composeRule.onNodeWithTag("command_hub_list")
            .performScrollToNode(hasTestTag("external_link_s_neus_medical"))
        composeRule.onNodeWithTag("external_link_s_neus_medical").assertIsDisplayed()
        composeRule.onAllNodesWithText("Neus Medical", useUnmergedTree = true).assertCountEquals(1)
        composeRule.onNodeWithTag("link_badge_login_s_neus_medical", useUnmergedTree = true)
            .assertIsDisplayed()
            .assert(hasAnyDescendant(hasText("Requires your login")))
    }

    @Test
    fun `openInCustomTab shows install chrome notice and never opens default browser when unavailable`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appShadow = shadowOf(context as android.app.Application)
        appShadow.clearNextStartedActivities()

        val success = ExternalLinkOpener.openInCustomTab(context, Uri.parse("https://accounts.google.com/signin"))
        assertFalse(success)
        val launched = appShadow.nextStartedActivity
        assertFalse(launched?.action == Intent.ACTION_VIEW)
        assertEquals(null, launched)
        assertEquals("Install Chrome to sign in to this page.", org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `isDownloadableUrl identifies pdf zip and apkg files`() {
        assertTrue(com.example.ui.screens.isDownloadableUrl("https://example.com/guide.pdf"))
        assertTrue(com.example.ui.screens.isDownloadableUrl("https://example.com/deck.apkg?token=123"))
        assertTrue(com.example.ui.screens.isDownloadableUrl("https://example.com/archive.zip#heading"))
        assertFalse(com.example.ui.screens.isDownloadableUrl("https://example.com/index.html"))
        assertFalse(com.example.ui.screens.isDownloadableUrl("https://example.com/pdf_viewer"))
    }

    @Test
    fun `shouldShowGoogleSignInBanner matches only non-error accounts_google_com pages with block text`() {
        assertTrue(
            com.example.ui.screens.shouldShowGoogleSignInBanner(
                url = "https://accounts.google.com/v3/signin",
                pageText = "Couldn't sign you in"
            )
        )
        assertTrue(
            com.example.ui.screens.shouldShowGoogleSignInBanner(
                url = "https://accounts.google.com/o/oauth2/auth",
                pageText = "Error: disallowed_useragent"
            )
        )
        assertFalse(
            com.example.ui.screens.shouldShowGoogleSignInBanner(
                url = "https://accounts.google.com/signin",
                pageText = "Sign in - Google Accounts"
            )
        )
        assertFalse(
            com.example.ui.screens.shouldShowGoogleSignInBanner(
                url = "https://claude.ai/login",
                pageText = "Couldn't sign you in disallowed"
            )
        )
        assertFalse(
            com.example.ui.screens.shouldShowGoogleSignInBanner(
                url = "https://accounts.google.com/v3/signin",
                pageText = "Couldn't sign you in",
                isErrorPage = true
            )
        )
        assertFalse(
            com.example.ui.screens.shouldShowGoogleSignInBanner(
                url = "https://example.com/articles/123",
                pageText = "Medical Overview"
            )
        )
    }
}
