package org.geosurvey

import android.Manifest
import android.content.Context
import android.location.LocationManager
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],qualifiers="w360dp-h740dp",application=SurveyApplication::class)
@LooperMode(LooperMode.Mode.PAUSED)
class WalkingUiTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    @Test fun homeSetupAndNavigationUseOrdinaryVisibleActions() {
        ui.onNodeWithText("New survey").assertIsDisplayed().performClick()
        ui.onNodeWithText("Find my starting point").assertIsNotEnabled()
        ui.onNodeWithText("On-screen only (silent)",substring=true).performScrollTo().performClick()
        ui.onNodeWithText("Cancel").performClick()
        ui.onNodeWithText("Places",useUnmergedTree=true).performClick()
        ui.onNodeWithText("Named places").assertIsDisplayed()
        ui.onNodeWithText("Surveys",useUnmergedTree=true).performClick()
        ui.onNodeWithText("Saved surveys").assertIsDisplayed()
    }

    @Test fun preparationFinishRemainsVisibleAcrossPages() {
        val app=ui.activity.application
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION)
        val manager=app.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        shadowOf(manager).setProviderEnabled("gps",true)
        val engine=RecordingEngine.get(app)
        engine.begin(Any(),null,PositionMode.GPS,null) {}
        ui.waitUntil(15000) { engine.walkingStatus.value.walkId>0 }
        ui.waitUntil(15000) { ui.onAllNodesWithText("Finish this attempt").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("Finish this attempt").assertIsDisplayed()
        ui.onNodeWithText("Finding your starting point…").assertIsNotEnabled()
        ui.onNodeWithText("Settings",useUnmergedTree=true).performClick()
        ui.onNodeWithText("Finish this attempt").assertIsDisplayed()
        ui.onNodeWithText("Return to current walk").assertIsDisplayed().performClick()
        ui.onNodeWithText("Finish this attempt").performClick()
        ui.onNodeWithText("Finish and save").assertIsDisplayed().performClick()
        ui.waitUntil(15000) { engine.walkingStatus.value.walkId<0 }
    }
}
