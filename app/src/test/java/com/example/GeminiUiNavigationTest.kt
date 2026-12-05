package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.manager.PythonBridgeManagerImpl
import com.example.manager.VisionManagerImpl
import com.example.manager.VoiceManagerImpl
import com.example.ui.theme.MyApplicationTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GeminiUiNavigationTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun geminiUi_hidesGalleryTab_andNavigatesAllTabsFromMenuDrawer() {
        assertTrue(AetherTab.values().none { it.name == "GALLERY" })
        assertEquals(9, AetherTab.values().size)

        val context = ApplicationProvider.getApplicationContext<Context>()
        LocalKnowledgeLibrary.init(context)
        val database = com.example.db.AppDatabase.getDatabase(context)
        val repository = com.example.db.MessageRepository(database.messageDao())
        val viewModel = ChatViewModel(
            context = context,
            voiceManager = VoiceManagerImpl(context),
            visionManager = VisionManagerImpl(context),
            pythonBridgeManager = PythonBridgeManagerImpl(context),
            repository = repository
        )

        composeTestRule.setContent {
            MyApplicationTheme {
                AetherAppScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        // Simplified composer and menu button are visible
        composeTestRule.onNodeWithTag("menu_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("message_input").assertIsDisplayed()
        composeTestRule.onNodeWithTag("clip_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("mic_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("live_button").assertIsDisplayed()

        // Open Menu Drawer
        composeTestRule.onNodeWithTag("menu_button").performClick()
        composeTestRule.waitForIdle()

        // Verify all active modules are in menu and Gallery is absent
        composeTestRule.onNodeWithTag("menu_tab_chat").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("menu_tab_mind").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("menu_tab_veritas").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("menu_tab_agents").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("menu_tab_operations").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("menu_tab_improvements").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("menu_tab_vision").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("menu_tab_devices").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("menu_tab_system").performScrollTo().assertIsDisplayed()
        assertEquals(0, composeTestRule.onAllNodesWithTag("menu_tab_gallery").fetchSemanticsNodes().size)

        // Navigate to MIND module
        composeTestRule.onNodeWithTag("menu_tab_mind").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(AetherTab.MIND, viewModel.activeTab.value)
        composeTestRule.onNodeWithTag("topbar_title").assertIsDisplayed().assertTextEquals("Mente")
        composeTestRule.onNodeWithTag("back_to_chat_button").assertIsDisplayed()

        // Quick return to Chat
        composeTestRule.onNodeWithTag("back_to_chat_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(AetherTab.CHAT, viewModel.activeTab.value)
        composeTestRule.onNodeWithTag("topbar_title").assertIsDisplayed().assertTextEquals("AETHER")
        composeTestRule.onNodeWithTag("message_input").assertIsDisplayed()
    }
}
