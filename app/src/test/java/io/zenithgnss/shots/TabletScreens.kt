package io.zenithgnss.shots

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import io.zenithgnss.Receiver
import io.zenithgnss.io.Simulator
import io.zenithgnss.ui.screens.ConfigScreen
import io.zenithgnss.ui.screens.QualityScreen
import io.zenithgnss.ui.screens.SkyScreen
import io.zenithgnss.ui.screens.StatusScreen
import io.zenithgnss.ui.screens.StreamScreen
import io.zenithgnss.ui.theme.K
import io.zenithgnss.ui.theme.ZenithTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w1280dp-h1600dp-mdpi")
class TabletScreens {
    @get:Rule val rule = createComposeRule()

    /** Tablet (wide) layouts, taller than a real screen so whole tabs are visible. */
    @Test fun all() {
        val r = Receiver(ApplicationProvider.getApplicationContext())
        r.connect(Simulator(), demo = true)
        Thread.sleep(45_000)
        var which by androidx.compose.runtime.mutableIntStateOf(0)
        rule.setContent {
            ZenithTheme(true) {
                Box(Modifier.fillMaxSize().background(K.p.bg)) {
                    when (which) {
                        0 -> StatusScreen(r, true); 1 -> SkyScreen(r, true); 2 -> QualityScreen(r, true)
                        3 -> io.zenithgnss.ui.screens.RtkScreen(r, true); 4 -> StreamScreen(r, true)
                        5 -> ConfigScreen(r, true); 6 -> io.zenithgnss.ui.screens.NavigationKeys(r)
                        else -> io.zenithgnss.ui.screens.DiagScreen(r, true)
                    }
                }
            }
        }
        listOf("status", "sky", "quality", "rtk", "streams", "config", "config_nav", "diag").forEachIndexed { i, n ->
            which = i
            rule.waitForIdle()
            Thread.sleep(1500)
            rule.onRoot().captureRoboImage("/mnt/project-files/zenith/screens/tablet/$n.png")
        }
    }
}
