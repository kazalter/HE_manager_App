package com.hemanager.mobile.feature.library

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.view.animation.DecelerateInterpolator
import androidx.compose.ui.geometry.Offset
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** Grid coordinates in RecyclerView pixels. Keep the same point inside the touched
 * photo at the centroid, except when that would expose space past either end. */
internal data class ZoomAnchor(val index: Int, val fractionY: Float)

internal fun galleryRowHeight(width: Int, columns: Int) =
    (width.toFloat() / columns).roundToInt().coerceAtLeast(1)

// Match GridLayoutManager's distribution of leftover pixels across integer spans.
internal fun galleryColumnEdge(width: Int, columns: Int, edge: Int): Int =
    (edge * width + (width % columns - 1).coerceAtLeast(0)) / columns

internal fun galleryTop(
    anchor: ZoomAnchor, columns: Int, pitch: Float, focalY: Float, height: Int, count: Int
): Float {
    val rows = (count + columns - 1) / columns
    val desired = focalY - (anchor.index / columns + anchor.fractionY) * pitch
    return desired.coerceIn((height - rows * pitch).coerceAtMost(0f), 0f)
}

internal fun zoomColumns(start: Float, scale: Float): Float =
    (start / scale.coerceAtLeast(.01f)).coerceIn(imageGalleryMinColumns.toFloat(), imageGalleryMaxColumns.toFloat())

/**
 * Pinch frames use the same cached thumbnails as the normal grid. Draw the denser
 * layout edge-to-edge first, then fade the coarser one over it. Only the final
 * snap changes the actual RecyclerView layout, so no ViewHolders churn per frame.
 */
internal class GalleryZoomView(context: Context) : RecyclerView(context) {
    private val grid get() = layoutManager as GridLayoutManager
    private val photos get() = adapter as NativeImageGalleryAdapterV2
    private var anchor: ZoomAnchor? = null
    private var start = 0f
    private var current = 0f
    private var focal = Offset.Zero
    private var snap: ValueAnimator? = null
    private var pendingColumns = 0
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val source = Rect()
    private val dest = Rect()
    private val held = android.util.SparseArray<android.graphics.Bitmap>()
    @Volatile var previewing = false
        private set

    fun begin(point: Offset) {
        stopScroll()
        snap?.cancel()
        pendingColumns = 0
        val tile = findChildViewUnder(point.x, point.y) ?: getChildAt(childCount - 1) ?: return
        val index = getChildAdapterPosition(tile)
        if (index < 0 || photos.photoCount == 0) return
        if (anchor == null) {
            start = grid.spanCount.toFloat()
            current = start
            anchor = ZoomAnchor(index, ((point.y - tile.top) / tile.height.coerceAtLeast(1)).coerceIn(0f, 1f))
            for (i in 0 until childCount) {
                val child = getChildAt(i)
                val holder = getChildViewHolder(child) as? NativeImageGalleryAdapterV2.TileHolder ?: continue
                val drawable = holder.imageView.drawable as? BitmapDrawable ?: continue
                held.put(getChildAdapterPosition(child), drawable.bitmap)
            }
        } else {
            start = current
        }
        focal = point
        previewing = true
        photos.warmNeighbors(this, index, urgent = true)
    }

    fun zoom(scale: Float, point: Offset) {
        if (anchor == null || !scale.isFinite()) return
        focal = point
        current = zoomColumns(start, scale)
        postInvalidateOnAnimation()
    }

    fun finish(commit: (Int) -> Unit) {
        val focus = anchor
        if (focus == null || !isAttachedToWindow) {
            clearPreview()
            commit(grid.spanCount)
            return
        }
        val target = current.roundToInt()
        snap = ValueAnimator.ofFloat(current, target.toFloat()).apply {
            duration = 140L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                current = it.animatedValue as Float
                invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationCancel(animation: android.animation.Animator) { snap = null }
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (snap !== animation) return
                    snap = null
                    pendingColumns = target
                    commit(target)
                }
            })
        }
        snap?.start()
    }

    // Wait for Compose to update the span count and tile heights before positioning
    // the anchor. Otherwise a layout using the previous columns can consume the scroll.
    fun applyPendingZoom() {
        val focus = anchor ?: return
        val target = pendingColumns
        if (target != grid.spanCount || focus.index >= photos.photoCount) return
        val pitch = galleryRowHeight(width, target).toFloat()
        val top = galleryTop(focus, target, pitch, focal.y, height, photos.photoCount)
        grid.scrollToPositionWithOffset(focus.index, (top + focus.index / target * pitch).roundToInt())
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        if (pendingColumns == grid.spanCount) clearPreview()
    }

    fun cancelPreview() { clearPreview() }

    private fun clearPreview() {
        snap?.cancel()
        anchor = null
        previewing = false
        held.clear()
        pendingColumns = 0
        invalidate()
    }

    override fun onDetachedFromWindow() {
        clearPreview()
        photos.cancelWarmup()
        super.onDetachedFromWindow()
    }

    override fun dispatchDraw(canvas: Canvas) {
        val focus = anchor
        if (focus == null || focus.index !in 0 until photos.photoCount || width == 0) {
            super.dispatchDraw(canvas)
            return
        }
        val dense = ceil(current).toInt()
        val coarse = floor(current).toInt()
        val pitch = width / current
        drawGrid(canvas, focus, dense, pitch, 255)
        if (coarse != dense) {
            val t = ((current - coarse) / .8f).coerceIn(0f, 1f)
            val alpha = (255 * (1f - t * t * (3f - 2f * t))).roundToInt()
            if (alpha > 0) drawGrid(canvas, focus, coarse, pitch, alpha)
        }
    }

    private fun drawGrid(canvas: Canvas, focus: ZoomAnchor, cols: Int, pitch: Float, alpha: Int) {
        val snapped = current == cols.toFloat()
        val rowHeight = if (snapped) galleryRowHeight(width, cols).toFloat() else pitch
        val top = galleryTop(focus, cols, rowHeight, focal.y, height, photos.photoCount)
        val left = (width - cols * pitch) * (focal.x / width).coerceIn(0f, 1f)
        val first = (-top / rowHeight).toInt().coerceAtLeast(0)
        val end = ceil((height - top) / rowHeight).toInt()
        for (row in first until end) {
            val y = top + row * rowHeight
            for (column in 0 until cols) {
                val index = row * cols + column
                if (index >= photos.photoCount) return
                val x0 = if (snapped) galleryColumnEdge(width, cols, column) else (left + column * pitch).roundToInt()
                val x1 = if (snapped) galleryColumnEdge(width, cols, column + 1) else (left + (column + 1) * pitch).roundToInt()
                dest.set(x0, y.roundToInt(), x1, (y + rowHeight).roundToInt())
                val bitmap = held[index] ?: photos.cachedPhoto(index)?.also { held.put(index, it) }
                if (bitmap != null && !bitmap.isRecycled) {
                    val side = minOf(bitmap.width, bitmap.height)
                    val sx = (bitmap.width - side) / 2
                    val sy = (bitmap.height - side) / 2
                    source.set(sx, sy, sx + side, sy + side)
                    paint.alpha = alpha
                    canvas.drawBitmap(bitmap, source, dest, paint)
                } else if (alpha == 255) {
                    paint.color = photos.placeholder(index)
                    canvas.drawRect(dest, paint)
                }
            }
        }
    }
}
