package it.edilmilan.ge360.scanner

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class WarrantyTest {
    @Test fun allTermsAndExpiration() {
        for (years in listOf(1, 2, 3, 5)) {
            val receipt = ScannerDocument(documentDate = "2024-06-02", warrantyYears = years)
            val end = LocalDate.of(2024 + years, 6, 2)
            assertEquals(end, receipt.warrantyEnd())
            assertTrue(receipt.warrantyLabel(end.minusDays(1)).startsWith("Attiva"))
            assertTrue(receipt.warrantyLabel(end).startsWith("Scade oggi"))
            assertTrue(receipt.warrantyLabel(end.plusDays(1)).startsWith("Scaduta"))
        }
    }

    @Test fun leapDayAndLegacy() {
        val old = ScannerDocument(documentDate = "2024-02-29")
        assertNull(old.warrantyEnd())
        assertEquals(LocalDate.of(2025, 2, 28), old.copy(warrantyYears = 1).warrantyEnd())
        assertNull(old.copy(warrantyYears = 4).warrantyEnd())
        assertNull(old.copy(warrantyYears = 2, documentDate = "2024-02-31").warrantyEnd())
    }
}
