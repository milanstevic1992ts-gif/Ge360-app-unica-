package it.edilmilan.ge360.scanner
import org.junit.Assert.*
import org.junit.Test

class InvoiceIntelligenceTest {
    @Test fun explicitTotalsAndPayableAreSeparate() {
        val p = InvoiceIntelligence.extract("FATTURA N. 123\nIMPONIBILE 1.000,00\nIVA 220,00\nTOTALE FATTURA 1.220,00\nDA PAGARE 720,00\nSCADENZA 31/01/2027")
        assertFalse(p.blocked)
        assertEquals(100000L,p.taxable)
        assertEquals(22000L,p.vat)
        assertEquals(122000L,p.total)
        assertEquals(72000L,p.payable)
        assertEquals(listOf("2027-01-31"),p.dueDates)
        assertTrue(p.warnings.isNotEmpty())
    }
    @Test fun ambiguityAndCreditsAreBlocked() {
        assertNull(InvoiceIntelligence.cents("1.000"))
        assertNull(InvoiceIntelligence.cents("-10,00"))
        assertTrue(InvoiceIntelligence.extract("NOTA DI CREDITO\nTOTALE FATTURA 10,00").blocked)
        val p=InvoiceIntelligence.extract("FATTURA N. 12\nTOTALE FATTURA 10,00\nTOTALE FATTURA 20,00")
        assertNull(p.total)
        assertTrue(p.warnings.isNotEmpty())
    }
    @Test fun onlyExplicitRowsAndRealDates() {
        val p=InvoiceIntelligence.extract("FATTURA N. 12\nMalta | 25 | SACCHI | 250,00\nSCADENZA 31/02/2026")
        assertEquals(1,p.lines.size)
        assertEquals(25000L,p.lines.single().lineTotal)
        assertTrue(p.dueDates.isEmpty())
        assertFalse(InvoiceIntelligence.validItalianVat("00000000000"))
        assertTrue(InvoiceIntelligence.coherent(10000,2200,12200))
    }
}
