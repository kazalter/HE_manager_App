package com.hemanager.mobile.feature.creators

import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.hemanager.mobile.MainActivity
import org.json.JSONObject
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.net.HttpURLConnection
import java.net.URL

/** Exercises recovery and the constrained-height layout using only the local QA fixture. */
@RunWith(AndroidJUnit4::class)
class CreatorInteractionTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)

    @Test
    fun creatorsRetryListAndDetailAndKeepWorksAccessibleInLandscape() {
        check(context.packageName == "com.hemanager.mobile.uitest") {
            "Use tests/qa-package.gradle with -PisolatedUiTest; never change the real app's credentials"
        }
        val previousFont = device.executeShellCommand("settings get system font_scale").trim()
        var previousOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        try {
            control("reset=true&list_fail=true&detail_fail=true")
            context.getSharedPreferences("he_manager", 0).edit()
                .putString("server_url", "http://127.0.0.1:18010")
                .putString("token", "qa-token").commit()
            val activity = instrumentation.startActivitySync(
                Intent().setClassName(context.packageName, MainActivity::class.java.name)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            ) as MainActivity
            instrumentation.waitForIdleSync()
            instrumentation.runOnMainSync { previousOrientation = activity.requestedOrientation }

            tap("更多")
            tap("创作者")
            visibleText("QA creator list unavailable")
            control("list_fail=false")
            tap("重试")
            tap("QA Library Creator")
            visibleText("QA creator detail unavailable")
            control("detail_fail=false")
            tap("重试")
            visibleText("QA creator work 01")
            val requests = control("")
            assertTrue("List retry must issue a new request", requests.getInt("list_requests") >= 2)
            assertTrue("Detail retry must issue a new request", requests.getInt("detail_requests") >= 2)

            instrumentation.runOnMainSync { activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            val rotateDeadline = SystemClock.uptimeMillis() + 8_000
            while (device.displayWidth <= device.displayHeight && SystemClock.uptimeMillis() < rotateDeadline) {
                SystemClock.sleep(100)
            }
            assertTrue("Activity did not rotate", device.displayWidth > device.displayHeight)
            device.executeShellCommand("settings put system font_scale 1.3")
            instrumentation.waitForIdleSync()
            val work = visibleText("QA creator work 01")
            assertTrue("A work must remain on screen without first scrolling the hero",
                work.visibleBounds.height() > 0 && work.visibleBounds.top < device.displayHeight)
            assertTrue("The creator detail back button must remain accessible",
                device.wait(Until.hasObject(By.desc("返回")), 5_000))
            val back = device.findObject(By.desc("返回"))
            assertNotNull(back)
            assertTrue(back.visibleBounds.width() > 0 && back.visibleBounds.height() > 0)
            device.takeScreenshot(java.io.File(context.filesDir, "creator-landscape.png"))
            back.click()
            assertTrue("Back must return from the detail pane to the creator list",
                device.wait(Until.gone(By.text("QA creator work 01")), 5_000))
            visibleText("QA Library Creator")
            device.takeScreenshot(java.io.File(context.filesDir, "creator-list-landscape.png"))
            tap("QA Library Creator")
            visibleText("QA creator work 01")
        } finally {
            control("list_fail=false&detail_fail=false")
            device.executeShellCommand(if (previousFont == "null") "settings delete system font_scale"
                else "settings put system font_scale $previousFont")
            instrumentation.runOnMainSync {
                ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                    .filterIsInstance<MainActivity>().firstOrNull()?.requestedOrientation = previousOrientation
            }
            instrumentation.waitForIdleSync()
        }
    }

    private fun visibleText(label: String): UiObject2 {
        assertTrue("UI missing: $label", device.wait(Until.hasObject(By.text(label)), 15_000))
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            val node = device.findObject(By.text(label))
            if (node != null && node.visibleBounds.height() > 0) return node
            SystemClock.sleep(100)
        } while (SystemClock.uptimeMillis() < deadline)
        throw AssertionError("UI is not visible: $label")
    }

    private fun tap(label: String) {
        visibleText(label).click()
        device.waitForIdle(1_000)
    }

    private fun control(query: String): JSONObject {
        val connection = URL("http://127.0.0.1:18010/qa/creators" +
            if (query.isEmpty()) "" else "?$query").openConnection() as HttpURLConnection
        connection.connectTimeout = 3_000
        connection.readTimeout = 3_000
        return try { connection.inputStream.bufferedReader().use { JSONObject(it.readText()) } }
        finally { connection.disconnect() }
    }
}
