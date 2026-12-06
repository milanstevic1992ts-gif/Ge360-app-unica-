@file:JvmName("EstimateStoreKt")

package it.edilmilan.ge360.preventivi

import kotlin.math.round
import it.edilmilan.ge360.core.common.economy.EconomicEngine

fun calculateItemTotal(item: EstimateItem, calculationVersion: Int = 2): Double {
    if (!item.included || item.optional) return 0.0
    val lump = item.priceMode == "body" || item.unit in listOf("corpo", "forfait")
    if (calculationVersion == 1) {
        val total = if (lump) item.unitPrice else item.quantity * item.unitPrice
        return round2(total.coerceAtLeast(0.0))
    }
    require(calculationVersion == 2) { "Versione calcolo preventivo sconosciuta" }
    return EconomicEngine.euroDouble(calculateItemCents(item))
}

private fun calculateItemCents(item: EstimateItem): Long {
    if (!item.included || item.optional) return 0L
    return EconomicEngine.line(
        EconomicEngine.decimal(item.quantity.coerceAtLeast(0.0)),
        EconomicEngine.decimal(item.unitPrice.coerceAtLeast(0.0)),
        item.priceMode == "body" || item.unit in listOf("corpo", "forfait"))
}

private fun adjustmentType(type: String) = when (type) {
    "percent" -> EconomicEngine.Adjustment.PERCENT
    "fixed" -> EconomicEngine.Adjustment.FIXED
    else -> EconomicEngine.Adjustment.NONE
}

fun recalculateEstimate(record: EstimateRecord): EstimateTotals {
    require(record.calculationVersion in 1..2) { "Versione calcolo preventivo sconosciuta" }
    if (record.calculationVersion == 2) {
        val amounts = record.items.map(::calculateItemCents)
        val result = EconomicEngine.quote(amounts, adjustmentType(record.discountType),
            EconomicEngine.decimal(record.discountValue), adjustmentType(record.surchargeType),
            EconomicEngine.decimal(record.surchargeValue), EconomicEngine.decimal(record.rounding))
        record.items.zip(amounts).forEach { (item, amount) -> item.total = EconomicEngine.euroDouble(amount) }
        record.subtotal = EconomicEngine.euroDouble(result.subtotal)
        record.finalTotal = EconomicEngine.euroDouble(result.total)
        return EstimateTotals(record.subtotal, EconomicEngine.euroDouble(result.discount),
            EconomicEngine.euroDouble(result.surcharge), EconomicEngine.euroDouble(result.rounding), record.finalTotal)
    }
    record.items.forEach { it.total = calculateItemTotal(it, 1) }
    val subtotal = round2(record.items.sumOf { it.total })
    val discount = adjust(subtotal, record.discountType, record.discountValue)
    val afterDiscount = round2(subtotal - discount)
    val surcharge = adjust(afterDiscount, record.surchargeType, record.surchargeValue)
    val final = round2(afterDiscount + surcharge + record.rounding)
    record.subtotal = subtotal
    record.finalTotal = final
    return EstimateTotals(subtotal, discount, surcharge, record.rounding, final)
}

private fun adjust(base: Double, type: String, value: Double): Double = when (type) {
    "percent" -> round2(base * value.coerceAtLeast(0.0) / 100.0)
    "fixed" -> round2(value.coerceAtLeast(0.0))
    else -> 0.0
}
private fun round2(value: Double) = round(value * 100.0) / 100.0
