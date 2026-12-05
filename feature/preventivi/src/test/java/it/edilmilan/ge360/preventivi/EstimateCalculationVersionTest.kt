package it.edilmilan.ge360.preventivi

import org.junit.Assert.*
import org.junit.Test

class EstimateCalculationVersionTest {
    @Test fun legacyHalfEvenKeptAndNewHalfUpExplicit() {
        val old = EstimateRecord(calculationVersion = 1, items = mutableListOf(EstimateItem(unitPrice = 0.125)))
        val modern = old.copy(calculationVersion = 2, items = old.items.map { it.copy() }.toMutableList())
        assertEquals(0.12, recalculateEstimate(old).finalTotal, 0.0)
        assertEquals(0.13, recalculateEstimate(modern).finalTotal, 0.0)
    }
    @Test fun onlyIncludedNonOptionalLinesCount() {
        val quote = EstimateRecord(items = mutableListOf(EstimateItem(quantity=2.5, unit="m²", unitPrice=10.005),
            EstimateItem(unitPrice=100.0, optional=true), EstimateItem(unitPrice=100.0, included=false)))
        assertEquals(25.01, recalculateEstimate(quote).finalTotal, 0.0)
        assertEquals(listOf(25.01, 0.0, 0.0), quote.items.map { it.total })
    }
    @Test fun modernDiscountAndRoundingCannotProduceNegativeQuote() {
        val quote = EstimateRecord(discountType="percent", discountValue=150.0, rounding=-10.0,
            items=mutableListOf(EstimateItem(unitPrice=100.0)))
        val total = recalculateEstimate(quote)
        assertEquals(100.0, total.discount, 0.0)
        assertEquals(0.0, total.finalTotal, 0.0)
    }
    @Test fun unknownCalculationVersionFailsClosed() {
        assertTrue(runCatching { recalculateEstimate(EstimateRecord(calculationVersion=99)) }.isFailure)
    }
}
