package org.geosurvey.walkway

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Host-rendered views for visual review, not physical-device evidence. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33],qualifiers="w360dp-h740dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GuideVisualTest {
    @get:Rule val compose=createAndroidComposeRule<MainActivity>()
    @Test fun renderIdleAndLocatingScreens() {
        fun save(name: String) {
            // Fresh Android view tree avoids native-render display-list reuse hiding changed footers.
            compose.activityRule.scenario.recreate()
            compose.waitForIdle()
            compose.runOnIdle {
                val view=compose.activity.window.decorView
                val bitmap=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
                view.draw(Canvas(bitmap))
                val file=File("build/reports/screenshots/$name.png");file.parentFile!!.mkdirs()
                file.outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
                bitmap.recycle()
            }
        }
        save("idle")
        compose.runOnIdle {GuideStateStore.state.value=GuideState(running=true,navigating=false)}
        save("locating")
        compose.runOnIdle {
            val route=Route.load(compose.activity)
            val point=route.points[4].let {it.copy(lon=it.lon+.00002)}
            val fix=NavFix(point,10_000_000_000,6.0)
            val matcher=PathProgress()
            matcher.update(route,fix.copy(ns=8_000_000_000),8_000_000_000)
            matcher.update(route,fix.copy(ns=9_000_000_000),9_000_000_000)
            val along=matcher.update(route,fix,fix.ns)
            org.junit.Assert.assertNotNull(along)
            GuideStateStore.state.value=GuideState(running=true,navigating=true,fix=fix,nowNs=fix.ns,
                estimatedAlong=along,cue=guidance(route,fix,fix.ns,true))
        }
        save("guiding-synthetic")
        compose.runOnIdle {GuideStateStore.state.value=GuideStateStore.state.value.copy(internetRequested=true,internetConnected=true,assistanceStatus="Internet connected · using Google-assisted position",source=PositionSource.ASSISTED)}
        save("guiding-connected-synthetic")
        compose.runOnIdle {GuideStateStore.state.value=GuideState()}
    }
}
