package com.hemanager.mobile.feature.library

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.hemanager.mobile.feature.tools.NativeApi
import com.hemanager.mobile.feature.tools.obj
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Runs only against the isolated QA package and loopback fixture. */
@RunWith(AndroidJUnit4::class)
class LibraryResumeTest {
    @Test fun galleryRefreshesChangedTileMetadataOnResume() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        check(context.packageName == "com.hemanager.mobile.uitest")
        val device = UiDevice.getInstance(instrumentation)
        val api = NativeApi("http://127.0.0.1:18010", "qa-token")
        val original = api.get("/media/3")
        context.getSharedPreferences("he_manager", 0).edit()
            .putString("server_url", "http://127.0.0.1:18010")
            .putString("token", "qa-token").commit()
        try {
            api.send("/media/3", obj("media_type" to "image", "title" to "QA gallery before"), "PATCH")
            instrumentation.startActivitySync(Intent().setClassName(context.packageName,
                "com.hemanager.mobile.MainActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            assertTrue(device.wait(Until.hasObject(By.text("图片")), 15_000))
            device.findObject(By.text("图片")).click()
            assertTrue(device.wait(Until.hasObject(By.desc("QA gallery before")), 10_000))
            device.pressHome()
            device.waitForIdle(1_000)
            api.send("/media/3", obj("title" to "QA gallery after", "cover_path" to "qa-updated.png"), "PATCH")
            context.startActivity(Intent().setClassName(context.packageName,
                "com.hemanager.mobile.MainActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            assertTrue("Visible image tile kept its old metadata after the library refreshed",
                device.wait(Until.hasObject(By.desc("QA gallery after")), 10_000))
        } finally {
            api.send("/media/3", obj("media_type" to original.optString("media_type"),
                "title" to original.optString("title"), "cover_path" to original.optString("cover_path")), "PATCH")
        }
    }

    @Test fun detailRefreshesProgressWhenReturningToTheApp() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        check(context.packageName == "com.hemanager.mobile.uitest")
        val device = UiDevice.getInstance(instrumentation)
        val api = NativeApi("http://127.0.0.1:18010", "qa-token")
        val original = api.get("/media/2")
        context.getSharedPreferences("he_manager", 0).edit()
            .putString("server_url", "http://127.0.0.1:18010")
            .putString("token", "qa-token").commit()
        try {
            api.send("/media/2", obj("progress" to 0, "view_status" to "unviewed"), "PATCH")
            instrumentation.startActivitySync(Intent().setClassName(context.packageName,
                "com.hemanager.mobile.MainActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            assertTrue(device.wait(Until.hasObject(By.text(original.getString("title"))), 15_000))
            device.findObject(By.text(original.getString("title"))).click()
            assertTrue(device.wait(Until.hasObject(By.text("作品详情")), 10_000))
            // Simulate progress saved by a reader/player while MainActivity is stopped.
            device.pressHome()
            device.waitForIdle(1_000)
            api.send("/media/2", obj("progress" to 1, "view_status" to "viewed"), "PATCH")
            context.startActivity(Intent().setClassName(context.packageName,
                "com.hemanager.mobile.MainActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            assertTrue(device.wait(Until.hasObject(By.text("作品详情")), 10_000))
            assertTrue("Detail did not reload the saved reading status on resume",
                device.wait(Until.hasObject(By.textContains("已看完")), 10_000))
        } finally {
            api.send("/media/2", obj("progress" to original.optInt("progress"),
                "view_status" to original.optString("view_status", "unviewed")), "PATCH")
        }
    }
}
