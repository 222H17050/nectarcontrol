// SPDX-License-Identifier: GPL-3.0-or-later
package app.nectarlink.android.mirror

import kotlin.math.hypot

/** Gesture thresholds kept from the phone's screen-mirroring input history. */
internal const val TAP_SLOP_FRACTION = 0.015f
internal const val DRAG_MIN_STEP_PX = 1.5f
internal const val SWIPE_MIN_MS = 80L
internal const val SWIPE_MAX_MS = 600L

internal fun maxTravelledFromStart(points: List<Pair<Float, Float>>): Float {
    val start = points.firstOrNull() ?: return 0f
    var maxDist = 0f
    for (i in 1 until points.size) {
        val pt = points[i]
        val d = hypot(pt.first - start.first, pt.second - start.second)
        if (d > maxDist) maxDist = d
    }
    return maxDist
}

internal fun isStationaryTapOrHold(points: List<Pair<Float, Float>>, screenWidthPx: Float): Boolean =
    maxTravelledFromStart(points) < TAP_SLOP_FRACTION * screenWidthPx

internal fun filterDragPoints(
    points: List<Pair<Float, Float>>,
    minStepPx: Float = DRAG_MIN_STEP_PX,
): List<Pair<Float, Float>> {
    if (points.isEmpty()) return emptyList()
    val result = ArrayList<Pair<Float, Float>>(points.size)
    var prev = points.first()
    result.add(prev)
    for (i in 1 until points.size) {
        val pt = points[i]
        if (hypot(pt.first - prev.first, pt.second - prev.second) >= minStepPx) {
            result.add(pt)
            prev = pt
        }
    }
    return result
}

internal fun swipeDurationMs(heldMs: Long): Long = heldMs.coerceIn(SWIPE_MIN_MS, SWIPE_MAX_MS)
