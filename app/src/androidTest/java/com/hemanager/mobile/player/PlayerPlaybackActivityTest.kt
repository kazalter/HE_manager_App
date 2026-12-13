package com.hemanager.mobile.player

import android.app.Activity
import android.app.AppOpsManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.view.OrientationEventListener
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.hemanager.mobile.feature.tools.NativeApi
import com.hemanager.mobile.feature.tools.obj
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertSame
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Requires tools_fixture.py --video <20-second local MP4>; never plays production media. */
@androidx.annotation.OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class PlayerPlaybackActivityTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private var host: Activity? = null
    private var activity: PlayerActivity? = null

    @Test fun videoKeepsPlayingFullscreenAcrossPictureInPicture() = runBlocking {
        check(context.packageName == "com.hemanager.mobile.uitest") { "Playback tests must never use the real app" }
        val api = NativeApi("http://127.0.0.1:18010", "qa-token")
        val original = api.get("/media/55")
        val prefs = context.getSharedPreferences("he_manager", 0)
        val originalServer = prefs.getString("server_url", null)
        val originalToken = prefs.getString("token", null)
        val idleTimeout = Configurator.getInstance().waitForIdleTimeout
        Configurator.getInstance().waitForIdleTimeout = 0
        try {
            prefs.edit().putString("server_url", "http://127.0.0.1:18010").putString("token", "qa-token").commit()
            api.send("/media/55", obj("media_type" to "video", "duration" to 20, "progress" to 0, "view_status" to "unviewed"), "PATCH")
            val output = device.executeShellCommand("am start -n ${context.packageName}/com.hemanager.mobile.MainActivity -f 0x10008000")
            if (output.contains("Error", true)) failUi("Could not foreground QA host: $output")
            awaitMain("QA host did not resume") { host = resumed().firstOrNull { it.javaClass.name == "com.hemanager.mobile.MainActivity" }; host != null }
            instrumentation.runOnMainSync {
                checkNotNull(host).startActivity(Intent().setClassName(context.packageName, PlayerActivity::class.java.name)
                    .putExtra("id", 55).putExtra("server_url", "http://127.0.0.1:18010").putExtra("token", "qa-token")
                    .putExtra("title", "QA real playback").putExtra("progress", 0).putExtra("duration", 20).putExtra("restart", true))
            }
            awaitMain("Fixture player did not resume") { activity = resumed().filterIsInstance<PlayerActivity>().firstOrNull(); activity != null }
            instrumentation.runOnMainSync { disablePhysicalSensor() }
            lateinit var engine: ExoPlayer
            awaitMain("MP4 did not start; restart tools_fixture.py with --video <local.mp4>") {
                engine = viewModel().player
                engine.isPlaying && engine.currentPosition > 500
            }
            layout(FULLSCREEN)
            if (device.hasObject(By.desc(EMBEDDED))) failUi("Embedded video layout is still visible")
            var before = 0L
            instrumentation.runOnMainSync { before = engine.currentPosition }
            awaitMain("Fullscreen playback stopped") {
                assertSame(engine, viewModel().player)
                engine.isPlaying && engine.currentPosition > before + 250
            }

            if (!device.hasObject(By.desc("暂停"))) device.click(device.displayWidth/3, device.displayHeight/3)
            val pause = device.wait(Until.findObject(By.desc("暂停")), 2500) ?: failUi("Pause control missing")
            val playBounds = pause.visibleBounds
            device.click(playBounds.centerX(), playBounds.centerY())
            awaitMain("Pause control did not pause the video") { !engine.isPlaying }
            SystemClock.sleep(450)
            device.takeScreenshot(java.io.File(context.filesDir, "player-controls.png"))
            val seek = device.wait(Until.findObject(By.desc("视频进度")), 3000)?.visibleBounds
                ?: failUi("Video seek control missing")
            device.swipe(seek.left + seek.width()/12, seek.centerY(), seek.centerX(), seek.centerY(), 28)
            awaitMain("Scrubbing did not seek to halfway and leave preview state") {
                !viewModel().uiState.value.scrubbing && !engine.isPlaying &&
                    kotlin.math.abs(engine.currentPosition - engine.duration / 2) < 1000L
            }
            SystemClock.sleep(500) // The seek briefly swaps buffering and paused semantics.
            if (!device.wait(Until.hasObject(By.desc("播放")), 2500)) failUi("Play control missing")
            device.click(playBounds.centerX(), playBounds.centerY())
            awaitMain("Play control did not resume the video") { engine.isPlaying }
            if (!device.wait(Until.gone(By.desc("视频进度")), 6000)) failUi("Controls did not hide during playback")
            val supportsPip = Build.VERSION.SDK_INT >= 26 && context.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
            assumeTrue("Playback and fullscreen passed; this device does not support PiP", supportsPip)
            val appOps = context.getSystemService(AppOpsManager::class.java)
            @Suppress("DEPRECATION")
            val pipMode = appOps.checkOpNoThrow(AppOpsManager.OPSTR_PICTURE_IN_PICTURE, context.applicationInfo.uid, context.packageName)
            assumeTrue("Playback and fullscreen passed; PiP is disabled by system policy", pipMode == AppOpsManager.MODE_ALLOWED || pipMode == AppOpsManager.MODE_DEFAULT)
            device.pressHome()
            awaitMain("Home did not enter PiP while the fixture video was playing") {
                checkNotNull(activity).isInPictureInPictureMode && engine.isPlaying
            }
            instrumentation.runOnMainSync {
                before = engine.currentPosition
                checkNotNull(activity).startActivity(Intent().setClassName(context.packageName, PlayerActivity::class.java.name)
                    .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
            }
            awaitMain("Returning from PiP did not resume the same playing instance") {
                val resumedPlayer = resumed().filterIsInstance<PlayerActivity>().firstOrNull() ?: return@awaitMain false
                assertSame(activity, resumedPlayer)
                assertSame(engine, viewModel().player)
                if (checkNotNull(activity).isInPictureInPictureMode) return@awaitMain false
                disablePhysicalSensor() // Exiting PiP re-enables the real listener in the host.
                engine.isPlaying && engine.currentPosition > before + 250
            }
            layout(FULLSCREEN)
        } finally {
            try {
                instrumentation.runOnMainSync { activity?.finish(); host?.finish() }
                if (activity != null) awaitMain("Fixture player did not finish") { checkNotNull(activity).isDestroyed }
            } finally {
                try {
                    api.send("/media/55", obj("media_type" to original.getString("media_type"), "duration" to original.optInt("duration"),
                        "progress" to original.optInt("progress"), "view_status" to original.getString("view_status")), "PATCH")
                } finally {
                    prefs.edit().putString("server_url", originalServer).putString("token", originalToken).commit()
                    Configurator.getInstance().waitForIdleTimeout = idleTimeout
                }
            }
        }
    }

    private fun viewModel(): PlayerViewModel {
        val field = PlayerActivity::class.java.getDeclaredField("playerViewModel\$delegate").apply { isAccessible = true }
        return (field.get(checkNotNull(activity)) as Lazy<*>).value as PlayerViewModel
    }

    private fun disablePhysicalSensor() {
        val sensor = PlayerActivity::class.java.getDeclaredField("orientationSensor").apply { isAccessible = true }
        (sensor.get(activity) as? OrientationEventListener)?.disable()
        checkNotNull(activity).onPhysicalOrientation(OrientationEventListener.ORIENTATION_UNKNOWN)
    }

    /** Predicate always runs on the player thread; media getters must not run on the runner thread. */
    private fun awaitMain(message: String, predicate: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 12_000
        do {
            var done = false
            instrumentation.runOnMainSync { done = predicate() }
            if (done) return
            SystemClock.sleep(100)
        } while (SystemClock.uptimeMillis() < deadline)
        failUi(message)
    }

    private fun layout(description: String) {
        if (!device.wait(Until.hasObject(By.desc(description)), 5_000)) failUi("Player layout missing: $description")
    }

    private fun resumed() = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)

    private fun failUi(message: String): Nothing {
        device.takeScreenshot(File(context.filesDir, "player-playback-failure.png"))
        device.dumpWindowHierarchy(File(context.filesDir, "player-playback-failure.xml"))
        error(message)
    }

    private companion object {
        const val EMBEDDED = "视频与作品信息"
        const val FULLSCREEN = "视频全屏"
    }
}
