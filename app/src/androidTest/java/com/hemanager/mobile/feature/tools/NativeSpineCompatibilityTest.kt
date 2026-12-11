package com.hemanager.mobile.feature.tools

import android.app.Activity
import android.content.Intent
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Loads the real Spine 4.1 binary/atlas through the native GDX renderer. */
@RunWith(AndroidJUnit4::class)
class NativeSpineCompatibilityTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private var host: Activity? = null
    private var spine: Activity? = null
    private var copiedDirectory: File? = null
    private var originalIdleTimeout: Long? = null

    @Test fun officialSpine41AssetsInitializeNativeRendererAndAnimationMenus() {
        check(context.packageName == "com.hemanager.mobile.uitest") {
            "Spine compatibility tests must never launch the real app"
        }
        // Use app-private fixtures; scoped external storage can hide shell-owned files.
        val fixtures = File(context.filesDir, "spine-qa")
        val names = listOf("spineboy-pro.skel", "spineboy.atlas", "spineboy.png")
        names.forEach { name ->
            val file = File(fixtures, name)
            assertTrue("Push the official Spine 4.1 fixture first: ${file.absolutePath}", file.isFile && file.length() > 0)
        }
        val parent = File(context.cacheDir, "bd2").canonicalFile
        val directory = File(parent, "qa-spine").canonicalFile
        check(directory.parentFile == parent && directory.name == "qa-spine")
        check(!directory.exists()) { "QA cache directory already exists; check the previous run: $directory" }
        check(directory.mkdirs()) { "Could not create test-owned cache directory: $directory" }
        copiedDirectory = directory
        names.forEach { File(fixtures, it).copyTo(File(directory, it)) }

        originalIdleTimeout = Configurator.getInstance().waitForIdleTimeout
        Configurator.getInstance().waitForIdleTimeout = 0
        var previousHost: Activity? = null
        instrumentation.runOnMainSync { previousHost = resumed(MAIN) }
        val output = device.executeShellCommand("am start -n ${context.packageName}/$MAIN -f 0x10008000")
        if (output.contains("Error", ignoreCase = true)) failUi("Could not launch foreground QA host: $output")
        host = awaitActivity(MAIN, previousHost)
        instrumentation.runOnMainSync {
            checkNotNull(host).startActivity(Intent().setClassName(context.packageName, SPINE)
                .putExtra("directory", directory.absolutePath)
                .putExtra("skeleton", "spineboy-pro.skel").putExtra("atlas", "spineboy.atlas")
                .putExtra("title", "QA Spine 4.1 compatibility"))
        }
        spine = awaitActivity(SPINE)
        waitNode("动画").also { assertTrue("Animation control is not a native Android button", it.className == "android.widget.Button") }.click(150)
        waitNode("选择动画")
        val deadline = SystemClock.uptimeMillis() + 10_000
        var animationFound = false
        do {
            checkRendererError()
            animationFound = device.hasObject(By.text("walk")) || device.hasObject(By.text("idle"))
            if (animationFound) break
            SystemClock.sleep(100)
        } while (SystemClock.uptimeMillis() < deadline)
        if (!animationFound) failUi("The loaded Spine 4.1 skeleton did not expose walk or idle animations")
        device.pressBack() // Close the animation chooser without depending on list scrolling.
        waitNode("皮肤").click(150)
        waitNode("选择皮肤")
        checkRendererError()
        device.takeScreenshot(File(context.filesDir, "spine-compatibility.png"))
    }

    @After fun cleanOnlyTestOwnedFilesAndActivities() {
        if (context.packageName != "com.hemanager.mobile.uitest") return
        try {
            instrumentation.runOnMainSync { spine?.finish(); host?.finish() }
        } finally {
            try {
                copiedDirectory?.let { directory ->
                    check(directory.canonicalFile.parentFile == File(context.cacheDir, "bd2").canonicalFile && directory.name == "qa-spine")
                    assertTrue("Could not remove test-owned cache directory: $directory", directory.deleteRecursively())
                }
            } finally {
                originalIdleTimeout?.let { Configurator.getInstance().waitForIdleTimeout = it }
            }
        }
    }

    private fun waitNode(label: String): UiObject2 {
        val deadline = SystemClock.uptimeMillis() + 15_000
        do {
            checkRendererError()
            device.findObject(By.text(label))?.let { return it }
            SystemClock.sleep(100)
        } while (SystemClock.uptimeMillis() < deadline)
        failUi("Native Spine UI missing: $label")
    }

    private fun checkRendererError() {
        if (device.hasObject(By.text("动画加载失败"))) failUi("Native Spine renderer rejected the official 4.1 asset")
    }

    private fun awaitActivity(name: String, previous: Activity? = null): Activity {
        val deadline = SystemClock.uptimeMillis() + 15_000
        do {
            var activity: Activity? = null
            instrumentation.runOnMainSync { activity = resumed(name)?.takeIf { it !== previous } }
            activity?.let { return it }
            SystemClock.sleep(100)
        } while (SystemClock.uptimeMillis() < deadline)
        failUi("Native Spine test activity did not resume: $name")
    }

    private fun resumed(name: String) = ActivityLifecycleMonitorRegistry.getInstance()
        .getActivitiesInStage(Stage.RESUMED).firstOrNull { it.javaClass.name == name }

    private fun failUi(message: String): Nothing {
        device.takeScreenshot(File(context.filesDir, "spine-compatibility-failure.png"))
        device.dumpWindowHierarchy(File(context.filesDir, "spine-compatibility-failure.xml"))
        error(message)
    }

    private companion object {
        const val MAIN = "com.hemanager.mobile.MainActivity"
        const val SPINE = "com.hemanager.mobile.feature.tools.NativeSpineActivity"
    }
}
