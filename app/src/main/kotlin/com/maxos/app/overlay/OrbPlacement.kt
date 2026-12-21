package com.maxos.app.overlay

import kotlin.math.roundToInt

/** Where the user left the orb: which side, and how far down as a share of the screen height. */
data class OrbSpot(val right: Boolean, val height: Float)

/** The screen the orb lives on, in pixels. A [OrbSpot] survives rotation because it is relative. */
data class OrbArea(val width: Int, val height: Int, val size: Int, val margin: Int, val bottomInset: Int) {
    /** A released orb sticks to whichever side it is nearer. */
    fun snap(x: Int, y: Int) = OrbSpot(right = x + size / 2 > width / 2, height = y.toFloat() / height.coerceAtLeast(1))

    fun resolve(spot: OrbSpot): Pair<Int, Int> {
        val x = if (spot.right) width - size - margin else margin
        val y = (spot.height * height).roundToInt().coerceIn(0, (height - size - bottomInset).coerceAtLeast(0))
        return x.coerceAtLeast(0) to y
    }
}
