package it.edilmilan.ge360.scanner
import org.junit.Assert.*
import org.junit.Test

class ScanQualityPolicyTest {
    @Test fun failedAndBlankPagesNeverCountAsRead() {
        val report = ScanQualityPolicy.Report(4, listOf(ScanQualityPolicy.page(0, "FIR"),
            ScanQualityPolicy.page(1, ""), ScanQualityPolicy.page(2, null)))
        assertEquals(1, report.readCount)
        assertTrue(report.incomplete)
        assertTrue(report.summary().contains("2, 3"))
        assertTrue(report.summary().contains("1 non analizzate"))
        assertEquals("FIR\n\n\n\n", report.text)
    }
    @Test fun completeTextCoverageIsNotAConfidenceScore() {
        val report = ScanQualityPolicy.Report(2, listOf(ScanQualityPolicy.page(1, "b"), ScanQualityPolicy.page(0, "a")))
        assertFalse(report.incomplete)
        assertEquals("a\n\nb", report.text)
        assertTrue(ScanQualityPolicy.Report(0, emptyList(), "PDF").incomplete)
    }
    @Test fun imageMemoryBoundAndScope() {
        assertEquals(1200 to 2400, ScanQualityPolicy.renderSize(100, 200))
        assertEquals(2400 to 1, ScanQualityPolicy.renderSize(100000, 1))
        assertTrue(ScanQualityPolicy.visibleInScope("", "a"))
        assertFalse(ScanQualityPolicy.visibleInScope("a", "b"))
        assertTrue(ScanQualityPolicy.validId(java.util.UUID.randomUUID().toString()))
        assertFalse(ScanQualityPolicy.validId("../file"))
    }
    @Test fun deliveryAndWasteDoNotCreateNewExpenses() {
        assertFalse(ScanQualityPolicy.mayCreateExpense("DDT", false))
        assertFalse(ScanQualityPolicy.mayCreateExpense("FIR", false))
        assertFalse(ScanQualityPolicy.mayCreateExpense("FATTURA", false))
        assertFalse(ScanQualityPolicy.mayCreateExpense("DDT", true))
        assertFalse(ScanQualityPolicy.mayCreateExpense("FIR", true))
        assertTrue(ScanQualityPolicy.mayCreateExpense("SCONTRINO", false))
    }
}
