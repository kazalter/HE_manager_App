package com.hemanager.mobile.feature.library

import android.app.Activity
import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import org.json.JSONArray
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.net.URL

/** Cross-tab undo/commit regression, restricted to the local fixture and QA packages. */
@RunWith(AndroidJUnit4::class)
class LibraryDeletionJourneyTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private var activity: Activity? = null

    @Before fun openQaLibrary() {
        check(context.packageName == "com.hemanager.mobile.uitest") {
            "This deletion test must never run against the real app"
        }
        context.getSharedPreferences("he_manager", 0).edit()
            .putString("server_url", "http://127.0.0.1:18010")
            .putString("token", "qa-token").commit()
        activity = instrumentation.startActivitySync(Intent().setClassName(context.packageName,
            "com.hemanager.mobile.MainActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        assertTrue(device.wait(Until.hasObject(By.text("QA media 02")), 15_000))
    }

    @After fun finishQaActivity() {
        // Disposing the signed-in host closes its coordinator, including a failed test's undo window.
        instrumentation.runOnMainSync { activity?.finish() }
        instrumentation.waitForIdleSync()
    }

    @Test fun undoRemainsAvailableAfterSwitchingToDiscover() {
        val eventStart = events().length()
        removeItemAndOpenDiscover()
        // Act immediately; waiting for a full UI idle timeout could consume the short undo window.
        element("撤销").click()
        assertTrue(device.wait(Until.hasObject(By.text("收藏来源")), 5_000))
        val deadline = System.currentTimeMillis() + 4_500
        while (System.currentTimeMillis() < deadline) {
            assertFalse("Undo still issued DELETE after leaving the library", hasDeleteSince(eventStart))
            Thread.sleep(100)
        }
        element("媒体库").click()
        assertTrue("Undo did not restore the hidden item when returning to the library",
            device.wait(Until.hasObject(By.text("QA media 02")), 10_000))
    }

    @Test fun deletionCommitsAfterSwitchingToDiscoverAndUndoTimesOut() {
        val eventStart = events().length()
        removeItemAndOpenDiscover()
        assertTrue(device.wait(Until.hasObject(By.text("收藏来源")), 5_000))
        val deadline = System.currentTimeMillis() + 12_000
        while (!hasDeleteSince(eventStart) && System.currentTimeMillis() < deadline) Thread.sleep(100)
        assertTrue("Leaving the library cancelled the pending DELETE", hasDeleteSince(eventStart))
        assertTrue("Deletion unexpectedly navigated away from Discover",
            device.hasObject(By.text("收藏来源")))
    }

    private fun removeItemAndOpenDiscover() {
        // The title's center falls within the ShelfTile parent's combinedClickable hit area.
        element("QA media 02").longClick()
        element("移除作品").click()
        element("发现").click()
    }

    private fun element(label: String): UiObject2 =
        device.wait(Until.findObject(By.text(label)), 2_500)
            ?: error("QA UI missing: $label")

    private fun events() = JSONArray(URL("http://127.0.0.1:18010/events").readText())

    private fun hasDeleteSince(start: Int): Boolean {
        val values = events()
        return (start until values.length()).any { index ->
            val event = values.getJSONObject(index)
            event.optString("method") == "DELETE" && event.optString("path") == "/media/2"
        }
    }
}
