package com.hemanager.mobile.feature.library

import android.app.Activity
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import com.hemanager.mobile.WebtoonZoomLayout
import android.graphics.Rect
import android.os.SystemClock
import android.view.MotionEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.hemanager.mobile.data.AppThemeMode
import com.hemanager.mobile.ui.theme.ArchiveTheme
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
        Configurator.getInstance().waitForIdleTimeout = 500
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

    @Test fun compactDarkDrawerWithLargeTextKeepsShortcutsReachable() {
        // Limit just this test view. No system display or font settings are changed.
        val selection = java.util.concurrent.atomic.AtomicReference("")
        instrumentation.runOnMainSync {
            val host = checkNotNull(activity)
            host.setContentView(ComposeView(host).apply {
                setContent {
                    val density = LocalDensity.current.density
                    CompositionLocalProvider(LocalDensity provides Density(density, fontScale = 1.5f)) {
                        ArchiveTheme(AppThemeMode.DARK) {
                            Box(Modifier.size(288.dp, 300.dp)) {
                                LibraryDrawer(
                                    width = 288.dp, serverUrl = "https://fixture.example.test:8100",
                                    favorites = false, totalCount = 12345,
                                    filters = listOf(FilterOption("全部", ""), FilterOption("视频", "video")),
                                    selectedValue = "", selectedStatusValue = "viewing", loading = false,
                                    onSelected = {}, onStatusSelected = {}, onRefresh = {},
                                    onSettings = { selection.set("settings") },
                                    onOpenCreators = { selection.set("creators") }, onLogout = {}, onClose = {},
                                )
                            }
                        }
                    }
                }
            })
        }
        val first = device.wait(Until.findObject(By.text("全部媒体")), 4000) ?: failUi("No compact drawer")
        val x = first.visibleBounds.centerX()
        val density = context.resources.displayMetrics.density
        repeat(3) {
            device.swipe(x, (240 * density).toInt(), x, (68 * density).toInt(), 28)
        }
        SystemClock.sleep(500)
        device.wait(Until.findObject(By.text("创作者")), 3000)?.click() ?: failUi("No creator shortcut")
        instrumentation.waitForIdleSync()
        assertEquals("creators", selection.get())
        device.wait(Until.findObject(By.text("设置")), 3000)?.click() ?: failUi("No settings shortcut")
        instrumentation.waitForIdleSync()
        assertEquals("settings", selection.get())
    }

    @Test fun sidebarDismissalAndSettingsReturn() {
        fun openDrawer() {
            device.wait(Until.findObject(By.desc("媒体库菜单")), 5000)?.click() ?: failUi("No drawer button")
            if (!device.wait(Until.hasObject(By.desc("关闭侧边栏")), 5000)) failUi("Drawer did not open")
            SystemClock.sleep(550)
        }
        fun checkClosed() {
            if (!device.wait(Until.gone(By.desc("关闭侧边栏")), 5000)) failUi("Drawer still open")
            assertTrue(device.wait(Until.hasObject(By.desc("封面列数")), 5000))
        }
        device.takeScreenshot(java.io.File(context.filesDir, "library-rail.png"))
        openDrawer()
        device.takeScreenshot(java.io.File(context.filesDir, "library-drawer.png"))
        device.findObject(By.desc("关闭侧边栏"))!!.click()
        checkClosed()
        openDrawer()
        device.findObject(By.desc("退出登录"))!!.click()
        assertTrue(device.wait(Until.hasObject(By.text("退出登录？")), 4000))
        device.findObject(By.text("取消"))!!.click()
        assertTrue(device.wait(Until.gone(By.text("退出登录？")), 4000))
        device.pressBack()
        checkClosed()
        openDrawer()
        device.findObject(By.text("设置"))!!.click()
        assertTrue(device.wait(Until.hasObject(By.desc("主题：跟随系统")), 7000))
        SystemClock.sleep(500)
        device.takeScreenshot(java.io.File(context.filesDir, "settings-rail.png"))
        device.wait(Until.findObject(By.text("媒体库")), 5000)!!.click()
        checkClosed()
    }

    @Test fun actionsCloseOnRightSwipeWithoutOpeningDrawer() {
        chooseColumns(if (context.resources.configuration.smallestScreenWidthDp >= 600) 5 else 2)
        val first = cover(1)
        val y = first.centerY()
        val distance = (180 * context.resources.displayMetrics.density).toInt()
        device.swipe(first.right - 22, y, (first.right - distance).coerceAtLeast(first.left + 3), y, 30)
        // HyperOS can cache the old full-width cover node across a layout-only slide.
        // Read the actual button bounds once the spring has finished moving.
        SystemClock.sleep(550)
        if (android.os.Build.VERSION.SDK_INT >= 34) instrumentation.uiAutomation.clearCache()
        val tag = device.wait(Until.findObject(By.desc("标签")), 5000) ?: failUi("No actions revealed")
        val start = tag.visibleBounds
        device.swipe(start.centerX(), start.centerY(), start.centerX() + distance, start.centerY(), 32)
        SystemClock.sleep(550)
        if (android.os.Build.VERSION.SDK_INT >= 34) instrumentation.uiAutomation.clearCache()
        assertTrue("Action buttons stayed open", device.wait(Until.gone(By.desc("标签")), 4000))
        assertTrue(!device.hasObject(By.text("全部媒体")))
        assertTrue(!device.hasObject(By.text("管理标签")))
        device.findObject(By.desc("媒体库菜单")).click()
        assertTrue(device.wait(Until.hasObject(By.text("全部媒体")), 5000))
        device.pressBack()
    }

    @Test fun videoCoverPlaysAndInfoOpensDetails() {
        chooseColumns(if (context.resources.configuration.smallestScreenWidthDp >= 600) 6 else 3)
        device.wait(Until.findObject(By.desc("作品详情：${originalTitles.getValue(1)}")), 5000)!!.click()
        assertTrue(device.wait(Until.hasObject(By.text("作品详情")), 5000))
        device.pressBack()
        val video = cover(1)
        SystemClock.sleep(550)
        device.click(video.centerX(), video.centerY())
        var playing = false
        for (attempt in 0..50) {
            instrumentation.runOnMainSync {
                playing = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                    .any { it.javaClass.name.endsWith(".PlayerActivity") }
            }
            if (playing) break
            SystemClock.sleep(100)
        }
        assertTrue("Video tap did not go directly to the player", playing)
        device.pressBack()
        assertTrue("Back should immediately show the library", device.wait(Until.hasObject(By.desc("封面列数")), 5000))
    }

    private fun pinch(cx: Float, cy: Float, width: Int, from: Float, to: Float, sample: () -> Unit = {}) {
        val down = SystemClock.uptimeMillis()
        fun inject(action: Int, span: Float, count: Int = 2) {
            val props = Array(count) { i -> MotionEvent.PointerProperties().apply {
                id = i
                toolType = MotionEvent.TOOL_TYPE_FINGER
            } }
            val points = Array(count) { i -> MotionEvent.PointerCoords().apply {
                x = cx + (if (i == 0) -span else span) * width / 2
                y = cy
                pressure = 1f
                size = 1f
            } }
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, count, props, points,
                0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_TOUCHSCREEN, 0)
            try { check(instrumentation.uiAutomation.injectInputEvent(event, true)) } finally { event.recycle() }
        }
        inject(MotionEvent.ACTION_DOWN, from, 1)
        inject(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), from)
        try {
            for (step in 1..12) {
                inject(MotionEvent.ACTION_MOVE, from + (to - from) * step / 12)
                if (step == 6 || step == 12) sample()
            }
        } finally {
            inject(MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), to)
            inject(MotionEvent.ACTION_UP, to, 1)
        }
        SystemClock.sleep(450)
    }

    @Test fun readerZoomScrubAndSwitchPreservePosition() {
        val width = device.displayWidth
        val height = device.displayHeight
        val x = width / 2
        val y = height / 2
        fun zoomInTree(view: View): WebtoonZoomLayout? {
            if (view is WebtoonZoomLayout) return view
            if (view is ViewGroup) for (i in 0 until view.childCount) {
                zoomInTree(view.getChildAt(i))?.let { return it }
            }
            return null
        }
        fun reader() = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
            .firstOrNull { it.javaClass.name.endsWith(".MangaActivity") }
        fun zoom(): Float {
            var value = -1f
            instrumentation.runOnMainSync {
                val root = checkNotNull(reader()).window.decorView
                val viewer = checkNotNull(zoomInTree(root))
                check(viewer.isShown && viewer.width == width && viewer.height == height)
                value = viewer.currentScale
            }
            return value
        }
        fun controls() {
            if (!device.hasObject(By.text("卷轴"))) device.click(x, y)
            if (!device.wait(Until.hasObject(By.text("卷轴")), 2500)) failUi("Could not display reader controls")
            SystemClock.sleep(350)
        }
        fun assertPage(number: Int) {
            if (!device.wait(Until.hasObject(By.text("$number / 8")), 2500)) failUi("Expected page $number")
        }
        try {
            instrumentation.runOnMainSync {
                checkNotNull(activity).startActivity(Intent().setClassName(context.packageName, "com.hemanager.mobile.MangaActivity")
                    .putExtra("id", 2).putExtra("media_type", "manga").putExtra("server_url", "http://127.0.0.1:18010")
                    .putExtra("token", "qa-token").putExtra("title", "初夏 · 阅读测试").putExtra("restart", true))
            }
            assertPage(1)
            SystemClock.sleep(800)
            device.findObject(By.text("卷轴"))!!.click()
            SystemClock.sleep(600)
            assertEquals(1f, zoom(), 0.01f)
            device.findObject(By.desc("下一页"))!!.click()
            assertPage(2)
            SystemClock.sleep(350)
            device.takeScreenshot(java.io.File(context.filesDir, "reader-overlay.png"))
            device.click(x, y)
            assertTrue("Single tap must hide the overlay", device.wait(Until.gone(By.text("卷轴")), 1800))
            SystemClock.sleep(250)
            device.click(x, y)
            SystemClock.sleep(85) // Android ignores a second down inside the minimum double-tap interval.
            device.click(x, y)
            SystemClock.sleep(600)
            assertEquals(2.5f, zoom(), 0.05f)
            controls()
            assertPage(2)
            device.findObject(By.desc("还原缩放"))!!.click()
            SystemClock.sleep(500)
            assertEquals(1f, zoom(), 0.01f)
            pinch(x.toFloat(), y.toFloat(), width, .21f, .62f)
            assertTrue("Pinch-out did not magnify", zoom() > 1.5f)
            pinch(x.toFloat(), y.toFloat(), width, .68f, .12f)
            assertEquals(1f, zoom(), 0.01f)
            controls()
            assertPage(2)
            val slider = device.findObject(By.desc("阅读进度"))!!.visibleBounds
            device.swipe(slider.left + slider.width()/7, slider.centerY(), slider.right - 1, slider.centerY(), 25)
            assertPage(8)
            device.findObject(By.text("翻页"))!!.click()
            SystemClock.sleep(500)
            assertPage(8)
            instrumentation.runOnMainSync { checkNotNull(reader()).recreate() }
            SystemClock.sleep(900)
            assertPage(8)
            device.pressBack()
            assertTrue(device.wait(Until.hasObject(By.desc("封面列数")), 5000))
        } finally {
            instrumentation.runOnMainSync { reader()?.finish() }
        }
    }

    @Test fun portraitPhotoUsesFullLandscapeWindowAndReturnsWithoutRotation() = runBlocking<Unit> {
        assumeTrue(device.displayWidth > device.displayHeight)
        val width = device.displayWidth
        val height = device.displayHeight
        val rotation = device.displayRotation
        changeType(3, "image")
        changeType(4, "image")
        launchLibrary()
        selectImageFilter()
        val photo = device.wait(Until.findObject(By.desc(originalTitles.getValue(3))), 8000)
            ?: failUi("Photo not visible")
        photo.click()
        SystemClock.sleep(1300)
        var bounds = Rect()
        instrumentation.runOnMainSync {
            val viewer = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                .firstOrNull { it.javaClass.name.endsWith(".PhotoActivity") } ?: return@runOnMainSync
            bounds = Rect(0, 0, viewer.window.decorView.width, viewer.window.decorView.height)
        }
        assertEquals(Rect(0, 0, width, height), bounds)
        assertEquals(rotation, device.displayRotation)
        val frame = instrumentation.uiAutomation.takeScreenshot()
        try {
            for (x in listOf(width / 15, 14 * width / 15)) {
                val pixel = frame.getPixel(x, height / 2)
                assertTrue("Portrait margins must use the muted photo colors",
                    android.graphics.Color.green(pixel) > 35 && android.graphics.Color.green(pixel) < 110 &&
                    android.graphics.Color.green(pixel) > android.graphics.Color.red(pixel))
            }
            assertTrue("Original photo should stay centered", android.graphics.Color.green(frame.getPixel(width/2, height/2)) > 115)
        } finally { frame.recycle() }
        device.pressBack()
        assertTrue(device.wait(Until.hasObject(By.desc(originalTitles.getValue(3))), 5000))
        assertEquals(rotation, device.displayRotation)
        assertEquals(width, device.displayWidth)
        assertColumnLabel(3)
    }

    @Test fun photoReturnKeepsWallAndTileBoundsStable() = runBlocking<Unit> {
        changeType(3, "image")
        changeType(4, "image")
        launchLibrary()
        selectImageFilter()
        val photo = device.wait(Until.findObject(By.desc(originalTitles.getValue(3))), 8000)
            ?: failUi("Photo not visible")
        val root = checkNotNull(activity).window.decorView
        val frames = linkedSetOf<Pair<Rect, Rect>>()
        fun bounds(view: View): Rect {
            val location = IntArray(2)
            view.getLocationInWindow(location)
            return Rect(location[0], location[1], location[0] + view.width, location[1] + view.height)
        }
        val listener = android.view.ViewTreeObserver.OnPreDrawListener {
            findWall(root)?.let { wall ->
                wall.getChildAt(0)?.let { frames.add(bounds(wall) to bounds(it)) }
            }
            true
        }
        SystemClock.sleep(400)
        instrumentation.runOnMainSync {
            listener.onPreDraw()
            root.viewTreeObserver.addOnPreDrawListener(listener)
        }
        try {
            photo.click()
            assertTrue(device.wait(Until.gone(By.desc(originalTitles.getValue(3))), 5000))
            SystemClock.sleep(700)
            device.pressBack()
            assertTrue(device.wait(Until.hasObject(By.desc(originalTitles.getValue(3))), 5000))
            SystemClock.sleep(800)
        } finally {
            instrumentation.runOnMainSync { root.viewTreeObserver.removeOnPreDrawListener(listener) }
        }
        assertEquals("Wall and first tile moved across frames: $frames", 1, frames.size)
    }

    @Test fun imageWallScrollsPastFirstBatchWithoutPageControls() = runBlocking<Unit> {
        for (id in 3..55) changeType(id, "image")
        launchLibrary()
        selectImageFilter()
        assertTrue(device.wait(Until.hasObject(By.desc(originalTitles.getValue(3))), 8000))
        assertTrue(!device.hasObject(By.desc("下一页")))
        val last = By.desc(originalTitles.getValue(55))
        val x = device.displayWidth / 2
        val height = device.displayHeight
        for (attempt in 1..16) {
            if (device.wait(Until.hasObject(last), 400)) break
            device.swipe(x, height * 4 / 5, x, height / 3, 24)
        }
        assertTrue("Photo 53 should be reachable by scrolling", device.wait(Until.hasObject(last), 4000))
        assertTrue(!device.hasObject(By.desc("下一页")))
    }

    @Test fun wallScrollDoesNotOpenDrawerAndLongPressShowsDetails() = runBlocking<Unit> {
        for (id in 3..22) changeType(id, "image")
        launchLibrary()
        selectImageFilter()
        val first = device.wait(Until.findObject(By.desc(originalTitles.getValue(3))), 5000)!!.visibleBounds
        val y = device.displayHeight * 3 / 4
        device.swipe(first.left + 10, y, first.left + 220, y / 2, 50)
        SystemClock.sleep(650)
        assertTrue(!device.hasObject(By.text("全部媒体")))
        val tile = device.findObjects(By.descStartsWith("QA media ")).first { it.visibleBounds.height() > 80 }
        tile.longClick()
        assertTrue(device.wait(Until.hasObject(By.text("作品详情")), 5000))
        device.pressBack()
    }

    private fun findWall(view: View): GalleryZoomView? {
        if (view is GalleryZoomView) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) {
            findWall(view.getChildAt(i))?.let { return it }
        }
        return null
    }

    @Test fun pinchFillsBothEdgesBeforeReleaseAndZoomsBack() = runBlocking {
        assumeTrue(device.displayWidth > device.displayHeight)
        for (id in 3..55) changeType(id, "image")
        launchLibrary()
        selectImageFilter()
        val first = device.wait(Until.findObject(By.desc(originalTitles.getValue(3))), 10_000)?.visibleBounds
            ?: failUi("First photo not visible after switching to the gallery")
        assertColumnLabel(3)
        SystemClock.sleep(750)
        val width = device.displayWidth - first.left
        val cx = first.left + width / 2f
        val cy = (first.top + device.displayHeight) / 2f
        val wallBounds = Rect()
        instrumentation.runOnMainSync {
            val wall = checkNotNull(findWall(checkNotNull(activity).window.decorView))
            check(wall.getGlobalVisibleRect(wallBounds))
        }
        fun sample() {
            SystemClock.sleep(100)
            val frame = instrumentation.uiAutomation.takeScreenshot()
            try {
                // Test the actual viewport edge, excluding system bars. The fixture's yellow
                // borders cover most of each scanline even when a row is only partly visible.
                val lastPhotoY = (wallBounds.bottom - 1 downTo wallBounds.top).firstOrNull { y ->
                    (wallBounds.left until wallBounds.right step 16).count { x ->
                        val pixel = frame.getPixel(x, y)
                        android.graphics.Color.red(pixel) > 160 && android.graphics.Color.blue(pixel) < 90
                    } > wallBounds.width() / 48
                }
                assertEquals("Photo wall leaves a blank strip at the bottom", wallBounds.bottom - 1, lastPhotoY)
                for (x in listOf(first.left + width / 32, device.displayWidth - width / 32)) {
                    val colored = (first.top + 12 until device.displayHeight - 120 step 24).count { y ->
                        val color = frame.getPixel(x, y)
                        // Fixture thumbnails have a bright yellow margin. The app background is neutral.
                        android.graphics.Color.red(color) > 160 && android.graphics.Color.blue(color) < 90
                    }
                    assertTrue("Gallery edge at $x lost its photos during pinch ($colored samples)", colored >= 12)
                }
            } finally { frame.recycle() }
        }
        pinch(cx, cy, width, .70f, .30f, ::sample)
        assertColumnLabel(7)
        sample()
        // Start off a row boundary in the middle of the wall. Neither end should
        // clamp the vertical location of the photo under the fingers.
        val y = cy - wallBounds.top
        var index = -1
        var fraction = 0f
        instrumentation.runOnMainSync {
            val wall = checkNotNull(findWall(checkNotNull(activity).window.decorView))
            wall.scrollBy(0, wall.height / 2)
            val tile = checkNotNull(wall.findChildViewUnder(cx - wallBounds.left, y))
            index = wall.getChildAdapterPosition(tile)
            fraction = (y - tile.top) / tile.height
        }
        pinch(cx, cy, width, .30f, .70f, ::sample)
        assertColumnLabel(3)
        sample()
        var settledY = Float.NaN
        instrumentation.runOnMainSync {
            val wall = checkNotNull(findWall(checkNotNull(activity).window.decorView))
            wall.layoutManager?.findViewByPosition(index)?.let { settledY = it.top + fraction * it.height }
        }
        assertEquals("Pinch moved the anchor on release", y, settledY, 1f)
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
        // HyperOS exposes Compose nodes before its launch animation accepts touches.
        SystemClock.sleep(800)
        if (android.os.Build.VERSION.SDK_INT >= 34) instrumentation.uiAutomation.clearCache()
    }

    private fun chooseColumns(count: Int) {
        device.wait(Until.findObject(By.desc("封面列数")), 10_000)!!.click()
        device.wait(Until.findObject(By.text("${count}列")), 5_000)?.click() ?: failUi("Column option $count missing")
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
