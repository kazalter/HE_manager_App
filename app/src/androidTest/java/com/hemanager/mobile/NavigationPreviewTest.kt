package com.hemanager.mobile

import android.content.Intent
import android.os.SystemClock
import android.view.MotionEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import com.hemanager.mobile.feature.tools.NativeApi
import com.hemanager.mobile.feature.tools.obj
import com.hemanager.mobile.player.PlayerActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Uses tools_fixture.py --video with a 20-second test clip, never the user's session. */
@RunWith(AndroidJUnit4::class)
class NavigationPreviewTest {
    @Test fun randomRoamingFilter() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val context = inst.targetContext
        check(context.packageName == "com.hemanager.mobile.uitest")
        val device = UiDevice.getInstance(inst)
        val url = "http://127.0.0.1:18010"
        val api = NativeApi(url, "qa-token")
        context.getSharedPreferences("he_manager", 0).edit()
            .putString("server_url", url).putString("token", "qa-token").commit()
        fun find(selector: BySelector) = checkNotNull(device.wait(Until.findObject(selector), 6000)) { selector.toString() }
        fun request() = runBlocking { api.get("/qa/last-media-query") }
        device.executeShellCommand("am start -n ${context.packageName}/com.hemanager.mobile.MainActivity -f 0x10008000")
        find(By.text("1 / 2"))
        find(By.desc("筛选与排序")).click()
        find(By.text("随机漫游")).click()
        find(By.text("完成")).click()
        find(By.text("换一批"))
        find(By.text("1 / 2")).click()
        val first = request()
        assertEquals("random", first.getString("sort"))
        val seed = first.getInt("seed")
        assertTrue(seed in 100000..999999)
        find(By.text("2")).click()
        find(By.text("2 / 2"))
        val second = request()
        assertEquals(48, second.getInt("offset"))
        assertEquals(seed, second.getInt("seed"))
        find(By.text("换一批")).click()
        find(By.text("1 / 2"))
        val next = request()
        assertEquals(0, next.getInt("offset"))
        assertNotEquals(seed, next.getInt("seed"))
        find(By.desc("筛选与排序")).click()
        find(By.text("重置")).click()
        find(By.text("完成")).click()
        find(By.desc("刷新"))
        assertEquals("date", request().getString("sort"))
        assertEquals("", request().getString("seed"))
    }

    @Test fun choosePage() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val context = inst.targetContext
        check(context.packageName == "com.hemanager.mobile.uitest")
        val device = UiDevice.getInstance(inst)
        val url = "http://127.0.0.1:18010"
        val prefs = context.getSharedPreferences("he_manager", 0)
        prefs.edit().putString("server_url", url).putString("token", "qa-token").commit()
        val idle = Configurator.getInstance().waitForIdleTimeout
        Configurator.getInstance().waitForIdleTimeout = 500
        fun find(selector: BySelector) = checkNotNull(device.wait(Until.findObject(selector), 7000)) { selector.toString() }
        try {
            device.executeShellCommand("am start -W -n ${context.packageName}/com.hemanager.mobile.MainActivity -f 0x10008000")
            // HyperOS exposes accessibility nodes before the launch animation accepts taps.
            device.waitForIdle(1500)
            val pill = find(By.text("1 / 2")).visibleBounds
            assertTrue("Compact page capsule", pill.width() < device.displayWidth / 3)
            assertTrue("Capsule near bottom", pill.centerY() > device.displayHeight * 0.65)
            // Compose exposes the icon description below the button that owns the enabled state.
            fun arrow(label: String, enabled: Boolean) =
                find(By.desc(label).hasParent(By.clickable(true).enabled(enabled)))
            assertTrue(arrow("上一页", false).visibleCenter.x < pill.left)
            val next = arrow("下一页", true)
            assertTrue(next.visibleCenter.x > pill.right)
            next.click()
            find(By.textContains("QA media 49"))
            arrow("下一页", false)
            arrow("上一页", true).click()
            find(By.textContains("QA media 01"))
            find(By.text("1 / 2")).click()
            find(By.text("选择页码"))
            find(By.text("2")).click()
            find(By.text("2 / 2"))
            find(By.textContains("QA media 49"))
            val rail = device.findObject(By.desc("更多"))
            if (context.resources.configuration.screenWidthDp >= 600) {
                checkNotNull(rail)
                assertTrue(rail.visibleCenter.y > device.displayHeight / 2)
                assertTrue(rail.visibleCenter.x < device.displayWidth / 5)
            }
            find(By.text("2 / 2")).click()
            find(By.clazz("android.widget.EditText")).text = "0"
            find(By.text("请输入 1 到 2 之间的页码"))
            find(By.text("跳转").hasParent(By.enabled(false)))
            find(By.clazz("android.widget.EditText")).text = "1"
            SystemClock.sleep(350)
            find(By.text("跳转")).click()
            find(By.text("1 / 2"))
            find(By.textContains("QA media 01"))
            // The IME inset animates after numeric entry. Re-read the actual target after it settles.
            fun swipePage(label: String, direction: Int) {
                SystemClock.sleep(650)
                val center = find(By.text(label)).visibleCenter
                val distance = minOf(device.displayWidth / 4, (128 * context.resources.displayMetrics.density).toInt())
                assertTrue(device.swipe(center.x, center.y, center.x + direction * distance, center.y, 32))
                SystemClock.sleep(450)
                // The accessibility node ID stays the same as the page text changes.
                if (android.os.Build.VERSION.SDK_INT >= 33) inst.uiAutomation.clearCache()
            }
            swipePage("1 / 2", -1)
            find(By.text("2 / 2"))
            find(By.textContains("QA media 49"))
            swipePage("2 / 2", 1)
            find(By.text("1 / 2"))
            find(By.textContains("QA media 01"))
        } finally {
            Configurator.getInstance().waitForIdleTimeout = idle
        }
    }

    @Test fun scrub() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val context = inst.targetContext
        check(context.packageName == "com.hemanager.mobile.uitest")
        val device = UiDevice.getInstance(inst)
        val url = "http://127.0.0.1:18010"
        val api = NativeApi(url, "qa-token")
        val original = runBlocking { api.get("/media/55") }
        val idle = Configurator.getInstance().waitForIdleTimeout
        Configurator.getInstance().waitForIdleTimeout = 0
        fun find(selector: BySelector) = checkNotNull(device.wait(Until.findObject(selector), 7000)) { selector.toString() }
        try {
            runBlocking {
                api.send("/media/55", obj("media_type" to "video", "cover_path" to "timeline.jpg",
                    "duration" to 20, "progress" to 0), "PATCH")
            }
            inst.startActivitySync(Intent(context, PlayerActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("id", 55).putExtra("server_url", url)
                .putExtra("token", "qa-token").putExtra("title", "Fixture").putExtra("duration", 20)
                .putExtra("restart", true))
            find(By.desc("暂停")).click()
            find(By.desc("播放"))
            val seek = find(By.desc("视频进度")).visibleBounds
            val down = SystemClock.uptimeMillis()
            fun touch(action: Int, x: Int) {
                val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x.toFloat(), seek.centerY().toFloat(), 0)
                inst.sendPointerSync(event)
                event.recycle()
            }
            touch(MotionEvent.ACTION_DOWN, seek.centerX())
            try {
                val center = find(By.desc("进度预览")).visibleBounds
                assertTrue("Preview above timeline", center.bottom < seek.centerY())
                assertTrue("Preview anchored to slider", kotlin.math.abs(center.centerX() - seek.centerX()) < seek.height())
                repeat(12) { i ->
                    touch(MotionEvent.ACTION_MOVE, seek.left + (i + 1) * seek.width() / 14)
                    SystemClock.sleep(16)
                }
                for (fraction in listOf(.25, .75, .02, .98)) {
                    val x = seek.left + (seek.width() * fraction).toInt()
                    touch(MotionEvent.ACTION_MOVE, x)
                    SystemClock.sleep(350)
                    if (android.os.Build.VERSION.SDK_INT >= 33) inst.uiAutomation.clearCache()
                    val tile = find(By.desc("进度预览")).visibleBounds
                    assertTrue("Preview stays above slider", tile.bottom < seek.centerY())
                    assertTrue("Preview follows knob at $fraction, expected $x, got $tile, center $center, track $seek",
                        kotlin.math.abs(tile.centerX() - x) < maxOf(seek.height(), tile.width() / 2))
                    assertTrue("Unclipped at $fraction", tile.width() >= center.width() - 2)
                }
            } finally {
                touch(MotionEvent.ACTION_UP, seek.left + seek.width() / 4)
            }
            assertTrue(device.wait(Until.gone(By.desc("进度预览")), 2000))
        } finally {
            Configurator.getInstance().waitForIdleTimeout = idle
            runBlocking { api.send("/media/55", original, "PATCH") }
        }
    }
}
