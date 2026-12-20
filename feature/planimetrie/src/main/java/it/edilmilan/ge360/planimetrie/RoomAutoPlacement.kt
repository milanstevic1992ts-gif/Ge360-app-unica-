package it.edilmilan.ge360.planimetrie

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Dove mettere un nuovo ambiente nella pianta, in metri.
 *
 * Il nuovo ambiente si affianca a destra dell'ultima fila, secondo le sue misure vere.
 * Se la fila supera [MAX_ROW_M], va a capo sotto tutti gli altri. Non si sovrappone mai
 * agli ambienti esistenti, anche se sono stati spostati a mano.
 */
object RoomAutoPlacement {
    const val MAX_ROW_M = 9.0
    private const val EPS = 0.01

    fun place(existing: List<FloorPlanRoom>, width: Double, depth: Double): Pair<Double, Double> {
        if (existing.isEmpty()) return 0.0 to 0.0
        val w = width.takeIf { it > 0.0 } ?: 1.0
        val d = depth.takeIf { it > 0.0 } ?: 1.0
        val rowY = existing.maxOf { it.drawY }
        val rowEnd = existing.filter { abs(it.drawY - rowY) < EPS }.maxOf { it.drawX + it.footprintWidth() }
        val widest = existing.maxOf { it.drawX + it.footprintWidth() }
        val maxRow = max(MAX_ROW_M, max(w, widest))
        if (rowEnd + w <= maxRow + EPS && !overlapsAny(existing, rowEnd, rowY, w, d)) return rowEnd to rowY
        return 0.0 to existing.maxOf { it.drawY + it.footprintHeight() }
    }

    fun overlapsAny(existing: List<FloorPlanRoom>, x: Double, y: Double, w: Double, d: Double): Boolean =
        existing.any { other ->
            val ox = min(x + w, other.drawX + other.footprintWidth()) - max(x, other.drawX)
            val oy = min(y + d, other.drawY + other.footprintHeight()) - max(y, other.drawY)
            ox > EPS && oy > EPS
        }
}
