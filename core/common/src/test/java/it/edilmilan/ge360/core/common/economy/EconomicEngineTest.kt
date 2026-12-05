package it.edilmilan.ge360.core.common.economy

import java.math.BigDecimal
import org.junit.Assert.*
import org.junit.Test

class EconomicEngineTest {
    private fun d(s: String) = BigDecimal(s)
    private val none = EconomicEngine.Adjustment.NONE
    private val pct = EconomicEngine.Adjustment.PERCENT
    private val fixed = EconomicEngine.Adjustment.FIXED
    @Test fun halfUpPositiveAndNegative() {
        assertEquals(101L, EconomicEngine.cents(d("1.005")))
        assertEquals(-101L, EconomicEngine.cents(d("-1.005")))
    }
    @Test fun decimalQuantityAndRate() {
        assertEquals(395934L, EconomicEngine.line(d("188.54"), d("21")))
        assertEquals(1234L, EconomicEngine.line(d("99"), d("12.34"), true))
    }
    @Test fun sumRoundedLines() {
        assertEquals(2L, EconomicEngine.sum(listOf(EconomicEngine.cents(d("0.005")), EconomicEngine.cents(d("0.005")))))
    }
    @Test fun quoteDiscountSurchargeRounding() {
        val r = EconomicEngine.quote(listOf(10000), pct, d("10"), pct, d("5"), d("0.01"))
        assertEquals(EconomicEngine.Quote(10000, 1000, 450, 1, 9451), r)
    }
    @Test fun discountsCannotExceedSubtotal() {
        assertEquals(0L, EconomicEngine.quote(listOf(100), pct, d("120"), none, d("0"), d("0")).total)
        assertEquals(0L, EconomicEngine.quote(listOf(100), fixed, d("100000"), none, d("0"), d("0")).total)
    }
    @Test fun negativeRoundingIsBounded() {
        val r = EconomicEngine.quote(listOf(100), none, d("0"), none, d("0"), d("-20"))
        assertEquals(-100L, r.rounding)
        assertEquals(0L, r.total)
    }
    @Test fun materialAndLaborRoundAtCostBoundary() {
        assertEquals(333L, EconomicEngine.material(d("3.33"), 100))
        assertEquals(1L, EconomicEngine.labor(1, d("0.30")))
        assertEquals(2501L, EconomicEngine.labor(60, d("25.005")))
    }
    @Test fun balanceDistinguishesOverpayment() {
        assertEquals(EconomicEngine.Balance(10000, 4000, 6000, 0), EconomicEngine.balance(10000, 4000))
        assertEquals(EconomicEngine.Balance(10000, 11000, 0, 1000), EconomicEngine.balance(10000, 11000))
    }
    @Test fun profitAndMargin() {
        val result = EconomicEngine.profit(10000, listOf(3000, 2000))
        assertEquals(5000L, result.profit)
        assertEquals(d("50.00"), result.marginPercent)
        assertNull(EconomicEngine.profit(0, listOf(1)).marginPercent)
        assertEquals(-1L, EconomicEngine.profit(0, listOf(1)).profit)
    }
    @Test fun invalidInputAndOverflowRejected() {
        assertTrue(runCatching { EconomicEngine.cents(Double.NaN) }.isFailure)
        assertTrue(runCatching { EconomicEngine.sum(listOf(Long.MAX_VALUE, 1)) }.isFailure)
        assertTrue(runCatching { EconomicEngine.line(d("-1"), d("1")) }.isFailure)
    }
    @Test fun legacyDoubleBoundaryCannotLoseCents() {
        assertEquals(123.45, EconomicEngine.euroDouble(12345), 0.0)
        assertTrue(runCatching { EconomicEngine.euroDouble(9007199254740993L) }.isFailure)
    }
}
