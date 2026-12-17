package com.hemanager.mobile.feature.tools

import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.hemanager.mobile.data.AppThemeMode
import com.hemanager.mobile.ui.theme.ArchiveTheme
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.net.URL

/** These tests refuse to run against the real package or any production host. */
@RunWith(AndroidJUnit4::class)
class NativeFlowsTest {
    private val instrumentation=InstrumentationRegistry.getInstrumentation()
    private val context=instrumentation.targetContext
    private val device=UiDevice.getInstance(instrumentation)
    @Before fun openQa() {
        check(context.packageName == "com.hemanager.mobile.uitest") {"Use tests/qa-package.gradle with -PisolatedUiTest; never run mutations on the real app"}
        context.getSharedPreferences("he_manager",0).edit().putString("server_url","http://127.0.0.1:18010").putString("token","qa-token").commit()
        // HyperOS may suppress activity launches from a background instrumentation process.
        device.executeShellCommand("am start -W -f 0x10008000 -n ${context.packageName}/com.hemanager.mobile.MainActivity")
        instrumentation.waitForIdleSync()
        device.waitForIdle(1500)
        check(device.wait(Until.hasObject(By.text("更多")),15000)) {"Library navigation did not load"}
        navigate("更多", "我的媒体库")
    }
    @Test fun personalPreferencesJourney() {
        navigate("统计看板", "媒体总数")
        navigate("个人偏好", "有效观看")
        for (range in listOf("7 天", "90 天", "30 天")) {
            navigate(range, "完成率")
            assertNotNull(element("100%"))
        }
        device.takeScreenshot(java.io.File(context.filesDir, "personal-preferences.png"))
        tap("看完")
        assertNotNull(element("QA video"))
    }

    @Test fun libraryFavoriteJourney() {
        tap("媒体库")
        tap("QA media 02")
        assertNotNull(element("作品详情"))
        if (device.hasObject(By.text("已收藏"))) tap("已收藏")
        tap("收藏")
        assertNotNull(element("已收藏"))
        tap("返回")
        tap("收藏")
        assertNotNull(element("QA media 02"))
        tap("QA media 02")
        tap("已收藏")
        tap("返回")
        assertNotNull(element("还没有收藏"))
        tap("发现")
        assertNotNull(element("收藏来源"))
        device.waitForIdle()
        device.takeScreenshot(java.io.File(context.filesDir, "discover.png"))
        tap("更多")
        assertNotNull(element("我的媒体库"))
        device.waitForIdle()
        device.takeScreenshot(java.io.File(context.filesDir, "account.png"))
        tap("媒体库")
        assertNotNull(element("全部作品"))
        device.waitForIdle()
        device.takeScreenshot(java.io.File(context.filesDir, "shelf.png"))
    }
    @Test fun wideDirectoryJourney() {
        lateinit var activity: android.app.Activity
        instrumentation.runOnMainSync {
            activity = androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance()
                .getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).first()
        }
        val previous = activity.requestedOrientation
        try {
            instrumentation.runOnMainSync { activity.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            device.waitForIdle()
            val deadline = System.currentTimeMillis() + 6000
            while (device.displayWidth < device.displayHeight && System.currentTimeMillis() < deadline) Thread.sleep(100)
            assertTrue(device.displayWidth > device.displayHeight)
            tap("统计看板")
            val stat = element("媒体总数")
            assertTrue("Directory should remain next to the detail pane",
                device.findObjects(By.text("统计看板")).any { it.visibleCenter.x < stat.visibleCenter.x && it.visibleCenter.x < device.displayWidth / 2 })
            device.waitForIdle()
            device.takeScreenshot(java.io.File(context.filesDir, "wide-directory.png"))
        } finally {
            instrumentation.runOnMainSync { activity.requestedOrientation = previous }
        }
    }
    @Test fun signInKeyboardJourney() {
        context.getSharedPreferences("he_manager",0).edit().remove("token").commit()
        val activity = instrumentation.startActivitySync(Intent().setClassName(context.packageName,"com.hemanager.mobile.MainActivity")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        tap("连接服务器")
        for ((label, value) in listOf("账号" to "qa-fixture", "密码" to "fake-password")) {
            val field = element(label)
            val editor = if (field.className == "android.widget.EditText") field else field.parent
            editor.click()
            var imeHeight = 0
            val deadline = System.currentTimeMillis() + 5000
            while (imeHeight == 0 && System.currentTimeMillis() < deadline) {
                instrumentation.runOnMainSync {
                    imeHeight = androidx.core.view.ViewCompat.getRootWindowInsets(activity.window.decorView)
                        ?.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime())?.bottom ?: 0
                }
                Thread.sleep(100)
            }
            assertTrue("IME did not open for $label", imeHeight > 0)
            editor.text = value
            device.pressBack()
        }
    }
    private fun element(label: String): UiObject2 {
        fun visible(): UiObject2? = try {
            if (android.os.Build.VERSION.SDK_INT >= 34) instrumentation.uiAutomation.clearCache()
            (device.findObject(By.text(label)) ?: device.findObject(By.desc(label)))?.takeIf { it.visibleBounds.height() >= 24 }
        } catch (_: StaleObjectException) { null }
        visible()?.let { return it }
        // API responses may create a dialog after Compose has already become idle.
        device.wait(Until.hasObject(By.text(label)),2500)
        visible()?.let { return it }
        // Scroll within the list at a controlled speed so partially visible rows can be tapped.
        val area = device.findObjects(By.pkg(context.packageName).scrollable(true)).maxByOrNull {
            it.visibleBounds.height() * it.visibleBounds.width()
        }
        if (area != null) {
            for (direction in listOf(Direction.DOWN, Direction.UP)) {
                for (step in 0 until 30) {
                    visible()?.let { return it }
                    val moved = try { area.scroll(direction, .6f, 650) } catch (_: StaleObjectException) { false }
                    visible()?.let { return it }
                    if (!moved) break
                }
            }
        }
        // Recycled Compose lists can replace the accessibility node while a scroll is in flight.
        for (down in listOf(true, false)) repeat(18) {
            visible()?.let { return it }
            val x = device.displayWidth / 2
            val upper = device.displayHeight / 4
            val lower = device.displayHeight * 3 / 4
            device.swipe(x, if (down) lower else upper, x, if (down) upper else lower, 65)
            device.waitForIdle(1000)
            visible()?.let { return it }
        }
        device.takeScreenshot(java.io.File(context.filesDir,"qa-failure.png"))
        device.dumpWindowHierarchy(java.io.File(context.filesDir,"qa-hierarchy.xml"))
        error("UI missing: $label")
    }
    private fun tap(label: String) {
        val node=element(label)
        println("QA tap $label at ${node.visibleBounds}")
        node.click();device.waitForIdle(1500)
        if (android.os.Build.VERSION.SDK_INT >= 34) instrumentation.uiAutomation.clearCache()
    }
    private fun navigate(label: String, next: String) {
        for (attempt in 0..1) {
            tap(label)
            if (device.wait(Until.hasObject(By.text(next)), 5000)) return
            // Retry only a read-only route whose previous action is still present.
            if (!device.hasObject(By.text(label))) break
        }
        device.takeScreenshot(java.io.File(context.filesDir,"qa-failure.png"))
        device.dumpWindowHierarchy(java.io.File(context.filesDir,"qa-hierarchy.xml"))
        error("Navigation missing $next after $label")
    }
    private fun field(label: String,value: String) {
        val labelNode=element(label)
        val editor=if(labelNode.className=="android.widget.EditText") labelNode else labelNode.parent
        check(editor.className=="android.widget.EditText") {"Not an editor: $label"}
        editor.text=value;device.waitForIdle(500)
        var keyboardVisible = false
        instrumentation.runOnMainSync {
            val activity = androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance()
                .getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).firstOrNull()
            keyboardVisible = activity?.let { androidx.core.view.ViewCompat.getRootWindowInsets(it.window.decorView)
                ?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime()) } == true
        }
        if (keyboardVisible) device.pressBack()
    }
    private fun events(): JSONArray = JSONArray(URL("http://127.0.0.1:18010/events").readText())
    private fun expect(path: String,predicate: (org.json.JSONObject)->Boolean={true}) {
        val until=System.currentTimeMillis()+6000
        do {
            val e=events()
            if((0 until e.length()).any {e.getJSONObject(it).optString("path")==path&&predicate(e.getJSONObject(it).getJSONObject("body"))}) return
            Thread.sleep(150)
        } while(System.currentTimeMillis()<until)
        fail("Expected API mutation $path")
    }
    @Test fun mediaEditingAndPagination() {
        tap("媒体管理");tap("QA media 01")
        field("标题","本地编辑验证")
        tap("保存信息")
        expect("/media/1") {it.optString("title")=="本地编辑验证"}
        tap("返回");tap("下一页")
        assertNotNull(element("QA media 25"))
    }
    @Test fun userCreationAndEditing() {
        tap("用户管理");tap("添加用户")
        field("用户名（3–40 字符）","qa_native");field("密码（10–128 字符）","qa-only-password")
        tap("保存");expect("/users") {it.optString("username")=="qa_native"}
        assertNotNull(element("qa_native"))
    }
    @Test fun folderAndProxyConfiguration() {
        tap("服务器设置");tap("添加 / 更新目录")
        field("服务器绝对路径","/qa/native");tap("保存并扫描");tap("确认")
        expect("/folders") {it.optString("path")=="/qa/native"}
        field("代理 URL（留空关闭）","http://qa-proxy.invalid:8080");tap("保存代理设置")
        expect("/external/proxy") {it.optString("proxy")=="http://qa-proxy.invalid:8080"}
    }
    @Test fun recommendationUsesNativeResult() {
        tap("发现");tap("漫画推荐");field("偏好、题材、画风或剧情","QA preference");tap("生成推荐")
        expect("/recommend/manga") {it.optString("query")=="QA preference"}
        assertNotNull(element("QA preference matched"))
    }
    @Test fun compactDarkCatalog() {
        instrumentation.runOnMainSync {
            val activity = androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance()
                .getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).first() as ComponentActivity
            activity.setContent {
                ArchiveTheme(AppThemeMode.DARK) {
                    Box(Modifier.widthIn(max = 360.dp).fillMaxHeight()) {
                        NativeExternalScreen("http://127.0.0.1:18010", "qa-token", {}, {})
                    }
                }
            }
        }
        assertNotNull(element("碧蓝航线"))
        device.takeScreenshot(java.io.File(context.filesDir, "compact-catalog.png"))
        tap("Pawchive")
        navigate("浏览帖子", "返回喜欢的作者")
        tap("打开附件")
        assertNotNull(element("开始阅读"))
        device.pressBack()
        assertNotNull(element("打开附件"))
        device.pressBack()
        assertNotNull(element("浏览帖子"))
    }

    private fun fullScreenAndBack(expected: String) {
        val browser = By.clazz("android.webkit.WebView")
        val initial = device.wait(Until.findObject(browser), 5000)!!.visibleBounds
        tap("全屏")
        assertTrue(device.wait(Until.hasObject(By.desc("退出全屏")), 5000))
        android.os.SystemClock.sleep(650)
        val bounds = device.findObject(browser).visibleBounds
        assertEquals(android.graphics.Rect(0, 0, device.displayWidth, device.displayHeight), bounds)
        assertFalse(device.hasObject(By.text("更多")))
        device.pressBack()
        assertTrue(device.wait(Until.hasObject(By.desc("全屏")), 5000))
        android.os.SystemClock.sleep(450)
        assertEquals(initial, device.findObject(browser).visibleBounds)
        assertNotNull(element(expected))
    }

    @Test fun discoveryCatalogs() {
        tap("发现")
        tap("碧蓝航线")
        assertNotNull(element("QA model A ready"))
        assertNotNull(element("QA trigger"))
        tap("QA model B")
        assertNotNull(element("QA model B ready"))
        fullScreenAndBack("QA model B ready")
        tap("QA model A")
        assertNotNull(element("QA model A ready"))
        device.pressBack()
        tap("BD2 动态")
        assertNotNull(element("QA character"))
        tap("QA character")
        assertNotNull(element("QA scene"))
        fullScreenAndBack("QA scene")
        device.pressBack()
        tap("交错战线")
        tap("QA CrossCore")
        fullScreenAndBack("QA tap")
        device.pressBack()
        tap("X 收藏")
        assertNotNull(element("QA X post"))
        device.pressBack()
        tap("ASMR")
        assertNotNull(element("QA external 30"))
    }

    @Test fun wnacgSelectionDownloadAndAutoSync() {
        tap("外部收藏与下载");tap("WNACG");tap("同步与下载")
        tap("开启自动同步");expect("/auto-sync/wnacg/1") {it.optBoolean("auto_sync_enabled")}
        tap("选择本页未入库作品");tap("下载选中作品");tap("确认")
        expect("/external/wnacg/downloads") {it.optJSONArray("item_ids")!!.length()>0&&it.optString("download_root_path")=="/qa/downloads"}
    }
    @Test fun pawchiveNativeImagesAndDownloadPreview() {
        tap("发现");tap("Pawchive");navigate("浏览帖子", "返回喜欢的作者");navigate("打开附件", "开始阅读");navigate("开始阅读", "1 / 2")
        assertNotNull(element("1 / 2"))
        check(device.wait(Until.hasObject(By.desc("image1.png")),10000))
        check(device.wait(Until.gone(By.desc("正在加载图片")),10000))
        android.os.SystemClock.sleep(800) // Let the full-screen window finish its entrance transition.
        val imageBounds=device.findObject(By.desc("image1.png")).visibleBounds
        val x=device.displayWidth/2;val y=device.displayHeight/2
        // Real drags must page in both directions and stop at the collection bounds.
        device.swipe(device.displayWidth*4/5,y,device.displayWidth/5,y,80)
        check(device.wait(Until.hasObject(By.text("2 / 2")),5000))
        android.os.SystemClock.sleep(700)
        device.swipe(device.displayWidth/5,y,device.displayWidth*4/5,y,80)
        check(device.wait(Until.hasObject(By.text("1 / 2")),5000))
        // Wait for the page snap to finish before starting a separate zoom gesture.
        android.os.SystemClock.sleep(700)
        val automation=instrumentation.uiAutomation
        repeat(2) {
            val down=android.os.SystemClock.uptimeMillis()
            val first=android.view.MotionEvent.obtain(down,down,android.view.MotionEvent.ACTION_DOWN,x.toFloat(),y.toFloat(),0)
            first.source=android.view.InputDevice.SOURCE_TOUCHSCREEN
            automation.injectInputEvent(first,true);first.recycle()
            android.os.SystemClock.sleep(40)
            val last=android.view.MotionEvent.obtain(down,android.os.SystemClock.uptimeMillis(),android.view.MotionEvent.ACTION_UP,x.toFloat(),y.toFloat(),0)
            last.source=android.view.InputDevice.SOURCE_TOUCHSCREEN
            automation.injectInputEvent(last,true);last.recycle()
            android.os.SystemClock.sleep(70)
        }
        assertNotNull(element("已放大 · 拖动查看细节"))
        device.swipe(device.displayWidth*4/5,y,device.displayWidth/5,y,80)
        assertNotNull(element("1 / 2"));tap("重置缩放")
        device.findObject(By.desc("image1.png")).pinchOpen(0.3f)
        assertNotNull(element("已放大 · 拖动查看细节"));tap("重置缩放")
        // Overlay controls never resize the image; paging also works in immersive mode.
        android.os.SystemClock.sleep(700)
        device.click(x,y)
        check(device.wait(Until.gone(By.text("1 / 2")),5000))
        assertEquals(imageBounds,device.findObject(By.desc("image1.png")).visibleBounds)
        device.swipe(device.displayWidth*4/5,y,device.displayWidth/5,y,80)
        android.os.SystemClock.sleep(700)
        device.click(x,y);assertNotNull(element("2 / 2"))
        device.swipe(device.displayWidth*4/5,y,device.displayWidth/5,y,80)
        assertNotNull(element("2 / 2"));tap("上一张");assertNotNull(element("1 / 2"))
        tap("间隔 5 秒");tap("2 秒");tap("自动连播")
        check(device.wait(Until.hasObject(By.text("2 / 2")),10000))
        check(device.wait(Until.hasObject(By.text("自动连播")),7000)) // stops at last image
        device.takeScreenshot(java.io.File(context.filesDir,"paw-reader.png"))
        tap("关闭")
        tap("下载整篇帖子");tap("确认")
        expect("/external/pawchive/downloads/preview");expect("/external/pawchive/downloads")
    }
    @Test fun pawchiveReaderRetriesFailedImage() {
        URL("http://127.0.0.1:18010/qa/paw-image-failure?enabled=true").readText()
        try {
            tap("发现");tap("Pawchive");navigate("浏览帖子", "返回喜欢的作者");navigate("打开附件", "开始阅读");navigate("开始阅读", "1 / 2")
            assertNotNull(element("图片加载失败"))
            URL("http://127.0.0.1:18010/qa/paw-image-failure?enabled=false").readText()
            tap("重试加载")
            check(device.wait(Until.gone(By.text("图片加载失败")),5000))
            check(device.wait(Until.gone(By.desc("正在加载图片")),10000))
            tap("间隔 5 秒");tap("2 秒");tap("自动连播")
            check(device.wait(Until.hasObject(By.text("2 / 2")),10000))
            tap("关闭")
        } finally { URL("http://127.0.0.1:18010/qa/paw-image-failure?enabled=false").readText() }
    }
    @Test fun pawchiveReaderLandscapeAndLargeText() {
        tap("发现");tap("Pawchive");navigate("浏览帖子", "返回喜欢的作者");navigate("打开附件", "开始阅读");navigate("开始阅读", "1 / 2")
        val font=device.executeShellCommand("settings get system font_scale").trim()
        val density=device.executeShellCommand("wm density").substringAfter("Override density: ", "").trim().toIntOrNull()
        try {
            device.executeShellCommand("wm density 460") // 375dp phone width
            device.executeShellCommand("settings put system font_scale 2.0")
            android.os.SystemClock.sleep(1500)
            assertNotNull(element("下一张"));tap("下一张");assertNotNull(element("2 / 2"))
            // Override the host's portrait preference only for this isolated QA app.
            val activity=androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance()
            instrumentation.runOnMainSync {
                activity.getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).first().requestedOrientation=android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            }
            android.os.SystemClock.sleep(1500)
            assertNotNull(element("关闭"));assertNotNull(element("上一张"));tap("上一张")
            assertNotNull(element("1 / 2"))
            device.takeScreenshot(java.io.File(context.filesDir,"paw-reader-landscape.png"))
        } finally {
            device.executeShellCommand(if(font=="null") "settings delete system font_scale" else "settings put system font_scale $font")
            device.executeShellCommand(if(density==null) "wm density reset" else "wm density $density")
            instrumentation.runOnMainSync {
                androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance()
                    .getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).firstOrNull()?.requestedOrientation=android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            }
        }
    }
    @Test fun dedupConfirmationCancelDoesNotMutate() {
        val before=events().length()
        tap("重复管理");tap("保留原记录");tap("取消")
        assertEquals(before,events().length())
        tap("两者不是重复");tap("确认")
        expect("/dedup/candidates/1/resolve") {it.optString("action")=="keep_both"}
    }
    @Test fun largeTextNativeEditorRemainsUsable() {
        val density=device.executeShellCommand("wm density").substringAfter("Override density: ","").trim().toIntOrNull()
        val font=device.executeShellCommand("settings get system font_scale").trim()
        try {
            device.executeShellCommand("wm density 460")
            device.executeShellCommand("settings put system font_scale 2.0")
            android.os.SystemClock.sleep(1500)
            tap("用户管理");tap("添加用户")
            assertNotNull(element("用户名（3–40 字符）"))
            assertNotNull(element("密码（10–128 字符）"))
            tap("取消")
            tap("返回");tap("统计看板")
            assertNotNull(element("媒体总数"));assertNotNull(element("总容量"))
        } finally {
            device.executeShellCommand(if(density==null) "wm density reset" else "wm density $density")
            device.executeShellCommand(if(font=="null") "settings delete system font_scale" else "settings put system font_scale $font")
        }
    }
}
