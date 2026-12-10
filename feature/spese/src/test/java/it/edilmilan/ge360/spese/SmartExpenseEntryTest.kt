package it.edilmilan.ge360.spese
import org.junit.Assert.*
import org.junit.Test
class SmartExpenseEntryTest {
    @Test fun categoryRequiresUnambiguousAllowedMatch() {
        assertEquals("Materiali", SmartExpenseEntry.suggestedCategory("Acquisto MALTA", listOf("Materiali", "Attrezzi")))
        assertNull(SmartExpenseEntry.suggestedCategory("malta e trapano", listOf("Materiali", "Attrezzi")))
        assertNull(SmartExpenseEntry.suggestedCategory("malta", listOf("Casa")))
        assertNull(SmartExpenseEntry.suggestedCategory("materialista", listOf("Materiali")))
    }
    @Test fun suppliersComeFromDocumentNotesOnly() {
        assertEquals(listOf("Taboga", "Altro"), SmartExpenseEntry.frequentSuppliers(listOf(
            "Taboga · SCONTRINO · 1", "taboga · FATTURA · 2", "Altro · RICEVUTA", "testo libero", "FIR · 123")))
    }
    @Test fun recentSitesAreDistinctAndAvailable() {
        assertEquals(listOf("a", "b"), SmartExpenseEntry.recentSites(listOf("a","x","a","","b"), setOf("a","b")))
    }
}
