package com.hemanager.mobile.feature.settings

import android.app.Activity
import android.app.UiModeManager
import android.content.res.Configuration
import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.view.WindowCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Theme choices use the isolated app; any temporary system night mode is restored. */
@RunWith(AndroidJUnit4::class)
class AppThemeActivityTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private val prefs by lazy { context.getSharedPreferences("he_manager", 0) }
    private var savedPreferences: Map<String, *>? = null
    private var savedIdleTimeout: Long? = null
    private var savedNightMode: String? = null
    private var activity: Activity? = null

    @Before fun openIsolatedSettings() {
        check(context.packageName == "com.hemanager.mobile.uitest") { "Theme tests must never use real app preferences" }
        assumeTrue("Theme state descriptions require Android 11+", Build.VERSION.SDK_INT >= 30)
        savedPreferences = prefs.all.toMap()
        savedIdleTimeout = Configurator.getInstance().waitForIdleTimeout
        Configurator.getInstance().waitForIdleTimeout = 0
        prefs.edit().putString("server_url", "http://127.0.0.1:18010")
            .putString("token", "qa-token").putString("app_theme_mode", "system").commit()
        var previous: Activity? = null
        instrumentation.runOnMainSync { previous = resumedMain() }
        val output = device.executeShellCommand("am start -n ${context.packageName}/com.hemanager.mobile.MainActivity -f 0x10008000")
        if (output.contains("Error", true)) failUi("Could not launch isolated theme host: $output")
        await("A new MainActivity did not resume") {
            var current: Activity? = null
            instrumentation.runOnMainSync { current = resumedMain()?.takeIf { it !== previous } }
            current?.also { activity = it } != null
        }
        openSettings()
    }

    @After fun restorePreferencesAndSystemMode() {
        if (context.packageName != "com.hemanager.mobile.uitest") return
        try {
            instrumentation.runOnMainSync { resumedMain()?.finish(); activity?.finish() }
        } finally {
            try {
                savedNightMode?.let { device.executeShellCommand("cmd uimode night $it") }
            } finally {
                savedPreferences?.let { values ->
                    val editor = prefs.edit().clear()
                    values.forEach { (key, value) ->
                        when (value) {
                            is String -> editor.putString(key, value)
                            is Int -> editor.putInt(key, value)
                            is Long -> editor.putLong(key, value)
                            is Float -> editor.putFloat(key, value)
                            is Boolean -> editor.putBoolean(key, value)
                            is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toSet())
                        }
                    }
                    editor.commit()
                }
                savedIdleTimeout?.let { Configurator.getInstance().waitForIdleTimeout = it }
            }
        }
    }

    @Test fun explicitDarkAndLightUpdateTheAppAndBarsAndPersistAfterRecreation() {
        choose("深色", "dark", dark = true)
        choose("浅色", "light", dark = false)
        var previous: Activity? = null
        instrumentation.runOnMainSync { previous = resumedMain(); checkNotNull(previous).recreate() }
        await("MainActivity did not recreate") {
            var current: Activity? = null
            instrumentation.runOnMainSync { current = resumedMain()?.takeIf { it !== previous } }
            current?.also { activity = it } != null
        }
        assertResolved("light", dark = false)
        if (device.hasObject(By.desc("主题：跟随系统"))) device.pressBack()
        openSettings()
        assertSelected("浅色")
        assertResolved("light", dark = false)
    }

    @Test fun systemChoiceTracksNightChangesWhileExplicitLightStaysLight() {
        val output = device.executeShellCommand("cmd uimode night")
        val commandMode = Regex("Night mode:\\s*([a-z_]+)", RegexOption.IGNORE_CASE)
            .find(output)?.groupValues?.get(1)?.lowercase()
        val original = when (context.getSystemService(UiModeManager::class.java).nightMode) {
            UiModeManager.MODE_NIGHT_AUTO -> "auto"
            UiModeManager.MODE_NIGHT_NO -> "no"
            UiModeManager.MODE_NIGHT_YES -> "yes"
            else -> commandMode?.takeIf { it in setOf("auto", "no", "yes") }
        }
        checkNotNull(original) { "Cannot safely restore this system night configuration: $output" }
        println("Theme QA original system night mode: $original")
        savedNightMode = original
        choose("浅色", "light", dark = false)
        setSystemNight("yes", dark = true)
        assertResolved("light", dark = false)
        openSettings()
        assertSelected("浅色")
        choose("跟随系统", "system", dark = true)
        setSystemNight("no", dark = false)
        assertResolved("system", dark = false)
        openSettings()
        assertSelected("跟随系统")
    }

    private fun choose(label: String, storage: String, dark: Boolean) {
        click(By.desc("主题：$label"))
        assertResolved(storage, dark)
        assertSelected(label)
        device.takeScreenshot(File(context.filesDir, "theme-$storage.png"))
    }

    private fun assertResolved(storage: String, dark: Boolean) {
        val expectedDescription = if (dark) "深色主题" else "浅色主题"
        await("Theme $storage did not resolve to $expectedDescription with matching system-bar icons") {
            var barsMatch = false
            instrumentation.runOnMainSync {
                resumedMain()?.let { current ->
                    activity = current
                    val bars = WindowCompat.getInsetsController(current.window, current.window.decorView)
                    barsMatch = bars.isAppearanceLightStatusBars == !dark && bars.isAppearanceLightNavigationBars == !dark
                }
            }
            prefs.getString("app_theme_mode", null) == storage && resolvedDescription() == expectedDescription && barsMatch
        }
    }

    private fun assertSelected(label: String) {
        await("Theme option is not checked: $label") {
            val option = device.findObject(By.desc("主题：$label")) ?: return@await false
            // Compose can expose the description as a leaf and the radio state on its row.
            val row = option.parent
            option.isChecked || option.isSelected || option.findObject(By.checked(true)) != null ||
                (row != null && row.visibleBounds == option.visibleBounds && (row.isChecked || row.isSelected))
        }
    }

    private fun setSystemNight(mode: String, dark: Boolean) {
        device.executeShellCommand("cmd uimode night $mode")
        await("System night mode did not become $mode") {
            var actual: Boolean? = null
            instrumentation.runOnMainSync {
                resumedMain()?.let { current ->
                    activity = current
                    actual = (current.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
                }
            }
            actual == dark
        }
    }

    private fun openSettings() {
        await("Neither settings nor the main navigation became visible") {
            device.hasObject(By.desc("主题：跟随系统")) || device.hasObject(By.text("更多"))
        }
        if (device.hasObject(By.desc("主题：跟随系统"))) return
        click(By.text("更多"))
        click(By.text("连接设置"))
        await("Theme settings did not open") { device.hasObject(By.desc("主题：跟随系统")) }
    }

    private fun click(selector: BySelector) {
        var target: UiObject2? = null
        for (direction in listOf(Direction.DOWN, Direction.UP)) {
            repeat(10) {
                try {
                    target = device.findObjects(selector).firstOrNull {
                        val bounds = it.visibleBounds
                        it.isEnabled && bounds.height() >= 24 && bounds.centerY() in 60..(device.displayHeight - 60)
                    }
                    if (target != null) { checkNotNull(target).click(150); return }
                } catch (_: StaleObjectException) { }
                val scroll = device.findObjects(By.pkg(context.packageName).scrollable(true))
                    .maxByOrNull { it.visibleBounds.width() * it.visibleBounds.height() }
                if (scroll != null) try { scroll.scroll(direction, .35f, 650) } catch (_: StaleObjectException) { }
                SystemClock.sleep(150)
            }
        }
        failUi("Theme navigation target is not visible: $selector")
    }

    @Suppress("DEPRECATION")
    private fun resolvedDescription(): String? {
        fun find(node: AccessibilityNodeInfo): String? {
            if (node.contentDescription?.toString() == "应用主题") return node.stateDescription?.toString()
            for (index in 0 until node.childCount) {
                val child = node.getChild(index) ?: continue
                try { find(child)?.let { return it } } finally { child.recycle() }
            }
            return null
        }
        val root = instrumentation.uiAutomation.rootInActiveWindow ?: return null
        return try { find(root) } finally { root.recycle() }
    }

    private fun await(message: String, predicate: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 12_000
        do {
            try { if (predicate()) return } catch (_: StaleObjectException) { }
            SystemClock.sleep(100)
        } while (SystemClock.uptimeMillis() < deadline)
        failUi(message)
    }

    private fun resumedMain() = ActivityLifecycleMonitorRegistry.getInstance()
        .getActivitiesInStage(Stage.RESUMED).firstOrNull { it.javaClass.name == "com.hemanager.mobile.MainActivity" }

    private fun failUi(message: String): Nothing {
        device.takeScreenshot(File(context.filesDir, "app-theme-failure.png"))
        device.dumpWindowHierarchy(File(context.filesDir, "app-theme-failure.xml"))
        error(message)
    }
}
