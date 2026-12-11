package com.hemanager.mobile.player

import android.app.Activity
import android.content.Intent
import android.os.SystemClock
import android.view.OrientationEventListener
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Works when a tablet window ignores Activity orientation requests; no system settings change. */
@androidx.annotation.OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class TabletPlayerFullscreenTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private var player: PlayerActivity? = null
    private var launchHost: Activity? = null
    private var originalIdleTimeout: Long? = null

    @Before fun launchIsolatedTabletPlayerWithoutWaitingForIdle() {
        check(context.packageName == "com.hemanager.mobile.uitest") {
            "Tablet player tests must never launch the real app"
        }
        assumeTrue("This regression targets tablet windows",
            context.resources.configuration.smallestScreenWidthDp >= 600)
        originalIdleTimeout = Configurator.getInstance().waitForIdleTimeout
        Configurator.getInstance().waitForIdleTimeout = 0
        // MIUI denies starts from the background test runner. Bring the exported host forward,
        // then let that foreground Activity launch its private player without exporting it.
        var previous: PlayerActivity? = null
        var previousHost: Activity? = null
        instrumentation.runOnMainSync {
            previous = resumedPlayer()
            previousHost = resumedMainActivity()
        }
        val output = device.executeShellCommand("am start -n ${context.packageName}/com.hemanager.mobile.MainActivity -f 0x10008000")
        if (output.contains("Error", ignoreCase = true)) failUi("Could not launch isolated foreground host: $output")
        launchHost = awaitMainActivity(previousHost)
        instrumentation.runOnMainSync {
            // An empty id keeps ExoPlayer unbound and cannot save progress to any media record.
            checkNotNull(launchHost).startActivity(Intent().setClassName(context.packageName,
                "com.hemanager.mobile.player.PlayerActivity")
                .putExtra("id", 0).putExtra("server_url", "http://127.0.0.1:18010")
                .putExtra("token", "qa-token").putExtra("title", "QA tablet player"))
        }
        player = awaitPlayer(previous)
        disablePhysicalSensor(checkNotNull(player))
        ensureEmbedded()
    }

    @After fun finishIsolatedPlayer() {
        if (context.packageName != "com.hemanager.mobile.uitest") return
        try {
            instrumentation.runOnMainSync { player?.finish(); launchHost?.finish() }
        } finally {
            originalIdleTimeout?.let { Configurator.getInstance().waitForIdleTimeout = it }
        }
    }

    @Test fun tabletButtonsAndBackExitLogicalFullscreenBeforeClosingPlayer() {
        val initial = checkNotNull(player)
        tapControl("全屏")
        awaitLayout(fullscreen = true)
        tapControl("退出全屏")
        awaitLayout(fullscreen = false)
        assertRetained(initial)

        tapControl("全屏")
        awaitLayout(fullscreen = true)
        device.pressBack()
        awaitLayout(fullscreen = false)
        instrumentation.runOnMainSync {
            assertFalse("First Back finished the player instead of exiting fullscreen", initial.isFinishing)
        }
        assertRetained(initial)
        device.pressBack()
        val deadline = SystemClock.uptimeMillis() + 10_000
        do {
            var resumed: PlayerActivity? = null
            instrumentation.runOnMainSync { resumed = resumedPlayer() }
            if (resumed == null) return
            SystemClock.sleep(100)
        } while (SystemClock.uptimeMillis() < deadline)
        failUi("Second Back did not close the embedded tablet player")
    }

    @Test fun embeddedAndFullscreenLayoutsSurviveActivityRecreation() {
        awaitLayout(fullscreen = false)
        recreatePlayer()
        awaitLayout(fullscreen = false)

        tapControl("全屏")
        awaitLayout(fullscreen = true)
        recreatePlayer()
        awaitLayout(fullscreen = true)
        tapControl("退出全屏")
        awaitLayout(fullscreen = false)
    }

    private fun ensureEmbedded() {
        val deadline = SystemClock.uptimeMillis() + 10_000
        do {
            if (device.hasObject(By.desc(EMBEDDED))) return
            if (device.hasObject(By.desc(FULLSCREEN))) {
                tapControl("退出全屏")
                awaitLayout(fullscreen = false)
                return
            }
            SystemClock.sleep(100)
        } while (SystemClock.uptimeMillis() < deadline)
        failUi("Tablet player did not expose either logical layout")
    }

    private fun awaitLayout(fullscreen: Boolean) {
        val expected = if (fullscreen) FULLSCREEN else EMBEDDED
        val unwanted = if (fullscreen) EMBEDDED else FULLSCREEN
        val deadline = SystemClock.uptimeMillis() + 10_000
        do {
            if (device.hasObject(By.desc(expected)) && !device.hasObject(By.desc(unwanted))) return
            SystemClock.sleep(100)
        } while (SystemClock.uptimeMillis() < deadline)
        failUi("Tablet player did not switch to $expected")
    }

    private fun tapControl(description: String) {
        var control = device.wait(Until.findObject(By.desc(description)), 2_000)
        if (control == null) {
            // Reveal controls in the video area without depending on the requested display axis.
            val full = device.findObject(By.desc(FULLSCREEN))?.visibleBounds
            val embedded = device.findObject(By.desc(EMBEDDED))?.visibleBounds
            val bounds = full ?: embedded ?: failUi("Video layout missing before $description")
            val y = if (full != null) bounds.centerY()
                else bounds.top + minOf(bounds.height() / 4, bounds.width() * 9 / 32)
            device.click(bounds.centerX(), y)
            control = device.wait(Until.findObject(By.desc(description)), 5_000)
        }
        try {
            (control ?: failUi("Tablet player control missing: $description")).click()
        } catch (_: StaleObjectException) {
            (device.wait(Until.findObject(By.desc(description)), 2_000)
                ?: failUi("Tablet player control disappeared: $description")).click()
        }
    }

    private fun recreatePlayer() {
        val previous = checkNotNull(player)
        instrumentation.runOnMainSync { previous.recreate() }
        player = awaitPlayer(previous)
        disablePhysicalSensor(checkNotNull(player))
    }

    private fun awaitPlayer(previous: PlayerActivity? = null): PlayerActivity {
        val deadline = SystemClock.uptimeMillis() + 15_000
        do {
            var resumed: PlayerActivity? = null
            instrumentation.runOnMainSync { resumed = resumedPlayer()?.takeIf { it !== previous } }
            resumed?.let { return it }
            SystemClock.sleep(100)
        } while (SystemClock.uptimeMillis() < deadline)
        failUi("Isolated PlayerActivity did not reach RESUMED")
    }

    private fun awaitMainActivity(previous: Activity?): Activity {
        val deadline = SystemClock.uptimeMillis() + 15_000
        do {
            var resumed: Activity? = null
            instrumentation.runOnMainSync { resumed = resumedMainActivity()?.takeIf { it !== previous } }
            resumed?.let { return it }
            SystemClock.sleep(100)
        } while (SystemClock.uptimeMillis() < deadline)
        failUi("Exported MainActivity did not reach RESUMED before launching its private player")
    }

    private fun disablePhysicalSensor(activity: PlayerActivity) {
        instrumentation.runOnMainSync {
            val field = PlayerActivity::class.java.getDeclaredField("orientationSensor").apply { isAccessible = true }
            (field.get(activity) as? OrientationEventListener)?.disable()
            // Clear any sample delivered during launch; this suite tests buttons, not desk orientation.
            activity.onPhysicalOrientation(OrientationEventListener.ORIENTATION_UNKNOWN)
        }
    }

    private fun assertRetained(expected: PlayerActivity) {
        instrumentation.runOnMainSync {
            assertSame("Logical fullscreen recreated the player", expected, resumedPlayer())
        }
    }

    private fun resumedPlayer() = ActivityLifecycleMonitorRegistry.getInstance()
        .getActivitiesInStage(Stage.RESUMED).firstOrNull { it is PlayerActivity } as? PlayerActivity

    private fun resumedMainActivity() = ActivityLifecycleMonitorRegistry.getInstance()
        .getActivitiesInStage(Stage.RESUMED).firstOrNull { it.javaClass.name == "com.hemanager.mobile.MainActivity" }

    private fun failUi(message: String): Nothing {
        device.takeScreenshot(java.io.File(context.filesDir, "tablet-player-failure.png"))
        device.dumpWindowHierarchy(java.io.File(context.filesDir, "tablet-player-failure.xml"))
        error(message)
    }

    private companion object {
        const val EMBEDDED = "视频与作品信息"
        const val FULLSCREEN = "视频全屏"
    }
}
