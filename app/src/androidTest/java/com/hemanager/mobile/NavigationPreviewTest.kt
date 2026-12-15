package com.hemanager.mobile

import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Uses tools_fixture.py with the isolated test package, never the user's session. */
@RunWith(AndroidJUnit4::class)
class NavigationPreviewTest {
    @Test fun choosePage() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val context = inst.targetContext
        check(context.packageName == "com.hemanager.mobile.uitest")
        val device = UiDevice.getInstance(inst)
        val url = "http://127.0.0.1:18010"
        val prefs = context.getSharedPreferences("he_manager", 0)
        prefs.edit().putString("server_url", url).putString("token", "qa-token").commit()
        val idle = Configurator.getInstance().waitForIdleTimeout
        Configurator.getInstance().waitForIdleTimeout = 0
        fun find(selector: BySelector) = checkNotNull(device.wait(Until.findObject(selector), 7000)) { selector.toString() }
        try {
            device.executeShellCommand("am start -n ${context.packageName}/com.hemanager.mobile.MainActivity -f 0x10008000")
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
}
