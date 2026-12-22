package io.zenithgnss.shots

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.collectAsState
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
@Config(sdk = [34], qualifiers = "w411dp-h1500dp-xxhdpi")
class Screens {
    @get:Rule val rule = createComposeRule()

    @Test fun all() {
        val r = Receiver(ApplicationProvider.getApplicationContext())
        r.connect(Simulator(), demo = true)
        Thread.sleep(45_000)
        var which by androidx.compose.runtime.mutableIntStateOf(0)
        var dark by androidx.compose.runtime.mutableStateOf(true)
        rule.setContent {
            ZenithTheme(dark) {
                Box(Modifier.fillMaxSize().background(K.p.bg)) {
                    when (which) {
                        0 -> StatusScreen(r, false); 1 -> SkyScreen(r, false); 2 -> QualityScreen(r, false)
                        3 -> ConfigScreen(r, false); 4 -> StreamScreen(r, false)
                        5 -> io.zenithgnss.ui.screens.FirmwareSection(r, r.config.collectAsState().value)
                        6 -> io.zenithgnss.ui.screens.FlashScreen(r.flasher, io.zenithgnss.FlashState(
                            phase = io.zenithgnss.FlashPhase.FLASHING, imageName = "UBX_F9_100_HPG151_ZED_F9P.bin",
                            imageInfo = "HPG 1.51 · ZED_F9P · 1013 KiB · MD5 8c1d2b4e…", stage = io.zenithgnss.core.fw.FwStage.ERASE_WRITE,
                            message = "Writing", done = 1288, total = 1980,
                            log = listOf("Running: EXT CORE 1.00 (a0e0e0) HPG 1.32", "ROM CRC 0x118B2060", "Entering safeboot (the receiver resets into its ROM)",
                                "Waiting for the receiver to come back on USB", "Back: /dev/bus/usb/001/007 1546:01A9", "Now running: ROM CORE 1.00 (59842)",
                                "Reading the flash chip", "Flash 0xEF 0x4016 (SPI_W25): 256 × 4096 bytes", "The ROM NAKed the FIS: going on, as u-blox's tool does", "Writing"),
                        ))
                        7 -> io.zenithgnss.ui.screens.RtkScreen(r, false)
                        8 -> io.zenithgnss.ui.screens.NavigationKeys(r)
                        9 -> io.zenithgnss.ui.screens.HelpScreen(r) {}
                        else -> io.zenithgnss.ui.screens.DiagScreen(r, false)
                    }
                }
            }
        }
        listOf("status", "sky", "quality", "config", "streams", "firmware", "flashing", "rtk", "config_nav", "help", "diag").forEachIndexed { i, n ->
            which = i
            rule.waitForIdle()
            Thread.sleep(1500)
            rule.onRoot().captureRoboImage("/mnt/project-files/zenith/screens/$n.png")
        }
        dark = false; which = 0
        rule.waitForIdle(); Thread.sleep(500)
        rule.onRoot().captureRoboImage("/mnt/project-files/zenith/screens/status_day.png")
    }
}
