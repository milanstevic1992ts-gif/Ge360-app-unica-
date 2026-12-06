package it.edilmilan.ge360.preventivi

import org.junit.Assert.*
import org.junit.Test

class QuickEstimateInputTest {
    @Test fun decimalValidation() {
        assertEquals(12.5, QuickEstimateInput.number("12,5")!!, 0.0)
        assertEquals(12.5, QuickEstimateInput.number("12.5")!!, 0.0)
        assertEquals(0.0, QuickEstimateInput.number("0")!!, 0.0)
        assertNull(QuickEstimateInput.number(""))
        assertNull(QuickEstimateInput.number("1,2.3"))
        assertNull(QuickEstimateInput.number("-3"))
        assertNull(QuickEstimateInput.number("NaN"))
        assertEquals(-3.0, QuickEstimateInput.number("-3", signed = true)!!, 0.0)
    }

    @Test fun searchAndRecency() {
        val a = QuickWorkChoice("A", "Pittura lavabile", "Pitture", "m²", 14.0)
        val b = QuickWorkChoice("B", "Pittura bagno", "Pitture", "m²", null)
        val c = QuickWorkChoice("C", "Posa piastrelle", "Pavimenti", "m²", 40.0)
        val rows = listOf(a, b, c)
        assertEquals(listOf(b, a), QuickEstimateInput.search(rows, "PITTURA", "Tutte", listOf("B")))
        assertEquals(listOf(a), QuickEstimateInput.search(rows, "pittura lavabile", "Pitture", emptyList()))
        assertEquals(listOf(c), QuickEstimateInput.search(rows, "", "Pavimenti", listOf("A")))
    }
}
