package com.hemanager.mobile.player.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.hemanager.mobile.player.model.PlayerStatus
import com.hemanager.mobile.player.model.PlayerUiState
import com.hemanager.mobile.player.ui.controls.BottomControlBar
import com.hemanager.mobile.player.ui.controls.CenterControls
import com.hemanager.mobile.player.ui.controls.TopControlBar
import kotlinx.coroutines.delay

@Composable
fun PlayerControlsOverlay(
    state: PlayerUiState,
    onBack: () -> Unit,
    onToggleFavorite: () -> Unit,
    onTogglePlay: () -> Unit,
    onRewind: () -> Unit,
    onForward: () -> Unit,
    onTrackPositioned: (androidx.compose.ui.geometry.Rect) -> Unit,
    onScrubStart: () -> Unit,
    onScrubMove: (Float) -> Unit,
    onScrubEnd: (Float) -> Unit,
    onScrubCancel: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onCyclePlaybackMode: () -> Unit,
    onSpeedClick: () -> Unit,
    onAspectClick: () -> Unit,
    onTracksClick: () -> Unit,
    onLockClick: () -> Unit,
    onRotate: () -> Unit,
    onAutoHide: () -> Unit,
    autoHideEnabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val timeout = LocalAccessibilityManager.current?.calculateRecommendedTimeoutMillis(
        3500L, containsIcons = true, containsText = true, containsControls = true
    ) ?: 3500L
    LaunchedEffect(
        timeout,
        state.controlsVisible,
        state.isPlaying,
        state.scrubbing,
        state.status,
        autoHideEnabled,
    ) {
        if (!autoHideEnabled) return@LaunchedEffect
        if (!state.controlsVisible) return@LaunchedEffect
        if (!state.isPlaying) return@LaunchedEffect
        if (state.scrubbing) return@LaunchedEffect
        if (state.status is PlayerStatus.Error) return@LaunchedEffect
        delay(timeout)
        onAutoHide()
    }

    val loading = state.status is PlayerStatus.Loading || state.status is PlayerStatus.Buffering ||
        state.status is PlayerStatus.Restoring || state.status is PlayerStatus.SwitchingVideo
    val short = LocalConfiguration.current.screenHeightDp < 400
    Box(modifier = modifier.fillMaxSize().safeDrawingPadding()) {
        if (loading && !state.controlsVisible && !state.inPictureInPicture) {
            CircularProgressIndicator(
                color = PlayerColors.Primary,
                modifier = Modifier.align(Alignment.Center),
            )
        }

        AnimatedVisibility(
            visible = (state.controlsVisible || state.scrubbing) &&
                state.status !is PlayerStatus.Error &&
                !state.locked &&
                !state.inPictureInPicture,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(160)),
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(110.dp)
                        .background(Brush.verticalGradient(listOf(Color(0xDA0C0D16), Color.Transparent)))
                        .align(Alignment.TopCenter),
                )
                TopControlBar(
                    title = state.title,
                    favorite = state.media?.favorite == true,
                    onLockClick = onLockClick,
                    onRotate = onRotate,
                    onBack = onBack,
                    onToggleFavorite = onToggleFavorite,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = if (short) 6.dp else 16.dp),
                )

                if (!state.scrubbing) CenterControls(
                    status = state.status,
                    isPlaying = state.isPlaying,
                    loading = loading,
                    onRewind = onRewind,
                    onTogglePlay = onTogglePlay,
                    onForward = onForward,
                    modifier = Modifier.align(Alignment.Center).padding(bottom = if (short) 48.dp else 0.dp),
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(170.dp)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xA30C0D16))))
                        .align(Alignment.BottomCenter),
                )
                BottomControlBar(
                    positionMs = state.positionMs,
                    durationMs = state.durationMs,
                    bufferedMs = state.bufferedPositionMs,
                    canSkipPrevious = state.canSkipPrevious,
                    canSkipNext = state.canSkipNext,
                    speed = state.playbackSpeed,
                    playbackMode = state.playbackMode,
                    onScrubCancel = onScrubCancel,
                    onTrackPositioned = onTrackPositioned,
                    onScrubStart = onScrubStart,
                    onScrubMove = onScrubMove,
                    onScrubEnd = onScrubEnd,
                    onSkipPrevious = onSkipPrevious,
                    onSkipNext = onSkipNext,
                    onCyclePlaybackMode = onCyclePlaybackMode,
                    onSpeedClick = onSpeedClick,
                    onAspectClick = onAspectClick,
                    onTracksClick = onTracksClick,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 12.dp, vertical = if (short) 6.dp else 14.dp),
                )
            }
        }
    }
}
