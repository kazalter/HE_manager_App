package com.hemanager.mobile.player

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.SystemClock
import android.provider.Settings
import android.view.OrientationEventListener
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Real Activity/configuration checks; id=0 never binds media or writes playback progress. */
@androidx.annotation.OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class PlayerOrientationActivityTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private var player: PlayerActivity? = null
    private var originalAutoRotate: String? = null
    private var savedAutoRotate = false

    @Before fun launchEmptyIsolatedPlayer() {
        check(context.packageName == "com.hemanager.mobile.uitest") {
            "Orientation tests must never launch the real player"
        }
        originalAutoRotate = Settings.System.getString(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION)
        savedAutoRotate = true
        setAutoRotate(true)
        player = instrumentation.startActivitySync(Intent().setClassName(context.packageName,
            "com.hemanager.mobile.player.PlayerActivity")
            .putExtra("id", 0).putExtra("server_url", "http://127.0.0.1:18010")
            .putExtra("token", "qa-token").putExtra("title", "QA orientation")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as PlayerActivity
        instrumentation.waitForIdleSync()
        instrumentation.runOnMainSync {
            val current = checkNotNull(player)
            // The device stays on the desk; inject samples into the same path as the hardware.
            val sensor = PlayerActivity::class.java.getDeclaredField("orientationSensor").apply { isAccessible = true }
            (sensor.get(current) as? OrientationEventListener)?.disable()
            current.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            current.onPhysicalOrientation(0)
        }
        assertAxis(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, Configuration.ORIENTATION_PORTRAIT)
    }

    @After fun restoreRotationSetting() {
        if (context.packageName != "com.hemanager.mobile.uitest") return
        try {
            instrumentation.runOnMainSync { player?.finish() }
            instrumentation.waitForIdleSync()
        } finally {
            if (savedAutoRotate) {
                val original = originalAutoRotate
                device.executeShellCommand(if (original == null) "settings delete system accelerometer_rotation"
                    else "settings put system accelerometer_rotation $original")
            }
        }
    }

    @Test fun fullscreenDoesNotReverseWhenThePhoneCatchesUp() {
        tapFullscreen("全屏")
        assertAxis(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, Configuration.ORIENTATION_LANDSCAPE)
        sampleAndSettle(90)
        assertAxis(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, Configuration.ORIENTATION_LANDSCAPE)
        sampleAndSettle(0)
        assertAxis(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, Configuration.ORIENTATION_PORTRAIT)
        tapFullscreen("全屏")
        sampleAndSettle(90)
        assertAxis(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, Configuration.ORIENTATION_LANDSCAPE)
        device.pressBack()
        assertAxis(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, Configuration.ORIENTATION_PORTRAIT)
        assertRetainedActivity()
    }

    @Test fun exitingFullscreenWaitsForPortraitAndRespectsSystemRotationLock() {
        tapFullscreen("全屏")
        assertAxis(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, Configuration.ORIENTATION_LANDSCAPE)
        sampleAndSettle(90)

        tapFullscreen("退出全屏")
        sampleAndSettle(90)
        assertAxis(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, Configuration.ORIENTATION_PORTRAIT)
        // Manual portrait wins while the user is still holding the phone sideways.
        sampleAndSettle(0)
        sampleAndSettle(90)
        assertAxis(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, Configuration.ORIENTATION_LANDSCAPE)

        setAutoRotate(false)
        sampleAndSettle(0)
        assertAxis(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, Configuration.ORIENTATION_LANDSCAPE)
        tapFullscreen("退出全屏")
        sampleAndSettle(90)
        assertAxis(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, Configuration.ORIENTATION_PORTRAIT)
        assertRetainedActivity()
    }

    private fun setAutoRotate(enabled: Boolean) {
        val value = if (enabled) 1 else 0
        device.executeShellCommand("settings put system accelerometer_rotation $value")
        assertEquals(value, Settings.System.getInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, -1))
    }

    private fun sampleAndSettle(angle: Int) {
        instrumentation.runOnMainSync { checkNotNull(player).onPhysicalOrientation(angle) }
        SystemClock.sleep(400) // Exercise the Activity's actual 300 ms Handler, not a fake clock.
    }

    private fun tapFullscreen(description: String) {
        var button = device.wait(Until.findObject(By.desc(description)), 2_000)
        if (button == null) {
            val portrait = device.displayHeight > device.displayWidth
            device.click(device.displayWidth / 2, if (portrait) device.displayWidth * 9 / 32 else device.displayHeight / 2)
            button = device.wait(Until.findObject(By.desc(description)), 5_000)
        }
        checkNotNull(button) { "Fullscreen control missing: $description" }.click()
        device.waitForIdle(500)
    }

    private fun assertAxis(requested: Int, configuration: Int) {
        var actualRequest = Int.MIN_VALUE
        var actualConfiguration = Int.MIN_VALUE
        val deadline = SystemClock.uptimeMillis() + 6_000
        do {
            instrumentation.runOnMainSync {
                actualRequest = checkNotNull(player).requestedOrientation
                actualConfiguration = checkNotNull(player).resources.configuration.orientation
            }
            if (actualRequest == requested && actualConfiguration == configuration) return
            SystemClock.sleep(100)
        } while (SystemClock.uptimeMillis() < deadline)
        device.takeScreenshot(java.io.File(context.filesDir, "player-orientation-failure.png"))
        assertEquals("Requested orientation reversed", requested, actualRequest)
        assertEquals("Activity configuration did not follow the target", configuration, actualConfiguration)
    }

    private fun assertRetainedActivity() {
        instrumentation.runOnMainSync {
            assertSame("Rotation recreated the player instead of retaining playback", player,
                ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                    .firstOrNull { it is PlayerActivity })
        }
    }
}
