package com.hemanager.mobile.player

import com.hemanager.mobile.player.PlayerOrientationController.Axis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayerOrientationControllerTest {
    @Test
    fun buttonFullscreenNeverBouncesToPortraitWhenTheDeviceCatchesUp() {
        val controller = PlayerOrientationController()
        controller.offerSensor(0, 0, true)
        assertEquals(Axis.LANDSCAPE, controller.toggleFullscreen(10))
        assertEquals(Axis.LANDSCAPE, controller.settle(500, true))
        assertEquals(Axis.LANDSCAPE, controller.awaitingManualAlignment)

        assertEquals(Axis.LANDSCAPE, controller.offerSensor(90, 600, true))
        assertEquals(900L, controller.nextSettleAtMillis)
        assertEquals(Axis.LANDSCAPE, controller.settle(899, true))
        assertEquals(Axis.LANDSCAPE, controller.awaitingManualAlignment)
        assertEquals(Axis.LANDSCAPE, controller.settle(900, true))
        assertNull(controller.awaitingManualAlignment)
        assertNull(controller.nextSettleAtMillis)
        assertEquals(Axis.LANDSCAPE, controller.settle(5_000, true))
    }

    @Test
    fun exitStaysPortraitWhileThePhoneIsStillLandscape() {
        val controller = PlayerOrientationController()
        controller.offerSensor(90, 0, true)
        assertEquals(Axis.LANDSCAPE, controller.settle(300, true))
        assertEquals(Axis.PORTRAIT, controller.exitFullscreen(400))
        assertEquals(Axis.PORTRAIT, controller.offerSensor(270, 500, true))
        assertEquals(Axis.PORTRAIT, controller.settle(2_000, true))
        assertEquals(Axis.PORTRAIT, controller.awaitingManualAlignment)

        controller.offerSensor(0, 2_100, true)
        assertEquals(Axis.PORTRAIT, controller.settle(2_400, true))
        assertNull(controller.awaitingManualAlignment)
        controller.offerSensor(90, 2_500, true)
        assertEquals(Axis.PORTRAIT, controller.settle(2_799, true))
        assertEquals(Axis.LANDSCAPE, controller.settle(2_800, true))
    }

    @Test
    fun rapidButtonsToggleThePendingTargetRatherThanTheOldWindowConfiguration() {
        val controller = PlayerOrientationController()
        assertEquals(Axis.LANDSCAPE, controller.toggleFullscreen(0))
        assertEquals(Axis.PORTRAIT, controller.toggleFullscreen(10))
        assertEquals(Axis.LANDSCAPE, controller.toggleFullscreen(20))
        assertEquals(Axis.LANDSCAPE, controller.awaitingManualAlignment)
        controller.offerSensor(0, 30, true)
        assertEquals(Axis.LANDSCAPE, controller.settle(1_000, true))
    }

    @Test
    fun disabledAutoRotateKeepsTheManualTargetAndDoesNotReleaseItsGate() {
        val controller = PlayerOrientationController()
        controller.toggleFullscreen(0)
        controller.offerSensor(90, 10, false)
        assertEquals(Axis.LANDSCAPE, controller.settle(310, false))
        assertEquals(Axis.LANDSCAPE, controller.awaitingManualAlignment)
        controller.offerSensor(0, 400, false)
        assertEquals(Axis.LANDSCAPE, controller.settle(1_000, false))
        assertEquals(Axis.LANDSCAPE, controller.settle(1_100, true))
        assertEquals(Axis.LANDSCAPE, controller.awaitingManualAlignment)

        controller.offerSensor(90, 1_200, true)
        controller.settle(1_500, true)
        assertNull(controller.awaitingManualAlignment)
        controller.offerSensor(0, 1_600, true)
        assertEquals(Axis.PORTRAIT, controller.settle(1_900, true))
    }

    @Test
    fun disabledAutoRotateFreezesAnAlreadyFollowingPlayerUntilEnabledAgain() {
        val controller = PlayerOrientationController()
        controller.offerSensor(90, 0, true)
        controller.settle(300, true)
        controller.offerSensor(0, 400, false)
        assertEquals(Axis.LANDSCAPE, controller.settle(1_000, false))
        assertEquals(Axis.PORTRAIT, controller.settle(1_001, true))
    }

    @Test
    fun diagonalAndUnknownSamplesBreakTheStabilityInterval() {
        val controller = PlayerOrientationController()
        controller.offerSensor(90, 0, true)
        controller.offerSensor(45, 200, true)
        assertNull(controller.nextSettleAtMillis)
        assertEquals(Axis.PORTRAIT, controller.settle(1_000, true))
        controller.offerSensor(90, 1_100, true)
        controller.offerSensor(-1, 1_200, true)
        assertNull(controller.nextSettleAtMillis)
        controller.offerSensor(90, 1_300, true)
        assertEquals(Axis.PORTRAIT, controller.settle(1_599, true))
        assertEquals(Axis.LANDSCAPE, controller.settle(1_600, true))
    }

    @Test
    fun briefAxisNoiseCannotRotateTheWindow() {
        val controller = PlayerOrientationController()
        controller.offerSensor(90, 0, true)
        controller.offerSensor(0, 200, true)
        controller.offerSensor(270, 400, true)
        assertEquals(Axis.PORTRAIT, controller.settle(699, true))
        assertEquals(Axis.LANDSCAPE, controller.settle(700, true))
        controller.offerSensor(0, 800, true)
        controller.offerSensor(90, 900, true)
        assertEquals(Axis.LANDSCAPE, controller.settle(1_200, true))
    }

    @Test
    fun anAlreadyAlignedDeviceMustRemainStableAfterTheButtonAndNeedsNoNewEvent() {
        val controller = PlayerOrientationController()
        controller.offerSensor(90, 0, true)
        controller.settle(300, true)
        controller.request(Axis.LANDSCAPE, 400)
        assertEquals(700L, controller.nextSettleAtMillis)
        controller.settle(699, true)
        assertEquals(Axis.LANDSCAPE, controller.awaitingManualAlignment)
        controller.settle(700, true)
        assertNull(controller.awaitingManualAlignment)
    }

    @Test
    fun pauseDiscardsOldSensorEvidenceButKeepsAnUnfulfilledButtonRequest() {
        val controller = PlayerOrientationController()
        controller.toggleFullscreen(0)
        controller.offerSensor(90, 10, true)
        controller.resetSensorTracking()
        assertNull(controller.nextSettleAtMillis)
        assertEquals(Axis.LANDSCAPE, controller.settle(5_000, true))
        assertEquals(Axis.LANDSCAPE, controller.awaitingManualAlignment)
        controller.offerSensor(90, 5_100, true)
        controller.settle(5_400, true)
        assertNull(controller.awaitingManualAlignment)
    }

    @Test
    fun naturalLandscapeDevicesSwapThePhysicalAxes() {
        val controller = PlayerOrientationController(naturalLandscape = true)
        controller.offerSensor(0, 0, true)
        assertEquals(Axis.LANDSCAPE, controller.settle(300, true))
        controller.offerSensor(90, 400, true)
        assertEquals(Axis.PORTRAIT, controller.settle(700, true))
        controller.offerSensor(180, 800, true)
        assertEquals(Axis.LANDSCAPE, controller.settle(1_100, true))
        controller.offerSensor(270, 1_200, true)
        assertEquals(Axis.PORTRAIT, controller.settle(1_500, true))
    }

    @Test
    fun invalidAnglesCannotCreateASettleTimerOrRotateThePlayer() {
        val controller = PlayerOrientationController()
        for (angle in listOf(-1, -90, 360, 999)) {
            assertEquals(Axis.PORTRAIT, controller.offerSensor(angle, 0, true))
            assertNull(controller.nextSettleAtMillis)
        }
    }
}
