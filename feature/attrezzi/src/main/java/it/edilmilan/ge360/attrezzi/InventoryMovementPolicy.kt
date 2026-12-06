package it.edilmilan.ge360.attrezzi

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.UUID
import it.edilmilan.ge360.core.common.economy.EconomicEngine

/** Pure decimal quantity and valuation rules, no database writes. */
object InventoryMovementPolicy {
    fun quantity(value: Double): BigDecimal {
        require(value.isFinite()) { "Quantità non finita" }
        return BigDecimal.valueOf(value)
    }

    fun stockAfter(stock: Double, signed: Double): Double {
        require(stock >= 0.0 && signed != 0.0)
        val result = quantity(stock).add(quantity(signed))
        require(result.signum() >= 0) { "Giacenza insufficiente" }
        val converted = result.toDouble()
        require(converted.isFinite() && quantity(converted).compareTo(result) == 0) {
            "Quantità non rappresentabile senza perdita di precisione"
        }
        return converted
    }

    fun average(stock: Double, oldRate: Double, added: Double, rate: Double): Double {
        require(stock >= 0 && added > 0 && oldRate >= 0 && rate >= 0)
        val value = quantity(stock).multiply(quantity(oldRate)).add(quantity(added).multiply(quantity(rate)))
            .divide(quantity(stock).add(quantity(added)), 10, RoundingMode.HALF_UP).toDouble()
        require(value.isFinite())
        return value
    }

    fun valueCents(quantity: Double, rate: Double): Long =
        EconomicEngine.line(this.quantity(kotlin.math.abs(quantity)), EconomicEngine.decimal(rate))

    fun requestMovementId(requestId: String): String {
        require(requestId.isNotBlank())
        return UUID.nameUUIDFromBytes(("ge360.inventory.request.v1:" + requestId).toByteArray(Charsets.UTF_8)).toString()
    }

    fun reversalMovementId(original: String): String {
        require(original.isNotBlank())
        return UUID.nameUUIDFromBytes(("ge360.inventory.reverse.v1:" + original).toByteArray(Charsets.UTF_8)).toString()
    }
}
