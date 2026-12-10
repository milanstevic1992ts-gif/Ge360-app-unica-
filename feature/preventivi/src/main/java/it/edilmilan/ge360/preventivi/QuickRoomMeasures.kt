package it.edilmilan.ge360.preventivi

import java.math.BigDecimal
import java.math.RoundingMode

/** Gross rectangular surfaces or reviewed manual quantities; missing is never replaced with 1. */
internal data class QuickRoomSurface(val name: String, val floor: Double?, val ceiling: Double?,
    val walls: Double?, val perimeter: Double?, val source: String) {
    private fun valid(value: Double?): Double? = value?.takeIf { it.isFinite() && it > 0.0 }
    fun quantity(basis: QuantityBasis): Double? = when (basis) {
        QuantityBasis.FLOOR -> valid(floor)
        QuantityBasis.CEILING -> valid(ceiling)
        QuantityBasis.WALLS -> valid(walls)
        QuantityBasis.WALLS_CEILING -> valid(walls)?.let { w -> valid(ceiling)?.let { c -> rounded(w + c) } }
        QuantityBasis.WALLS_FLOOR -> valid(walls)?.let { w -> valid(floor)?.let { f -> rounded(w + f) } }
        QuantityBasis.PERIMETER -> valid(perimeter)
        else -> null
    }
    companion object {
        private fun rounded(value: Double): Double? = value.takeIf { it.isFinite() && it > 0 }
            ?.let { BigDecimal.valueOf(it).setScale(2, RoundingMode.HALF_UP).toDouble() }?.takeIf { it > 0 }
        fun rectangle(name: String, length: Double?, width: Double?, height: Double?, source: String): QuickRoomSurface {
            val l = length?.takeIf { it.isFinite() && it > 0 }
            val w = width?.takeIf { it.isFinite() && it > 0 }
            val h = height?.takeIf { it.isFinite() && it > 0 }
            val area = if (l != null && w != null) rounded(l * w) else null
            val p = if (l != null && w != null) 2 * (l + w) else null
            return QuickRoomSurface(name.trim(), area, area,
                if (p != null && h != null) rounded(p * h) else null, p?.let(::rounded), source)
        }
        fun fromStored(room: EstimateRoom, manual: ManualRoomMeasures): QuickRoomSurface {
            val geometry = rectangle(room.name, room.length, room.width, room.height, "Ambiente salvato")
            if (!manual.enabled) return geometry
            return geometry.copy(floor = rounded(manual.floor) ?: geometry.floor,
                ceiling = rounded(manual.ceiling) ?: geometry.ceiling, walls = rounded(manual.walls) ?: geometry.walls,
                perimeter = rounded(manual.perimeter) ?: geometry.perimeter, source = "Ambiente salvato · misure manuali")
        }
    }
}

internal object QuickRoomMeasures {
    fun bases(unit: String, body: Boolean): List<QuantityBasis> = if (body) emptyList() else when (unit.trim()) {
        "m²", "m2", "mq" -> listOf(QuantityBasis.FLOOR, QuantityBasis.CEILING, QuantityBasis.WALLS,
            QuantityBasis.WALLS_CEILING, QuantityBasis.WALLS_FLOOR)
        "ml", "m" -> listOf(QuantityBasis.PERIMETER)
        else -> emptyList()
    }
    fun label(basis: QuantityBasis): String = when (basis) {
        QuantityBasis.FLOOR -> "Pavimento"
        QuantityBasis.CEILING -> "Soffitto"
        QuantityBasis.WALLS -> "Pareti lorde"
        QuantityBasis.WALLS_CEILING -> "Pareti + soffitto"
        QuantityBasis.WALLS_FLOOR -> "Pareti + pavimento"
        QuantityBasis.PERIMETER -> "Perimetro lordo"
        else -> "Quantità manuale"
    }
}

/** Lifetime is one cart editor. A cancelled cart creates no room records. */
internal class QuickRoomSession {
    private val entries = linkedMapOf<String, QuickRoomSurface>()
    fun add(room: QuickRoomSurface): Boolean {
        val key = QuickEstimateInput.normalized(room.name.trim())
        if (key.isBlank() || key in entries) return false
        entries[key] = room
        return true
    }
    fun rooms(): List<QuickRoomSurface> = entries.values.toList()
}
