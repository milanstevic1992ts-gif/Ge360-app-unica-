package it.edilmilan.ge360.scanner

import org.junit.Assert.*
import org.junit.Test

class DocumentClassificationEngineTest {
    private val fir = "FORMULARIO DI IDENTIFICAZIONE RIFIUTI\nABCDE 000123 XY\nPRODUTTORE\nTRASPORTATORE\nDESTINATARIO\nCODICE EER"
    private val invoice = "FATTURA N. 123/26\nRif. DDT 99/26\nDDT 102/26\nIMPONIBILE 100,00\nIVA 22,00\nTOTALE FATTURA 122,00"
    private val ddt = "DOCUMENTO DI TRASPORTO\nNumero 99/26\nCausale trasporto\nQuantità totale 12,00"
    @Test fun invoiceWithDdtReferencesIsInvoice() {
        assertEquals("FATTURA", DocumentClassificationEngine.classify(invoice).type)
        assertEquals(122.0, DocumentParser.parse(invoice).totalAmount!!, 0.001)
        assertEquals("123/26", DocumentParser.parse(invoice).documentNumber)
    }
    @Test fun deliveriesNeverInferExpensesFromQuantities() {
        assertEquals("DDT", DocumentClassificationEngine.classify(ddt).type)
        assertNull(DocumentParser.parse(ddt).totalAmount)
        assertEquals("99/26", DocumentParser.parse(ddt).documentNumber)
    }
    @Test fun firAndWeighingStayTogether() {
        val weighing = "ABCDE 000123 XY\nTAGLIANDO PESA\nPESO NETTO 1700 KG"
        val decision = DocumentClassificationEngine.classifyPages(listOf(fir, weighing))
        assertEquals("FIR", decision.type)
        assertFalse(decision.weighingOnly)
        assertNull(DocumentParser.parseRecognized(fir + "\n" + weighing, decision).totalAmount)
        assertTrue(DocumentClassificationEngine.classify(weighing).weighingOnly)
        val standalone = DocumentClassificationEngine.classify("TAGLIANDO PESA\nPESO NETTO 1700 KG")
        assertEquals(DocumentClassificationEngine.State.UNCERTAIN, standalone.state)
        assertTrue(standalone.weighingOnly)
    }
    @Test fun mixedPagesAndDifferentFirNumbersRequireSeparation() {
        val mixed = DocumentClassificationEngine.classifyPages(listOf(invoice, ddt))
        assertEquals(DocumentClassificationEngine.State.MIXED, mixed.state)
        assertEquals(DocumentClassificationEngine.State.MIXED, DocumentClassificationEngine.classify(invoice + "\n\u000C\n" + ddt).state)
        assertFalse(DocumentClassificationEngine.canArchiveType(mixed, "FATTURA"))
        assertTrue(DocumentClassificationEngine.canArchiveType(mixed, "ALTRO"))
        assertEquals(DocumentClassificationEngine.State.MIXED, DocumentClassificationEngine.classifyPages(
            listOf(fir, fir.replace("000123", "000124"))).state)
    }
    @Test fun referencesAndGenericSecondSheetAreNotEnough() {
        assertEquals(DocumentClassificationEngine.State.UNCERTAIN,
            DocumentClassificationEngine.classify("Rif. fattura 12\nRif. DDT 10\n2° FOGLIO").state)
        assertNull(DocumentParser.parse("Quantità totale 99,00").totalAmount)
    }
    @Test fun receiptsAndCreditNotesStayDistinct() {
        assertEquals("SCONTRINO", DocumentClassificationEngine.classify("DOCUMENTO COMMERCIALE\nTOTALE 22,00").type)
        assertEquals("RICEVUTA", DocumentClassificationEngine.classify("RICEVUTA FISCALE").type)
        assertTrue(DocumentClassificationEngine.classify("NOTA DI CREDITO\nRif. fattura 123").creditNote)
    }
    @Test fun manualMismatchOrPartialReadNeedsReview() {
        val result = DocumentClassificationEngine.classify(invoice)
        assertFalse(DocumentClassificationEngine.canPrefill(result, "FIR"))
        assertTrue(DocumentClassificationEngine.needsExplicitReview(result, "", true))
        assertTrue(DocumentClassificationEngine.needsExplicitReview(result, "DDT", false))
        assertFalse(DocumentClassificationEngine.needsExplicitReview(result, "FATTURA", false))
        assertNull(DocumentParser.parse("FATTURA N. 1\n31/02/2026").documentDate)
    }
}
