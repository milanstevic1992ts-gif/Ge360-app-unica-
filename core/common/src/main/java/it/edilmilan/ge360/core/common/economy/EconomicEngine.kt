package it.edilmilan.ge360.core.common.economy

import java.math.BigDecimal
import java.math.RoundingMode

/** EUR domain calculations. Store amounts in signed minor units; rates and
 * quantities retain their decimal precision until the defined rounding boundary.
 * No tax calculation, payment creation or database mutation is performed here. */
object EconomicEngine {
    private val ZERO = BigDecimal.ZERO
    private val HUNDRED = BigDecimal.valueOf(100)
    private val SIXTY = BigDecimal.valueOf(60)
    fun decimal(value: Double): BigDecimal {
        require(value.isFinite()) { "Valore economico non finito" }
        return BigDecimal.valueOf(value)
    }
    fun cents(euro: BigDecimal): Long = euro.movePointRight(2)
        .setScale(0, RoundingMode.HALF_UP).longValueExact()
    fun cents(euro: Double): Long = cents(decimal(euro))
    fun euros(cents: Long): BigDecimal = BigDecimal.valueOf(cents, 2)
    /** Compatibility boundary for legacy REAL columns and Double UI models.
     * Reject a value that would lose a cent when round-tripped. */
    fun euroDouble(cents: Long): Double {
        val value = euros(cents).toDouble()
        require(this.cents(value) == cents) { "Importo non rappresentabile senza perdita di centesimi" }
        return value
    }
    fun sum(values: Iterable<Long>): Long = values.fold(0L) { total, value -> Math.addExact(total, value) }

    fun line(quantity: BigDecimal, rate: BigDecimal, lumpSum: Boolean = false): Long {
        require(quantity.signum() >= 0 && rate.signum() >= 0) { "Quantità o prezzo negativo" }
        return cents(if (lumpSum) rate else quantity.multiply(rate))
    }

    /** The result is a cents amount, not a rounded rate. */
    fun material(quantity: BigDecimal, unitCents: Long): Long {
        require(quantity.signum() >= 0 && unitCents >= 0)
        return quantity.multiply(BigDecimal.valueOf(unitCents)).setScale(0, RoundingMode.HALF_UP).longValueExact()
    }

    /** Historical rate is used, never a current replacement rate. Round once per session. */
    fun labor(minutes: Long, hourlyRate: BigDecimal): Long {
        require(minutes >= 0 && hourlyRate.signum() >= 0)
        return hourlyRate.movePointRight(2).multiply(BigDecimal.valueOf(minutes))
            .divide(SIXTY, 0, RoundingMode.HALF_UP).longValueExact()
    }

    enum class Adjustment { NONE, PERCENT, FIXED }
    data class Quote(val subtotal: Long, val discount: Long, val surcharge: Long,
                     val rounding: Long, val total: Long)
    private fun adjustment(base: Long, type: Adjustment, value: BigDecimal): Long {
        val nonnegative = value.max(ZERO)
        return when (type) {
            Adjustment.NONE -> 0
            Adjustment.PERCENT -> BigDecimal.valueOf(base).multiply(nonnegative)
                .divide(HUNDRED, 0, RoundingMode.HALF_UP).longValueExact()
            Adjustment.FIXED -> cents(nonnegative)
        }
    }

    /** Sum rounded included lines. Discount capped at subtotal, surcharge on
     * post-discount balance; signed rounding cannot take total below zero.
     * Returned rounding is the effective adjustment, not the requested one. */
    fun quote(lines: Iterable<Long>, discountType: Adjustment, discountValue: BigDecimal,
              surchargeType: Adjustment, surchargeValue: BigDecimal, roundingEuro: BigDecimal): Quote {
        val amounts = lines.toList()
        require(amounts.all { it >= 0 })
        val subtotal = sum(amounts)
        val discount = when (discountType) {
            Adjustment.PERCENT -> adjustment(subtotal, discountType, discountValue.min(HUNDRED))
            Adjustment.FIXED -> cents(discountValue.max(ZERO).min(euros(subtotal)))
            Adjustment.NONE -> 0L
        }
        val net = Math.subtractExact(subtotal, discount)
        val surcharge = adjustment(net, surchargeType, surchargeValue)
        val beforeRounding = Math.addExact(net, surcharge)
        val rounding = cents(roundingEuro.max(euros(-beforeRounding)))
        return Quote(subtotal, discount, surcharge, rounding, Math.addExact(beforeRounding, rounding))
    }

    data class Balance(val due: Long, val paid: Long, val remaining: Long, val overpayment: Long)
    /** Payments must already be confirmed by the owning ledger. Excess is
     * visible, never silently lost or used to create another payment. */
    fun balance(due: Long, paid: Long): Balance {
        require(due >= 0 && paid >= 0)
        return Balance(due, paid, (due - paid).coerceAtLeast(0), (paid - due).coerceAtLeast(0))
    }

    data class Profit(val revenue: Long, val costs: Long, val profit: Long, val marginPercent: BigDecimal?)
    /** Signed inputs allowed for legitimate refunds/credits; no margin at
     * zero or negative revenue. Profit remains signed. */
    fun profit(revenue: Long, costs: Iterable<Long>): Profit {
        val cost = sum(costs)
        val profit = Math.subtractExact(revenue, cost)
        val margin = if (revenue > 0) BigDecimal.valueOf(profit).multiply(HUNDRED)
            .divide(BigDecimal.valueOf(revenue), 2, RoundingMode.HALF_UP) else null
        return Profit(revenue, cost, profit, margin)
    }
}
