package uback.rodvieirasilva.github.io.e2e

import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import uback.rodvieirasilva.github.io.ui.TestKeys
import uback.rodvieirasilva.github.io.MainActivity

/** Compose UI smoke test: the native screens render and navigate. */
@RunWith(AndroidJUnit4::class)
class HomeUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun showsSourceTreeAndNavigation() {
        compose.onNodeWithTag(TestKeys.SOURCE_TREE).assertExists()
        compose.onNodeWithTag(TestKeys.sourceRow("camera")).assertExists()
        compose.onNodeWithText("Backup").assertExists()
        compose.onNodeWithText("Settings").assertExists()
    }

    @Test
    fun collapsesAndExpandsASourceGroup() {
        compose.onNodeWithTag(TestKeys.sourceRow("camera.raw")).assertExists()
        compose.onNodeWithTag(TestKeys.sourceChevron("camera")).performClick()
        compose.onNodeWithTag(TestKeys.sourceRow("camera.raw")).assertDoesNotExist()
        compose.onNodeWithTag(TestKeys.sourceChevron("camera")).performClick()
        compose.onNodeWithTag(TestKeys.sourceRow("camera.raw")).assertExists()
    }

    @Test
    fun opensSettings() {
        compose.onNodeWithText("Settings").performClick()
        compose.onNodeWithText("DEVICE").assertExists()
        compose.onNodeWithText("DESTINATIONS").assertExists()
    }

    @Test
    fun togglesADestination() {
        compose.onNodeWithText("Settings").performClick()
        val switch = TestKeys.destinationEnabled("primary")
        compose.onNodeWithTag(switch).performScrollTo().assertIsOn().performClick().assertIsOff()
        compose.onNodeWithTag(switch).performClick().assertIsOn()
        compose.onNodeWithTag(TestKeys.ADD_DESTINATION).assertExists()
    }

    @Test
    fun addsAndRemovesAScheduleWindow() {
        compose.onNodeWithText("Settings").performClick()
        compose.onNodeWithTag(TestKeys.ADD_SCHEDULE).performScrollTo().performClick()
        compose.onNodeWithTag(TestKeys.scheduleWindow("s1")).performScrollTo().assertExists()
        compose.onNodeWithTag(TestKeys.scheduleRemove("s1")).performScrollTo().performClick()
        compose.onNodeWithTag(TestKeys.scheduleWindow("s1")).assertDoesNotExist()
    }

    @Test
    fun togglesAutomationGatesAndShowsHistory() {
        compose.onNodeWithText("Settings").performClick()
        val wifi = TestKeys.WIFI_ONLY
        compose.onNodeWithTag(wifi).performScrollTo().assertIsOn().performClick().assertIsOff()
        compose.onNodeWithTag(wifi).performClick().assertIsOn()
        compose.onNodeWithText("Logs").performClick()
        compose.onNodeWithText("BACKUP HISTORY").assertExists()
    }

    @Test
    fun changesSnapshotRetention() {
        compose.onNodeWithText("Settings").performClick()
        val field = TestKeys.retentionField("other")
        compose.onNodeWithTag(field).performScrollTo().performClick()
        compose.onNodeWithTag(TestKeys.retentionOption("other", 20)).performClick()
        compose.onNodeWithTag(field).assertTextContains("Keep 20")
        // Restore the default ("All") so the test leaves no state behind.
        compose.onNodeWithTag(field).performClick()
        compose.onNodeWithTag(TestKeys.retentionOption("other", 0)).performClick()
    }
}
