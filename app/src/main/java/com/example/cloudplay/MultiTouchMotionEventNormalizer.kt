package com.example.cloudplay

import android.os.Build
import android.view.MotionEvent
import kotlin.math.abs

/**
 * Compensates for Jetpack Compose 1.7.0's MotionEventAdapter / AndroidComposeView
 * multi-touch coordinate shift on devices where OS/OEM display compatibility or game
 * downscaling causes MotionEvent.getRawX/Y(index) to have a different scale factor than
 * MotionEvent.getX/Y(index) (for example 0.90x physical vs app window coordinates).
 *
 * On API 29+, Compose 1.7.0 computes AndroidComposeView.windowPosition = raw(0) - local(0)
 * (translation-only) and maps every pointer via screenToLocal(raw(i)) = local(0) + (raw(i) - raw(0)).
 * That cancels out for pointer index 0, but pulls every secondary pointer (index > 0) toward
 * pointer 0 by (1 - k) * (pos(i) - pos(0)).
 *
 * When a multi-touch event has |dRaw - dLocal| > 1.5px, rebuilding a MotionEvent from the
 * event's exact local pointer coordinates resets its raw transform to identity so
 * raw(i) - raw(0) == local(i) - local(0) while preserving all local coordinates, IDs,
 * history batches, tool types, pressure/size, action index, and timestamps.
 *
 * UI-thread only (called from Activity.dispatchTouchEvent).
 */
internal object MultiTouchMotionEventNormalizer {

    private const val DRIFT_THRESHOLD_PX = 1.5f
    private const val MAX_POOLED_POINTERS = 10

    private val propsPool = arrayOfNulls<Array<MotionEvent.PointerProperties>>(MAX_POOLED_POINTERS + 1)
    private val coordsPool = arrayOfNulls<Array<MotionEvent.PointerCoords>>(MAX_POOLED_POINTERS + 1)

    private fun borrowProps(count: Int): Array<MotionEvent.PointerProperties> {
        if (count in 1..MAX_POOLED_POINTERS) {
            return propsPool[count] ?: Array(count) { MotionEvent.PointerProperties() }.also {
                propsPool[count] = it
            }
        }
        return Array(count) { MotionEvent.PointerProperties() }
    }

    private fun borrowCoords(count: Int): Array<MotionEvent.PointerCoords> {
        if (count in 1..MAX_POOLED_POINTERS) {
            return coordsPool[count] ?: Array(count) { MotionEvent.PointerCoords() }.also {
                coordsPool[count] = it
            }
        }
        return Array(count) { MotionEvent.PointerCoords() }
    }

    /**
     * Returns the signed (dxRaw - dxLocal, dyRaw - dyLocal) of the secondary pointer with the
     * largest mismatch, or (0f, 0f) if unscaled / single-pointer / API < 29.
     */
    fun measureMaxRawLocalDelta(ev: MotionEvent): Pair<Float, Float> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return 0f to 0f
        val count = ev.pointerCount
        if (count < 2) return 0f to 0f
        val x0 = ev.getX(0)
        val y0 = ev.getY(0)
        val rawX0 = ev.getRawX(0)
        val rawY0 = ev.getRawY(0)
        if (!x0.isFinite() || !y0.isFinite() || !rawX0.isFinite() || !rawY0.isFinite()) {
            return 0f to 0f
        }
        var maxErrX = 0f
        var maxErrY = 0f
        var maxAbs = 0f
        for (i in 1 until count) {
            val xi = ev.getX(i)
            val yi = ev.getY(i)
            val rxi = ev.getRawX(i)
            val ryi = ev.getRawY(i)
            if (!xi.isFinite() || !yi.isFinite() || !rxi.isFinite() || !ryi.isFinite()) continue
            val errX = (rxi - rawX0) - (xi - x0)
            val errY = (ryi - rawY0) - (yi - y0)
            val mag = maxOf(abs(errX), abs(errY))
            if (mag > maxAbs) {
                maxAbs = mag
                maxErrX = errX
                maxErrY = errY
            }
        }
        return maxErrX to maxErrY
    }

    /**
     * Returns a newly obtained normalized MotionEvent (caller MUST recycle) ONLY when the
     * incoming multi-touch MotionEvent exhibits raw-vs-local coordinate scaling mismatch.
     * Returns null (zero allocations) on single-pointer events, API < 29, or unscaled devices.
     */
    fun normalizeIfRawScaled(ev: MotionEvent): MotionEvent? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val count = ev.pointerCount
        if (count < 2) return null

        val (errX, errY) = measureMaxRawLocalDelta(ev)
        if (abs(errX) <= DRIFT_THRESHOLD_PX && abs(errY) <= DRIFT_THRESHOLD_PX) {
            return null
        }

        val props = borrowProps(count)
        val coords = borrowCoords(count)
        for (i in 0 until count) {
            props[i].clear()
            ev.getPointerProperties(i, props[i])
        }

        val histSize = ev.historySize
        val hasMoveHistory = histSize > 0 && ev.actionMasked == MotionEvent.ACTION_MOVE
        val obtained: MotionEvent = if (hasMoveHistory) {
            for (i in 0 until count) {
                coords[i].clear()
                ev.getHistoricalPointerCoords(i, 0, coords[i])
            }
            val first = MotionEvent.obtain(
                ev.downTime,
                ev.getHistoricalEventTime(0),
                ev.action,
                count,
                props,
                coords,
                ev.metaState,
                ev.buttonState,
                ev.xPrecision,
                ev.yPrecision,
                ev.deviceId,
                ev.edgeFlags,
                ev.source,
                ev.flags
            )
            for (h in 1 until histSize) {
                for (i in 0 until count) {
                    coords[i].clear()
                    ev.getHistoricalPointerCoords(i, h, coords[i])
                }
                first.addBatch(ev.getHistoricalEventTime(h), coords, ev.metaState)
            }
            for (i in 0 until count) {
                coords[i].clear()
                ev.getPointerCoords(i, coords[i])
            }
            first.addBatch(ev.eventTime, coords, ev.metaState)
            first
        } else {
            for (i in 0 until count) {
                coords[i].clear()
                ev.getPointerCoords(i, coords[i])
            }
            MotionEvent.obtain(
                ev.downTime,
                ev.eventTime,
                ev.action,
                count,
                props,
                coords,
                ev.metaState,
                ev.buttonState,
                ev.xPrecision,
                ev.yPrecision,
                ev.deviceId,
                ev.edgeFlags,
                ev.source,
                ev.flags
            )
        }
        return obtained
    }
}
