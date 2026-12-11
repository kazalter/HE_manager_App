package com.hemanager.mobile.ui.host

import android.view.MotionEvent
import androidx.compose.ui.geometry.Offset
import androidx.recyclerview.widget.RecyclerView
import java.lang.ref.WeakReference
import kotlin.math.sqrt

/** Keeps the native gesture alive when AndroidView updates its Compose callbacks. */
internal class GalleryPinchTouchListener(
    recyclerView: RecyclerView,
    private val onActiveChanged: (Boolean) -> Unit,
) : RecyclerView.OnItemTouchListener {
    private val view = WeakReference(recyclerView)
    private var pinching = false
    private var startDistance = 0f
    private var onStart: (Offset) -> Unit = {}
    private var onScale: (Float, Offset) -> Unit = { _, _ -> }
    private var onEnd: () -> Unit = {}
    val isActive: Boolean get() = pinching

    fun updateCallbacks(start: (Offset) -> Unit, scale: (Float, Offset) -> Unit, end: () -> Unit) {
        onStart = start
        onScale = scale
        onEnd = end
    }

    fun cancel() {
        if (!pinching) return
        pinching = false
        onActiveChanged(false)
        view.get()?.parent?.requestDisallowInterceptTouchEvent(false)
        onEnd()
    }

    private fun distance(event: MotionEvent): Float {
        val dx = event.getX(0) - event.getX(1)
        val dy = event.getY(0) - event.getY(1)
        return sqrt(dx * dx + dy * dy)
    }

    private fun focal(event: MotionEvent) = Offset(
        (event.getX(0) + event.getX(1)) / 2f,
        (event.getY(0) + event.getY(1)) / 2f,
    )

    private fun start(event: MotionEvent, distance: Float) {
        pinching = true
        startDistance = distance
        onActiveChanged(true)
        view.get()?.parent?.requestDisallowInterceptTouchEvent(true)
        onStart(focal(event))
    }

    private fun isEnd(event: MotionEvent) = event.actionMasked == MotionEvent.ACTION_UP ||
        event.actionMasked == MotionEvent.ACTION_CANCEL || event.actionMasked == MotionEvent.ACTION_POINTER_UP

    override fun onInterceptTouchEvent(rv: RecyclerView, event: MotionEvent): Boolean {
        if (isEnd(event)) {
            val wasPinching = pinching
            cancel()
            return wasPinching
        }
        if (event.pointerCount >= 2) {
            val distance = distance(event)
            if (distance > 1f && !pinching) start(event, distance)
            return pinching
        }
        return pinching
    }

    override fun onTouchEvent(rv: RecyclerView, event: MotionEvent) {
        if (isEnd(event)) {
            cancel()
        } else if (event.pointerCount >= 2) {
            val distance = distance(event)
            if (distance <= 1f) return
            if (!pinching) start(event, distance)
            else onScale((distance / startDistance).coerceIn(0.45f, 2.40f), focal(event))
        }
    }

    override fun onRequestDisallowInterceptTouchEvent(disallowIntercept: Boolean) = Unit
}
