package com.hemanager.mobile.feature.library

import android.app.Activity
import android.graphics.Rect
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.hemanager.mobile.feature.tools.NativeApi
import com.hemanager.mobile.feature.tools.obj
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

/** Measurements and persistence use only the isolated app and local fixture. */
@RunWith(AndroidJUnit4::class)
class CoverColumnsTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private val api = NativeApi("http://127.0.0.1:18010", "qa-token")
    private val originalTypes = linkedMapOf<Int, String>()
    private val originalTitles = linkedMapOf<Int, String>()
    private var originalPreferences: Map<String, *>? = null
    private var activity: Activity? = null
    private var originalIdleTimeout: Long? = null

    @Before fun openIsolatedLibrary() = runBlocking {
        check(context.packageName == "com.hemanager.mobile.uitest") {
            "Cover layout tests must never change the real app or service"
        }
        originalIdleTimeout = Configurator.getInstance().waitForIdleTimeout
        Configurator.getInstance().waitForIdleTimeout = 0
        val prefs = context.getSharedPreferences("he_manager", 0)
        originalPreferences = prefs.all.toMap()
        prefs.edit().putString("server_url", "http://127.0.0.1:18010")
            .putString("token", "qa-token")
            .putInt("mobile_library_grid_columns", 2)
            .putInt("mobile_image_gallery_columns", 3).commit()
        changeType(1, "video")
        changeType(2, "manga")
        originalTitles[3] = api.get("/media/3").getString("title")
        launchLibrary()
    }

    @After fun restoreFixtureAndPreferences() = runBlocking {
        if (context.packageName != "com.hemanager.mobile.uitest") return@runBlocking
        // Finish before restoring preferences so a late UI write cannot leak into the next test.
        instrumentation.runOnMainSync { resumedMainActivity()?.finish(); activity?.finish() }
        try {
            originalTypes.forEach { (id, type) -> api.send("/media/$id", obj("media_type" to type), "PATCH") }
        } finally {
            originalPreferences?.let { values ->
                val editor = context.getSharedPreferences("he_manager", 0).edit().clear()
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
            originalIdleTimeout?.let { Configurator.getInstance().waitForIdleTimeout = it }
        }
    }

    @Test fun mixedCoversAndThreeColumnsSurviveDetailAndActivityRecreation() {
        val initialCoverWidth = cover(1).width()
        if (context.resources.configuration.smallestScreenWidthDp >= 600) chooseColumns(6)
        val video = cover(1)
        val manga = cover(2)
        assertTrue("Video and manga cover widths differ: $video vs $manga", abs(video.width() - manga.width()) <= 1)
        assertTrue("Video and manga cover heights differ: $video vs $manga", abs(video.height() - manga.height()) <= 1)
        assertEquals("The shared cover frame must be 3:4", .75f, video.width().toFloat() / video.height(), .02f)

        chooseColumns(3)
        assertRow(listOf(1, 2, 3).map(::coverDescription))
        assertEquals(3, context.getSharedPreferences("he_manager", 0).getInt("mobile_library_grid_columns", -1))
        assertTrue("Choosing three columns did not resize cards", cover(1).width() < initialCoverWidth)

        device.findObject(By.desc(coverDescription(2))).click()
        assertTrue(device.wait(Until.hasObject(By.text("作品详情")), 10_000))
        device.pressBack()
        assertColumnLabel(3)
        assertRow(listOf(1, 2, 3).map(::coverDescription))

        recreateLibrary()
        assertColumnLabel(3)
        assertRow(listOf(1, 2, 3).map(::coverDescription))
    }

    @Test fun gallerySevenColumnsAreAppliedAndRestored() = runBlocking {
        for (id in 3..9) changeType(id, "image")
        launchLibrary()
        selectImageFilter()
        if (!device.wait(Until.hasObject(By.desc(originalTitles.getValue(3))), 10_000)) {
            failUi("The image filter did not expose the first fixture tile: ${originalTitles.getValue(3)}")
        }
        chooseColumns(7)
        assertRow((3..9).map { originalTitles.getValue(it) })
        assertEquals(7, context.getSharedPreferences("he_manager", 0).getInt("mobile_image_gallery_columns", -1))
        recreateLibrary()
        assertColumnLabel(7)
        assertRow((3..9).map { originalTitles.getValue(it) })
    }

    @Test fun tabletSixColumnsAreAppliedAndRetainedAcrossRecreation() = runBlocking {
        assumeTrue("Six-column selection is available on tablet windows",
            context.resources.configuration.smallestScreenWidthDp >= 600)
        for (id in 4..6) originalTitles[id] = api.get("/media/$id").getString("title")
        chooseColumns(6)
        assertEquals(6, context.getSharedPreferences("he_manager", 0).getInt("mobile_library_grid_columns", -1))
        assertRow((1..6).map(::coverDescription))
        recreateLibrary()
        assertColumnLabel(6)
        assertEquals(6, context.getSharedPreferences("he_manager", 0).getInt("mobile_library_grid_columns", -1))
        assertRow((1..6).map(::coverDescription))
    }

    private suspend fun changeType(id: Int, type: String) {
        if (id !in originalTypes) {
            val original = api.get("/media/$id")
            originalTypes[id] = original.getString("media_type")
            originalTitles[id] = original.getString("title")
        }
        api.send("/media/$id", obj("media_type" to type), "PATCH")
    }

    private fun launchLibrary() {
        var previous: Activity? = null
        instrumentation.runOnMainSync { previous = resumedMainActivity() }
        activity = null
        // MIUI blocks background starts by the instrumentation UID; MainActivity is exported.
        val output = device.executeShellCommand("am start -n ${context.packageName}/com.hemanager.mobile.MainActivity -f 0x10008000")
        if (output.contains("Error", ignoreCase = true)) failUi("Could not launch isolated library: $output")
        val deadline = android.os.SystemClock.uptimeMillis() + 15_000
        do {
            var current: Activity? = null
            instrumentation.runOnMainSync { current = resumedMainActivity()?.takeIf { it !== previous } }
            if (current != null) { activity = current; break }
            android.os.SystemClock.sleep(100)
        } while (android.os.SystemClock.uptimeMillis() < deadline)
        if (activity == null || activity === previous) failUi("MainActivity did not resume after launch")
        if (!device.wait(Until.hasObject(By.desc("封面列数")), 15_000)) failUi("Library column control did not become visible")
    }

    private fun chooseColumns(count: Int) {
        device.wait(Until.findObject(By.desc("封面列数")), 10_000)!!.click()
        device.wait(Until.findObject(By.text("${count}列")), 5_000)!!.click()
        assertColumnLabel(count)
    }

    private fun selectImageFilter() {
        val firstCoverTop = cover(1).top
        val deadline = android.os.SystemClock.uptimeMillis() + 10_000
        do {
            try {
                // Match the kind chip in the header, never a cover placeholder or media caption.
                val filter = device.findObjects(By.text("图片")).filter { candidate ->
                    val bounds = candidate.visibleBounds
                    bounds.width() > 0 && bounds.height() >= 24 && bounds.centerY() < firstCoverTop
                }.minByOrNull { it.visibleBounds.top }
                if (filter != null) { filter.click(150); return }
            } catch (_: StaleObjectException) { }
            android.os.SystemClock.sleep(100)
        } while (android.os.SystemClock.uptimeMillis() < deadline)
        failUi("The visible image kind filter was not found above the first library cover")
    }

    private fun assertColumnLabel(count: Int) {
        val label = "${count}列"
        val deadline = android.os.SystemClock.uptimeMillis() + 10_000
        var observed: String? = null
        do {
            try {
                val control = device.findObject(By.desc("封面列数"))
                observed = control?.text
                // Compose can expose description and text as separate sibling semantics nodes.
                if (control != null) {
                    val bounds = control.visibleBounds
                    val containedLabel = device.findObjects(By.text(label)).any { candidate ->
                        val textBounds = candidate.visibleBounds
                        textBounds.width() > 0 && textBounds.height() > 0 &&
                            bounds.contains(textBounds.centerX(), textBounds.centerY())
                    }
                    if (control.text == label || control.findObject(By.text(label)) != null || containedLabel) return
                }
            } catch (_: StaleObjectException) { }
            android.os.SystemClock.sleep(100)
        } while (android.os.SystemClock.uptimeMillis() < deadline)
        device.takeScreenshot(java.io.File(context.filesDir, "cover-columns-failure.png"))
        device.dumpWindowHierarchy(java.io.File(context.filesDir, "cover-columns-failure.xml"))
        error("Column control did not retain $count columns; own text was $observed")
    }

    private fun cover(id: Int): Rect {
        val node = device.wait(Until.findObject(By.desc(coverDescription(id))), 10_000)
            ?: error("Cover $id is missing")
        return Rect(node.visibleBounds)
    }

    private fun coverDescription(id: Int) = "封面：${originalTitles.getValue(id)}"

    private fun assertRow(descriptions: List<String>) {
        val deadline = android.os.SystemClock.uptimeMillis() + 10_000
        do {
            val row = try {
                descriptions.mapNotNull { desc -> device.findObject(By.desc(desc))?.visibleBounds?.let(::Rect) }
            } catch (_: StaleObjectException) { emptyList() }
            if (row.size == descriptions.size && row.all { it.width() > 0 && it.height() > 0 } &&
                row.all { abs(it.top - row.first().top) <= 2 && abs(it.width() - row.first().width()) <= 2 } &&
                row.zipWithNext().all { (left, right) -> right.left > left.left }) return
            android.os.SystemClock.sleep(100)
        } while (android.os.SystemClock.uptimeMillis() < deadline)
        device.takeScreenshot(java.io.File(context.filesDir, "cover-columns-failure.png"))
        device.dumpWindowHierarchy(java.io.File(context.filesDir, "cover-columns-failure.xml"))
        error("Cards are not visible in one row: $descriptions")
    }

    private fun recreateLibrary() {
        var previous: Activity? = null
        instrumentation.runOnMainSync {
            previous = resumedMainActivity()
            checkNotNull(previous).recreate()
        }
        val deadline = android.os.SystemClock.uptimeMillis() + 10_000
        do {
            var replacement: Activity? = null
            instrumentation.runOnMainSync { replacement = resumedMainActivity()?.takeIf { it !== previous } }
            replacement?.let { activity = it; return }
            android.os.SystemClock.sleep(100)
        } while (android.os.SystemClock.uptimeMillis() < deadline)
        failUi("MainActivity did not complete recreation")
    }

    private fun failUi(message: String): Nothing {
        device.takeScreenshot(java.io.File(context.filesDir, "cover-columns-failure.png"))
        device.dumpWindowHierarchy(java.io.File(context.filesDir, "cover-columns-failure.xml"))
        error(message)
    }

    private fun resumedMainActivity(): Activity? = ActivityLifecycleMonitorRegistry.getInstance()
        .getActivitiesInStage(Stage.RESUMED).firstOrNull { it.javaClass.name == "com.hemanager.mobile.MainActivity" }
}
