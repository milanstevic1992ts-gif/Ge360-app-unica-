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

    @Test fun universalCatalogKeepsUnknownCategoriesAndUnifiesExistingGroups() {
        assertEquals("Pavimenti e rivestimenti", QuickEstimateInput.catalogCategory("PAV-SPC-001", "Pavimenti"))
        assertEquals("Pavimenti e rivestimenti", QuickEstimateInput.catalogCategory("CAP-14", "Pavimenti e rivestimenti"))
        assertEquals("Impermeabilizzazioni", QuickEstimateInput.catalogCategory("IMP-NAN-001", "Pavimenti"))
        assertEquals("Bagni", QuickEstimateInput.catalogCategory("BAG-STD-001", "Bagni a corpo"))
        assertEquals("Cartongesso", QuickEstimateInput.catalogCategory("CAP-25", "Cartongesso e vani tecnici"))
        assertEquals("Idraulica", QuickEstimateInput.catalogCategory("CUSTOM-1", "Idraulica"))
        assertEquals("Personalizzate", QuickEstimateInput.catalogCategory("CUSTOM-2", ""))
        val choices = listOf(
            QuickWorkChoice("1", "Pavimento", "Pavimenti e rivestimenti", "m²", 40.0),
            QuickWorkChoice("2", "Piastrella", "Pavimenti e rivestimenti", "m²", null),
            QuickWorkChoice("3", "Bagno", "Bagni", "corpo", null))
        assertEquals(listOf("Bagni" to 1, "Pavimenti e rivestimenti" to 2), QuickEstimateInput.categoryCounts(choices))
        assertEquals(choices.size, QuickEstimateInput.categoryCounts(choices).sumOf { it.second })
        assertEquals(listOf(choices[2]), QuickEstimateInput.search(choices, "", "Bagni", emptyList()))
        assertEquals(listOf(choices[1]), QuickEstimateInput.search(choices, "piastrella", "Tutte", emptyList()))
    }

    @Test fun categoriesAppearOnlyAtCatalogRoot() {
        assertTrue(QuickEstimateInput.browsingCategories("  ", null, QuickEstimateInput.Scope.ALL))
        assertFalse(QuickEstimateInput.browsingCategories("doccia", null, QuickEstimateInput.Scope.ALL))
        assertFalse(QuickEstimateInput.browsingCategories("", "Bagni", QuickEstimateInput.Scope.ALL))
        assertFalse(QuickEstimateInput.browsingCategories("", null, QuickEstimateInput.Scope.FAVORITES))
        assertFalse(QuickEstimateInput.browsingCategories("", null, QuickEstimateInput.Scope.RECENT))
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
