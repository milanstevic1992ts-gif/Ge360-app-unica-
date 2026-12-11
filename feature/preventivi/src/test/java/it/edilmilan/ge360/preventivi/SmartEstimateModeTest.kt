package it.edilmilan.ge360.preventivi

import org.junit.Assert.*
import org.junit.Test

class SmartEstimateModeTest {
    @Test fun measuredDraftAndLumpDraftRemainSeparate() {
        val mode = SmartEstimateMode(EstimateItem(unit = "m²", priceMode = "unit"), "40")
        assertFalse(mode.body)
        assertEquals("", mode.switchTo(true, "40"))
        assertTrue(mode.body)
        assertEquals("40", mode.switchTo(false, "3500"))
        assertEquals("3500", mode.switchTo(true, "42"))
    }

    @Test fun legacyLumpDoesNotBecomeRate() {
        val mode = SmartEstimateMode(EstimateItem(unit = "forfait", priceMode = "unit"), "3500")
        assertTrue(mode.body)
        assertEquals("", mode.switchTo(false, "3500"))
        assertEquals("3500", mode.switchTo(true, "40"))
    }

    @Test fun mixedEstimateUsesExistingEconomicEngine() {
        val body = EstimateItem(name = "Bagno", unit = "corpo", priceMode = "body", unitPrice = 3500.0)
        val measured = EstimateItem(name = "Piastrelle", quantity = 25.0, unit = "m²", unitPrice = 40.0)
        val quote = EstimateRecord(items = mutableListOf(body, measured))
        assertEquals(4500.0, recalculateEstimate(quote).finalTotal, 0.0001)
        assertEquals(3500.0, body.total, 0.0001)
        assertEquals(1000.0, measured.total, 0.0001)
        assertEquals(3500.0, calculateItemTotal(body.copy(quantity = 99.0)), 0.0001)
        assertEquals(0.0, calculateItemTotal(body.copy(optional = true)), 0.0001)
    }
}
