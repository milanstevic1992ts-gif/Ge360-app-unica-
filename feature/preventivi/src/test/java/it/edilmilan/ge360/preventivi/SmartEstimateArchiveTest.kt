package it.edilmilan.ge360.preventivi

import org.junit.Assert.*
import org.junit.Test

class SmartEstimateArchiveTest {
    private val a = EstimateArchiveRow(1, "a", "2026-001", "Rossi", "C-1",
        "Via Giulia", "Rifacimento bagno", "Ristrutturazione", EstimateStatuses.DRAFT, 3200.0)
    private val b = a.copy(localId=2, uuid="b", clientName="Bianchi", status=EstimateStatuses.ACCEPTED)
    @Test fun archiveMatchesAcrossFieldsWithoutChangingTotals() {
        assertEquals(listOf(a), SmartEstimateArchive.filter(listOf(a,b), "rossi bagno", "Tutti"))
        assertEquals(listOf(b), SmartEstimateArchive.filter(listOf(a,b), "giulia", EstimateStatuses.ACCEPTED))
        assertEquals(3200.0, a.total, 0.0)
    }

    @Test fun favoritesAndRecentDoNotChangePrice() {
        val a = QuickWorkChoice("A","Pittura","Finiture","m²",14.0,"tinteggiatura")
        val b = QuickWorkChoice("B","Rasatura","Finiture","m²",null,"stuccatura qualità")
        val rows = listOf(a,b)
        assertEquals(listOf(b), QuickEstimateInput.search(rows,"qualita","Tutte",emptyList()))
        assertEquals(listOf(a), QuickEstimateInput.search(rows,"tinteggiatura","Tutte",emptyList()))
        val favorites = QuickEstimateInput.toggleFavorite(emptySet(),"B")
        assertEquals(listOf(b), QuickEstimateInput.search(rows,"","Tutte",listOf("A"),favorites,QuickEstimateInput.Scope.FAVORITES))
        assertEquals(listOf(a), QuickEstimateInput.search(rows,"","Tutte",listOf("A"),favorites,QuickEstimateInput.Scope.RECENT))
        assertTrue(QuickEstimateInput.toggleFavorite(favorites,"B").isEmpty())
        assertNull(b.price)
    }
}
