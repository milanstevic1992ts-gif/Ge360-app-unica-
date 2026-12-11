package it.edilmilan.ge360.scanner
import org.junit.Assert.*
import org.junit.Test
import it.edilmilan.ge360.spese.FinanceRecord

class DocumentAssistantTest {
    private val a=ScannerDocument(ge360Id="550e8400-e29b-41d4-a716-446655440000",type="DDT",
        supplier="Alfa",documentNumber="10",documentDate="2026-12-01",jobsiteId="site",ocrText="DDT\nCartongesso PZ 10")
    @Test fun unsupportedCommandsCannotBecomeQueries(){
        assertEquals(DocumentAssistant.Question(DocumentAssistant.Mode.SEARCH,"cartongesso"),DocumentAssistant.parse("Trova cartongesso?"))
        assertNull(DocumentAssistant.parse("Cancella tutti i documenti"))
        assertNull(DocumentAssistant.parse("Ruderi nel cantiere X"))
        assertNull(DocumentAssistant.parse("Trova"))
    }
    @Test fun scopeAndEvidenceStayLocal(){
        val q=DocumentAssistant.parse("trova cartongesso")!!
        val other=a.copy(ge360Id="other",jobsiteId="foreign")
        val answer=DocumentAssistant.answer(q,"site",listOf(a,other),null,emptyList()){true}
        assertEquals(1,answer.sourceCount)
        assertEquals(a.ge360Id,answer.sources.single().uuid)
        assertFalse(answer.aggregate!!.contains(a.ge360Id))
        assertFalse(answer.aggregate!!.contains("Alfa"))
    }
    @Test fun excludesFirDuplicatedOutsideScope(){
        val one=FirRecord(ge360Id="fir1",jobsiteId="site",firNumber="ABCDE000123XY",
            netWeightKg=1700.0,status=FirStore.STATUS_CLOSED)
        val duplicate=one.copy(ge360Id="fir2",jobsiteId="foreign")
        val valid=one.copy(ge360Id="fir3",firNumber="ABCDE000124XY",netWeightKg=200.0)
        val ans=DocumentAssistant.answer(DocumentAssistant.Question(DocumentAssistant.Mode.FIR),"site",
            emptyList(),null,listOf(one,duplicate,valid)){true}
        assertTrue(ans.lines.first().contains("200 kg"))
        assertEquals(2,ans.sourceCount)
    }
    @Test fun emptyOrOpenFirIsNotReportedAsZeroWeight(){
        val record=FirRecord(jobsiteId="site",firNumber="ABCDE000123XY",netWeightKg=1700.0)
        val ans=DocumentAssistant.answer(DocumentAssistant.Question(DocumentAssistant.Mode.FIR),"site",
            emptyList(),null,listOf(record)){true}
        assertNull(ans.aggregate)
        assertTrue(ans.lines.first().contains("non determinato"))
    }
    @Test fun actualLinkedPaymentsAreCalculatedInCents(){
        val inv=a.copy(type="FATTURA",totalAmount=122.0,taxableAmount=100.0,vatAmount=22.0,
            ocrText="FATTURA N. 10\nIMPONIBILE 100,00\nIVA 22,00\nTOTALE FATTURA 122,00")
        val ref=it.edilmilan.ge360.spese.InvoicePaymentLink.identity(inv.ge360Id,inv.supplier,inv.documentNumber,inv.documentDate)
        val payment=FinanceRecord(ge360Id="payment",amount=50.0,date="2026-01-02",jobsiteId="site",note=ref.marker())
        val ans=DocumentAssistant.answer(DocumentAssistant.Question(DocumentAssistant.Mode.RESIDUAL),"site",
            listOf(inv),listOf(payment),emptyList()){true}
        assertTrue(ans.lines.any { it.contains("Residuo stimato: 72.00 EUR") })
        assertTrue(ans.lines.any { it.contains("50.00 EUR") })
        assertFalse(ans.aggregate!!.contains(inv.supplier))
    }
    @Test fun unavailablePaymentsDoNotBecomeZeroDebt(){
        val inv=a.copy(type="FATTURA",totalAmount=122.0)
        val ans=DocumentAssistant.answer(DocumentAssistant.Question(DocumentAssistant.Mode.RESIDUAL),"site",
            listOf(inv),null,emptyList()){true}
        assertNull(ans.aggregate)
        assertTrue(ans.lines.first().contains("Nessun saldo calcolato"))
    }
    @Test fun missingPdfExcludedAndNoSilentTotal(){
        val inv=a.copy(type="FATTURA",totalAmount=122.0,ocrText="FATTURA N. 10\nTOTALE FATTURA 122,00")
        val ans=DocumentAssistant.answer(DocumentAssistant.Question(DocumentAssistant.Mode.RESIDUAL),"site",
            listOf(inv),emptyList<FinanceRecord>(),emptyList()){false}
        assertNull(ans.aggregate)
        assertTrue(ans.lines.first().contains("Nessuna fattura calcolabile"))
    }
}
