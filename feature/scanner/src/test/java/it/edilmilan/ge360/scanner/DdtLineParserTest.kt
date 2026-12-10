package it.edilmilan.ge360.scanner
import org.junit.Assert.*
import org.junit.Test
class DdtLineParserTest {
    @Test fun labeledRowsAndPageEvidence() {
        val report = DdtLineParser.parse("DOCUMENTO DI TRASPORTO\nA123 | Malta premiscelata SACCHI 25\nCartongesso 18 LASTRE\nTOTALE 25 PZ\n\u000C\nProfilo C 60 PZ 32\nRete MQ 12,5")
        assertFalse(report.blocked)
        assertEquals(4, report.lines.size)
        assertEquals("A123", report.lines[0].articleCode)
        assertEquals("25", report.lines[0].quantity.toPlainString())
        assertEquals("lastre", report.lines[1].unit)
        assertEquals(2, report.lines[2].page)
        assertEquals("m²", report.lines[3].unit)
    }
    @Test fun uncertainAndMixedDoNotExtract() {
        assertTrue(DdtLineParser.parse("Malta PZ 2").blocked)
        assertTrue(DdtLineParser.parse("FATTURA N. 2\n\u000C\nDOCUMENTO DI TRASPORTO\nMalta PZ 2").blocked)
    }
    @Test fun quantitiesCannotBeInvented() {
        assertNull(DdtLineParser.quantity("1.000"))
        assertNull(DdtLineParser.quantity("-2"))
        assertNull(DdtLineParser.quantity("0"))
        assertEquals("1200.50", DdtLineParser.quantity("1.200,50")!!.toPlainString())
        val result = DdtLineParser.parse("DDT\nCollante PZ 1.000\nRete PZ 4")
        assertEquals(1, result.lines.size)
        assertTrue(result.unparsed.any { "1.000" in it })
    }
}
