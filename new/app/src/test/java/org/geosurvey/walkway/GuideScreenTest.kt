package org.geosurvey.walkway

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.After
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import android.Manifest
import android.location.LocationManager

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33],qualifiers="w360dp-h740dp")
class GuideScreenTest {
    @get:Rule val compose=createAndroidComposeRule<MainActivity>()
    @After fun resetState() { GuideStateStore.state.value=GuideState() }
    @Test fun findMeStartsLocationWithoutStartingDirections() {
        val app=RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(app.getSystemService(LocationManager::class.java)).setProviderEnabled(LocationManager.GPS_PROVIDER,true)
        compose.onNodeWithText("Find me").assertIsDisplayed().performClick()
        val intent=shadowOf(app).nextStartedService
        assertEquals("LOCATE",intent.action)
        assertEquals("GPS",intent.getStringExtra("source"))
    }
    @Test fun locationPreviewStillAllowsChoosingAPathAndStoppingLocation() {
        compose.runOnIdle { GuideStateStore.state.value=GuideState(running=true,navigating=false) }
        compose.onNodeWithText("Dirt shortcut").assertIsEnabled().performClick()
        compose.onNodeWithText("Dirt shortcut · offline").assertExists()
        compose.onNodeWithText("Stop location").assertIsDisplayed()
        compose.onNodeWithText("Guide me to B").assertIsDisplayed()
        compose.onNodeWithText("Finish guidance").assertDoesNotExist()
    }
    @Test fun currentPositionAwayFromRouteIsStillDescribedAsCurrent() {
        compose.runOnIdle { GuideStateStore.state.value=GuideState(running=true,navigating=false,nowNs=10_000_000_000,
            fix=NavFix(GeoPoint(9.5,42.1),10_000_000_000,8.0)) }
        compose.onNodeWithText("Your location is on the map").assertExists()
        compose.onNodeWithContentDescription("Blue dot is your phone's reported position.",substring=true).assertExists()
        compose.onNodeWithText("Me").assertIsEnabled()
    }
    @Test fun selectingEitherEndpointChangesExplicitStartAction() {
        compose.onNodeWithText("Guide me to B").assertIsDisplayed()
        compose.onNodeWithText("To end A",substring=true).performScrollTo().performClick()
        compose.onNodeWithText("Guide me to A").assertIsDisplayed().assertHasClickAction()
        assertFalse(GuideStateStore.state.value.running)
    }
    @Test fun shortcutSelectionSendsItsIdentityToTheService() {
        val app=RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(app.getSystemService(LocationManager::class.java)).setProviderEnabled(LocationManager.GPS_PROVIDER,true)
        compose.onNodeWithText("Dirt shortcut").performClick()
        compose.onNodeWithText("Dirt shortcut · offline").assertExists()
        compose.onNodeWithText("Guide me to B").performClick()
        val intent=shadowOf(app).nextStartedService
        assertEquals(PathCatalog.shortcut.id,intent.getStringExtra("routeId"))
        assertTrue(intent.getBooleanExtra("toB",false))
    }
    @Test fun runningShortcutCannotSilentlySwitchToCoveredPath() {
        compose.runOnIdle { GuideStateStore.state.value=GuideState(running=true,routeId=PathCatalog.shortcut.id) }
        compose.onNodeWithText("Dirt shortcut · offline").assertExists()
        compose.onNodeWithText("Covered walkway").assertDoesNotExist()
        compose.onNodeWithText("Finish guidance").assertIsDisplayed()
        compose.runOnIdle { GuideStateStore.state.value=GuideState() }
    }
    @Test fun finishStaysVisibleAndUncertainLocationHasNoDistance() {
        compose.runOnIdle { GuideStateStore.state.value=GuideState(running=true,cue=Guidance(GuideKind.LOST,"Location updates have stopped","Wait on the walkway")) }
        compose.onNodeWithText("Finish guidance").assertIsDisplayed().performClick()
        assertEquals("STOP",shadowOf(RuntimeEnvironment.getApplication()).nextStartedService.action)
        compose.onNodeWithText("Location updates have stopped").assertExists()
        compose.onAllNodesWithText("along the path",substring=true).assertCountEquals(0)
        compose.runOnIdle { GuideStateStore.state.value=GuideState() }
    }
    @Test fun internetIsOptInAndCanBeTurnedOffDuringGuidance() {
        val app=RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(app.getSystemService(LocationManager::class.java)).setProviderEnabled(LocationManager.GPS_PROVIDER,true)
        compose.onNodeWithContentDescription("Internet assistance").assertIsOff().performScrollTo().performClick()
        val start=shadowOf(app).nextStartedService
        assertEquals("LOCATE",start.action);assertEquals("ASSISTED",start.getStringExtra("source"))
        compose.runOnIdle {GuideStateStore.state.value=GuideState(running=true,internetRequested=true,internetConnected=true,assistanceStatus="Internet connected · GPS continues while Google is checked")}
        compose.onNodeWithText("● Blue ring: internet connected. This does not mean accurate GPS.").assertExists()
        compose.onNodeWithText("Finish guidance").assertIsDisplayed()
        compose.onNodeWithContentDescription("Internet assistance").assertIsOn().performClick()
        val change=shadowOf(app).nextStartedService
        assertEquals("ASSISTANCE",change.action);assertFalse(change.getBooleanExtra("enabled",true))
    }

    @Test fun unusableReadingsAreExplainedWithoutClaimingThePhoneStoppedSending() {
        compose.runOnIdle {GuideStateStore.state.value=GuideState(running=true,navigating=false,lastReceiptNs=10_000_000_000,nowNs=10_000_000_000,selectionReason="REPORTED_RADIUS_OVER_50M")}
        compose.onNodeWithText("Waiting for a clearer position").assertExists()
        compose.onNodeWithText("Your phone is sending readings that are not suitable yet.",substring=true).assertExists()
        compose.onNodeWithText("Stop location").assertIsDisplayed()
    }

}
