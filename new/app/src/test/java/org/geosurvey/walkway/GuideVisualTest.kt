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
        save("campus-idle")
        compose.runOnIdle {GuideStateStore.state.value=GuideState(running=true,status="Following you",network="Online · Connected",fix=NavFix(GeoPoint(9.4216,42.0333),1,5.0),nowNs=1)}
        save("campus-online")
        compose.runOnIdle {GuideStateStore.state.value=GuideState()}
    }
}
