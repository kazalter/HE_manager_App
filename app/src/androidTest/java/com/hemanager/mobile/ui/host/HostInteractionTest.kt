package com.hemanager.mobile.ui.host

import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.view.MotionEvent
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.hemanager.mobile.MainActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Host regressions run only in an isolated package against tests/tools_fixture.py. */
@RunWith(AndroidJUnit4::class)
class HostInteractionTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private lateinit var activity: MainActivity

    @Before
    fun openIsolatedLibrary() {
        check(context.packageName == "com.hemanager.mobile.uitest") {
            "Use tests/qa-package.gradle with -PisolatedUiTest; never change the real app's credentials"
        }
        context.getSharedPreferences("he_manager", 0).edit()
            .putString("server_url", "http://127.0.0.1:18010")
            .putString("token", "qa-token")
            .commit()
        activity = instrumentation.startActivitySync(
            Intent().setClassName(context.packageName, MainActivity::class.java.name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        ) as MainActivity
        instrumentation.waitForIdleSync()
        assertTrue("Library navigation did not load", device.wait(Until.hasObject(By.text("更多")), 15_000))
    }

    @After
    fun closeIsolatedActivity() {
        if (::activity.isInitialized) instrumentation.runOnMainSync { activity.finish() }
        instrumentation.waitForIdleSync()
    }

    @Test
    fun disabledDrawerRestoresSystemBackRegion() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
        instrumentation.runOnMainSync {
            activity.setEdgeDrawerOpenRequester { }
            activity.setEdgeDrawerGestureEnabled(true)
        }
        awaitMain("An enabled drawer should reserve its edge gesture") {
            activity.window.decorView.systemGestureExclusionRects.isNotEmpty()
        }

        // Queue both updates together: a previously posted enable must not restore a stale region.
        instrumentation.runOnMainSync {
            activity.setEdgeDrawerGestureEnabled(true)
            activity.setEdgeDrawerGestureEnabled(false)
        }
        awaitMain("A disabled drawer must restore the system back gesture") {
            activity.window.decorView.systemGestureExclusionRects.isEmpty()
        }
        instrumentation.runOnMainSync { activity.onWindowFocusChanged(true) }
        instrumentation.waitForIdleSync()
        awaitMain("Returning window focus must not restore a disabled drawer's exclusion") {
            activity.window.decorView.systemGestureExclusionRects.isEmpty()
        }
    }

    @Test
    fun pinchSurvivesCallbackRebindingAndEndsWhenRemoved() {
        instrumentation.runOnMainSync {
            val recycler = RecordingRecyclerView(activity)
            var starts = 0
            var oldMoves = 0
            var latestMoves = 0
            var oldEnds = 0
            var latestEnds = 0
            var latestScale = 0f
            activity.setImageGalleryPinchTouchListener(recycler, true,
                onPinchStart = { starts++ }, onPinch = { _, _ -> oldMoves++ }, onPinchEnd = { oldEnds++ })

            val downTime = SystemClock.uptimeMillis()
            withTwoPointers(downTime, MotionEvent.ACTION_POINTER_DOWN or
                (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 200f) { event ->
                assertTrue(recycler.listener!!.onInterceptTouchEvent(recycler, event))
            }
            assertEquals(1, starts)
            withTwoPointers(downTime, MotionEvent.ACTION_MOVE, 220f) {
                recycler.listener!!.onTouchEvent(recycler, it)
            }
            assertEquals(1, oldMoves)

            // AndroidView.update rebinds these lambdas after the start callback changes Compose state.
            activity.setImageGalleryPinchTouchListener(recycler, true,
                onPinchStart = { starts++ },
                onPinch = { scale, _ -> latestMoves++; latestScale = scale },
                onPinchEnd = { latestEnds++ })
            withTwoPointers(downTime, MotionEvent.ACTION_MOVE, 240f) {
                recycler.listener!!.onTouchEvent(recycler, it)
            }
            assertEquals("Recomposition must preserve the in-flight pinch", 1, starts)
            assertEquals("Moves should use the newest callback", 1, latestMoves)
            assertEquals("Scale should retain the original start distance", 1.4f, latestScale, .01f)

            withTwoPointers(downTime, MotionEvent.ACTION_POINTER_UP or
                (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 240f) {
                recycler.listener!!.onTouchEvent(recycler, it)
            }
            withTwoPointers(downTime, MotionEvent.ACTION_CANCEL, 240f) {
                recycler.listener!!.onTouchEvent(recycler, it)
            }
            assertEquals(0, oldEnds)
            assertEquals("Pointer up followed by cancel must end exactly once", 1, latestEnds)

            withTwoPointers(downTime, MotionEvent.ACTION_POINTER_DOWN or
                (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 200f) {
                recycler.listener!!.onInterceptTouchEvent(recycler, it)
            }
            assertEquals(2, starts)
            activity.setImageGalleryPinchTouchListener(recycler, false, {}, { _, _ -> }, {})
            assertEquals("Removing an active listener must finish its gesture", 2, latestEnds)
            assertTrue("The disabled listener must be detached", recycler.listener == null)
            activity.setImageGalleryPinchTouchListener(recycler, false, {}, { _, _ -> }, {})
            assertEquals("Repeated removal must not emit another end", 2, latestEnds)
        }
    }

    @Test
    fun switchingTabsDismissesSearchKeyboardAndDoesNotRestoreFocus() {
        assertTrue(device.wait(Until.hasObject(By.desc("搜索作品标题")), 10_000))
        device.findObject(By.desc("搜索作品标题")).click()
        awaitMain("Search should show the keyboard before switching tabs") { keyboardVisible() }
        device.findObject(By.text("发现")).click()
        assertTrue("Discover did not open", device.wait(Until.hasObject(By.text("按兴趣探索")), 10_000))
        awaitMain("Switching away from search must dismiss the keyboard") { !keyboardVisible() }

        device.findObject(By.text("媒体库")).click()
        assertTrue(device.wait(Until.hasObject(By.desc("搜索作品标题")), 10_000))
        instrumentation.waitForIdleSync()
        awaitMain("Returning to the library must not reopen the search keyboard") { !keyboardVisible() }
        val search = device.findObject(By.desc("搜索作品标题"))
        assertNotNull(search)
        assertFalse("The inactive search field must not regain focus", search.isFocused)
    }

    /** Read Android view state on the UI thread while allowing animations and posted work to settle. */
    private fun awaitMain(message: String, timeoutMillis: Long = 5_000, predicate: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + timeoutMillis
        do {
            var matched = false
            instrumentation.runOnMainSync { matched = predicate() }
            if (matched) return
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        throw AssertionError(message)
    }

    private fun keyboardVisible(): Boolean = ViewCompat.getRootWindowInsets(activity.window.decorView)
        ?.isVisible(WindowInsetsCompat.Type.ime()) == true

    private class RecordingRecyclerView(activity: MainActivity) : RecyclerView(activity) {
        var listener: OnItemTouchListener? = null
        override fun addOnItemTouchListener(listener: OnItemTouchListener) {
            super.addOnItemTouchListener(listener)
            this.listener = listener
        }
        override fun removeOnItemTouchListener(listener: OnItemTouchListener) {
            super.removeOnItemTouchListener(listener)
            if (this.listener === listener) this.listener = null
        }
    }

    private fun withTwoPointers(downTime: Long, action: Int, secondX: Float, block: (MotionEvent) -> Unit) {
        val properties = Array(2) { index -> MotionEvent.PointerProperties().apply {
            id = index
            toolType = MotionEvent.TOOL_TYPE_FINGER
        } }
        val coordinates = Array(2) { index -> MotionEvent.PointerCoords().apply {
            x = if (index == 0) 100f else secondX
            y = 100f
            pressure = 1f
            size = 1f
        } }
        val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, 2,
            properties, coordinates, 0, 0, 1f, 1f, 0, 0,
            android.view.InputDevice.SOURCE_TOUCHSCREEN, 0)
        try { block(event) } finally { event.recycle() }
    }
}
