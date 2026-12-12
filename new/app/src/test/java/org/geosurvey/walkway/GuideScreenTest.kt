package org.geosurvey.walkway
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
@RunWith(RobolectricTestRunner::class) @Config(sdk=[33])
class GuideScreenTest{
 @get:Rule val ui=createAndroidComposeRule<MainActivity>()
 @After fun reset(){GuideStateStore.state.value=GuideState()}
 @Test fun explicitModes(){ui.onNodeWithText("Online (Google Fused)").assertExists();ui.onNodeWithText("Offline (Phone GPS)").assertExists();ui.onNodeWithText("Guide me",substring=true).assertDoesNotExist()}
 @Test fun walkingControls(){ui.runOnIdle{GuideStateStore.state.value=GuideState(running=true,status="Following you",network="Online · Connected")};listOf("Me","Stop","Mark","Following you","Online · Connected").forEach{ui.onNodeWithText(it).assertExists()}}
}