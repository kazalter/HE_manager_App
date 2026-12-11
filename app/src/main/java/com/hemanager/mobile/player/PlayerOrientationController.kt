package com.hemanager.mobile.player

/**
 * Keeps manual fullscreen requests authoritative until the device has physically caught up.
 *
 * Every result is an explicit display axis. The host maps it to PORTRAIT or LANDSCAPE;
 * handing ownership back to Android's USER orientation would reintroduce the rotation race.
 * Sensor timestamps must use the same monotonic clock as [settle].
 */
internal class PlayerOrientationController(
    private val naturalLandscape: Boolean = false,
    private val stableMillis: Long = 300L,
    initialAxis: Axis = Axis.PORTRAIT,
) {
    enum class Axis { PORTRAIT, LANDSCAPE }

    init { require(stableMillis > 0L) }

    var requestedAxis: Axis = initialAxis
        private set

    /** Non-null after a button/back request, until that physical axis is stable with auto-rotate on. */
    var awaitingManualAlignment: Axis? = null
        private set

    private var candidate: Axis? = null
    private var candidateSince: Long? = null
    private var candidateStable = false

    /** Schedule one host callback at this time; a stable/unknown candidate needs no timer. */
    val nextSettleAtMillis: Long?
        get() = if (candidateStable) null else candidateSince?.let { it + stableMillis }

    /** Uses the pending target, so quick taps work before Configuration catches up. */
    fun toggleFullscreen(now: Long): Axis = request(
        if (requestedAxis == Axis.PORTRAIT) Axis.LANDSCAPE else Axis.PORTRAIT,
        now,
    )

    /** Back/exit must see a stable physical portrait before another physical landscape can enter. */
    fun exitFullscreen(now: Long): Axis = request(Axis.PORTRAIT, now)

    fun request(axis: Axis, now: Long): Axis {
        requestedAxis = axis
        awaitingManualAlignment = axis
        // Keep a known physical sample, but require a fresh stability interval after the button.
        // This also works when an already-still device produces no further sensor callbacks.
        candidateSince = if (candidate != null) now else null
        candidateStable = false
        return requestedAxis
    }

    /** Unknown and diagonal positions invalidate the pending stability interval, never the target. */
    fun offerSensor(angle: Int, now: Long, autoRotate: Boolean): Axis {
        val physical = physicalAxis(angle)
        if (physical == null) {
            resetSensorTracking()
            return requestedAxis
        }
        if (physical != candidate) {
            candidate = physical
            candidateSince = now
            candidateStable = false
        }
        return settle(now, autoRotate)
    }

    /** Called by a host timer so a still device can complete its 300 ms stability interval. */
    fun settle(now: Long, autoRotate: Boolean): Axis {
        val physical = candidate ?: return requestedAxis
        val since = candidateSince ?: return requestedAxis
        if (now < since || now - since < stableMillis) return requestedAxis
        candidateStable = true
        if (!autoRotate) return requestedAxis

        val manual = awaitingManualAlignment
        if (manual != null && manual != physical) return requestedAxis
        awaitingManualAlignment = null
        requestedAxis = physical
        return requestedAxis
    }

    /** Pause/PiP clears sensor evidence without forgetting an unfulfilled manual request. */
    fun resetSensorTracking() {
        candidate = null
        candidateSince = null
        candidateStable = false
    }

    private fun physicalAxis(angle: Int): Axis? {
        if (angle !in 0..359) return null
        val alongNaturalAxis = when (angle) {
            in 0..30, in 150..210, in 330..359 -> true
            in 60..120, in 240..300 -> false
            else -> return null
        }
        return if (alongNaturalAxis == naturalLandscape) Axis.LANDSCAPE else Axis.PORTRAIT
    }
}
