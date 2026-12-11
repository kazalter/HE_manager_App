package com.hemanager.mobile.player

import android.app.PictureInPictureParams
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Surface
import android.util.Rational
import android.view.OrientationEventListener
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import com.hemanager.mobile.ApiClient
import com.hemanager.mobile.player.state.SystemControls
import com.hemanager.mobile.player.ui.PlayerColorScheme

/**
 * Host Activity for the Compose player.
 *
 * The Activity survives rotation and retains playback. Manual fullscreen and sensor
 * changes share one direction policy, so handing the phone sideways cannot undo a tap.
 *
 * Phase 2 additions:
 *  - Reads `playlist_ids` int-array extra and feeds it to the ViewModel's PlaylistController.
 *  - Creates [SystemControls] tied to this Activity's window so brightness gestures can
 *    override window brightness without affecting the global system value.
 */
@UnstableApi
class PlayerActivity : ComponentActivity() {

    private var orientationSensor: OrientationEventListener? = null
    private lateinit var orientationController: PlayerOrientationController
    private val orientationHandler = Handler(Looper.getMainLooper())
    private var orientationManaged = false
    // Some tablets ignore requestedOrientation. The user's fullscreen choice must
    // still control the layout, Back behavior and system bars in that window.
    private var fullscreenOverride by mutableStateOf<Boolean?>(null)
    private var orientationResumed = false
    private var lastPhysicalAngle = OrientationEventListener.ORIENTATION_UNKNOWN
    private val settleOrientation = Runnable {
        if (orientationManaged && orientationResumed && !isInPictureInPictureModeCompat()) {
            applyRequestedAxis(orientationController.settle(SystemClock.elapsedRealtime(), autoRotateEnabled()))
            scheduleOrientationSettle()
        }
    }

    private val playerViewModel by viewModels<PlayerViewModel>(
        factoryProducer = {
            val serverUrl = ApiClient.trimSlash(intent.getStringExtra("server_url"))
            val token = intent.getStringExtra("token") ?: ""
            PlayerViewModel.factory(serverUrl, token)
        },
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        @Suppress("DEPRECATION")
        window.statusBarColor = Color.BLACK
        @Suppress("DEPRECATION")
        window.navigationBarColor = Color.BLACK
        @Suppress("DEPRECATION")
        window.attributes = window.attributes.apply {
            rotationAnimation = WindowManager.LayoutParams.ROTATION_ANIMATION_JUMPCUT
        }

        val mediaId = intent.getIntExtra("id", 0)
        val title = intent.getStringExtra("title").orEmpty()
        val progress = intent.getIntExtra("progress", 0).coerceAtLeast(0)
        val duration = intent.getIntExtra("duration", 0).coerceAtLeast(0)
        val restart = intent.getBooleanExtra("restart", false)
        val playlist = intent.getIntArrayExtra("playlist_ids")?.toList().orEmpty()

        playerViewModel.bind(
            mediaId = mediaId,
            title = title,
            initialProgressSeconds = progress,
            durationSeconds = duration,
            restart = restart,
        )
        if (playlist.isNotEmpty()) {
            playerViewModel.setPlaylist(playlist)
        }

        val systemControls = SystemControls(this)
        val initialAxis = savedInstanceState?.getString("player_orientation_axis")
            ?.let { runCatching { PlayerOrientationController.Axis.valueOf(it) }.getOrNull() }
            ?: displayAxis()
        orientationController = PlayerOrientationController(
            naturalLandscape = isNaturallyLandscape(), initialAxis = initialAxis,
        )
        orientationManaged = savedInstanceState?.getBoolean("player_orientation_managed") == true
        if (orientationManaged) applyRequestedAxis(orientationController.request(initialAxis, SystemClock.elapsedRealtime()))
        setupOrientationSensor()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = onBackOrFinish()
        })
        playerViewModel.player.addListener(pipListener)
        updatePipParams()

        setContent {
            MaterialTheme(colorScheme = PlayerColorScheme) {
                PlayerScreen(
                    viewModel = playerViewModel,
                    systemControls = systemControls,
                    onBack = { onBackOrFinish() },
                    onToggleFullscreen = { toggleFullscreen() },
                    fullscreen = fullscreenOverride,
                )
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applySystemBarsForFullscreen()
    }

    override fun onStart() {
        super.onStart()
        playerViewModel.onActivityStarted()
    }

    override fun onResume() {
        super.onResume()
        orientationResumed = true
        if (!isInPictureInPictureModeCompat()) {
            orientationSensor?.enable()
            if (orientationManaged) applyRequestedAxis(orientationController.requestedAxis)
        }
        applySystemBarsForFullscreen()
        updatePipParams()
    }

    override fun onPause() {
        orientationResumed = false
        orientationSensor?.disable()
        orientationHandler.removeCallbacks(settleOrientation)
        orientationController.resetSensorTracking()
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("player_orientation_managed", orientationManaged)
        outState.putString("player_orientation_axis", orientationController.requestedAxis.name)
        super.onSaveInstanceState(outState)
    }

    override fun onStop() {
        // 画中画时窗口依然可见，不能暂停；其余情况（回桌面、切 App、锁屏）一律暂停，
        // 否则播放器没有通知栏控件，声音会在后台一直响而用户无从控制。
        val inPip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode
        playerViewModel.onActivityStopped(keepPlaying = inPip)
        super.onStop()
    }

    override fun onDestroy() {
        orientationSensor?.disable()
        orientationSensor = null
        orientationHandler.removeCallbacks(settleOrientation)
        playerViewModel.player.removeListener(pipListener)
        super.onDestroy()
    }

    private val pipListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            updatePipParams()
        }
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            updatePipParams()
        }
        override fun onVideoSizeChanged(videoSize: VideoSize) {
            updatePipParams()
        }
    }

    private fun updatePipParams() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return
        val player = playerViewModel.player
        val isActivelyPlaying = player.isPlaying || (player.playWhenReady && player.playbackState != Player.STATE_ENDED)
        val size = player.videoSize
        val ratio = if (size.width > 0 && size.height > 0) {
            val raw = size.width.toFloat() / size.height.toFloat()
            if (raw in 0.45f..2.35f) Rational(size.width, size.height) else Rational(16, 9)
        } else {
            Rational(16, 9)
        }
        runCatching {
            val builder = PictureInPictureParams.Builder().setAspectRatio(ratio)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                builder.setAutoEnterEnabled(isActivelyPlaying)
            }
            setPictureInPictureParams(builder.build())
        }
    }

    /**
     * 用户按 Home / 切换任务时进入画中画。
     *
     * 只有正在播放或准备就绪播放且未结束时才进，画面比例取视频真实比例（越界时回落 16:9，系统对 PiP 比例有 0.42~2.39 的限制）。
     */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        if (isFinishing || isInPictureInPictureMode) return
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return
        val player = playerViewModel.player
        val isActivelyPlaying = player.isPlaying || (player.playWhenReady && player.playbackState != Player.STATE_ENDED)
        if (!isActivelyPlaying) return

        val size = player.videoSize
        val ratio = if (size.width > 0 && size.height > 0) {
            val raw = size.width.toFloat() / size.height.toFloat()
            if (raw in 0.45f..2.35f) Rational(size.width, size.height) else Rational(16, 9)
        } else {
            Rational(16, 9)
        }
        runCatching {
            val builder = PictureInPictureParams.Builder().setAspectRatio(ratio)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                builder.setAutoEnterEnabled(true)
            }
            enterPictureInPictureMode(builder.build())
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        // PiP 小窗里没有地方放我们那一整套控件（和竖屏的信息区），
        // 进入时切成纯视频，退出时恢复。
        playerViewModel.setPictureInPicture(isInPictureInPictureMode)
        orientationHandler.removeCallbacks(settleOrientation)
        orientationController.resetSensorTracking()
        if (isInPictureInPictureMode) orientationSensor?.disable()
        else if (orientationResumed) orientationSensor?.enable()
    }

    private fun onBackOrFinish() {
        if (isPlayerFullscreen()) {
            requestPlayerAxis(PlayerOrientationController.Axis.PORTRAIT)
            return
        }
        finish()
    }

    private fun toggleFullscreen() {
        requestPlayerAxis(if (isPlayerFullscreen())
            PlayerOrientationController.Axis.PORTRAIT else PlayerOrientationController.Axis.LANDSCAPE)
    }

    private fun requestPlayerAxis(axis: PlayerOrientationController.Axis) {
        orientationManaged = true
        applyRequestedAxis(orientationController.request(axis, SystemClock.elapsedRealtime()))
        // Arm the settle timer even when a still phone emits no new angle after a tap.
        onPhysicalOrientation(lastPhysicalAngle)
    }

    private fun setupOrientationSensor() {
        orientationSensor = object : OrientationEventListener(this) {
            override fun onOrientationChanged(orientation: Int) = onPhysicalOrientation(orientation)
        }.takeIf { it.canDetectOrientation() }
    }

    /** Both hardware events and regression tests enter the same debounced direction policy. */
    internal fun onPhysicalOrientation(angle: Int) {
        lastPhysicalAngle = angle
        if (!orientationManaged || !orientationResumed || isInPictureInPictureModeCompat()) return
        applyRequestedAxis(orientationController.offerSensor(
            angle, SystemClock.elapsedRealtime(), autoRotateEnabled(),
        ))
        scheduleOrientationSettle()
    }

    private fun scheduleOrientationSettle() {
        orientationHandler.removeCallbacks(settleOrientation)
        val deadline = orientationController.nextSettleAtMillis ?: return
        orientationHandler.postDelayed(settleOrientation,
            (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(1L))
    }

    private fun applyRequestedAxis(axis: PlayerOrientationController.Axis) {
        fullscreenOverride = axis == PlayerOrientationController.Axis.LANDSCAPE
        applySystemBarsForFullscreen()
        // A tablet keeps its current window and follows the system's physical rotation.
        // A fixed portrait request can otherwise letterbox it instead of leaving fullscreen.
        // Phones keep explicit targets: returning to USER can revive a stale system angle.
        val next = if (resources.configuration.smallestScreenWidthDp >= 600)
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        else if (axis == PlayerOrientationController.Axis.LANDSCAPE)
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        if (requestedOrientation != next) requestedOrientation = next
    }

    private fun autoRotateEnabled(): Boolean =
        Settings.System.getInt(contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 1

    private fun displayAxis() = if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
        PlayerOrientationController.Axis.LANDSCAPE else PlayerOrientationController.Axis.PORTRAIT

    @Suppress("DEPRECATION")
    private fun isNaturallyLandscape(): Boolean {
        val rotation = windowManager.defaultDisplay.rotation
        val quarterTurn = rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        return if (quarterTurn) !landscape else landscape
    }

    private fun isInPictureInPictureModeCompat() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode

    private fun isPlayerFullscreen() = fullscreenOverride
        ?: (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)

    private fun applySystemBarsForFullscreen() {
        val insetsController = WindowInsetsControllerCompat(window, window.decorView)
        if (isPlayerFullscreen()) {
            insetsController.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            insetsController.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            insetsController.show(WindowInsetsCompat.Type.systemBars())
        }
    }
}
