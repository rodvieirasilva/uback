package uback.rodvieirasilva.github.io

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Compose UI smoke test: the native screens render and navigate. */
@RunWith(AndroidJUnit4::class)
class HomeUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun showsSourceTreeAndNavigation() {
        compose.onNodeWithText("MEDIA SOURCES").assertExists()
        compose.onNodeWithText("Camera").assertExists()
        compose.onNodeWithText("Backup").assertExists()
        compose.onNodeWithText("Settings").assertExists()
    }

    @Test
    fun opensSettings() {
        compose.onNodeWithText("Settings").performClick()
        compose.onNodeWithText("DESTINATION").assertExists()
        compose.onNodeWithText("CHAT APPS & DEVICE").assertExists()
    }
}
