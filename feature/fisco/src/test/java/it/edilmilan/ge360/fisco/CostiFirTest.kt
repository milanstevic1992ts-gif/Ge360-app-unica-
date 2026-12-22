package it.edilmilan.ge360.fisco

import it.edilmilan.ge360.scanner.ScannerDocument
import it.edilmilan.ge360.spese.*
import org.junit.Assert.*
import org.junit.Test

class CostiFirTest {
    private val a = ScannerDocument(type="FIR",ge360Id="a",documentNumber="FIR-01",
        documentDate="2026-03-10",jobsiteId="c1",totalAmount=122.0)
    private val b = a.copy(ge360Id="b",documentNumber="FIR-02",jobsiteId="c2",totalAmount=12.34)
    private val spesa = FinanceRecord(ge360Id="s",jobsiteId="c1",amount=122.0)
    private val linked = a.copy(expenseGe360Id="s")
    private fun verifica(docs: List<ScannerDocument>, totale: Long = 12200,
                         ids: List<String> = listOf("a"), mov: List<FinanceRecord> = emptyList()) =
        CostiFir.verifica(totale,ids,CostiFir.elenco(docs,mov)).ok

    @Test fun piuCantieri() {
        assertTrue(verifica(listOf(a,b),13434,listOf("a","b")))
        assertFalse(verifica(listOf(a,b),13433,listOf("a","b")))
    }
    @Test fun uscitaUnaVolta() {
        assertTrue(verifica(listOf(linked),mov=listOf(spesa)))
        assertTrue(verifica(listOf(linked.copy(totalAmount=null)),mov=listOf(spesa)))
        assertFalse(verifica(listOf(linked),24400,mov=listOf(spesa)))
    }
    @Test fun spesaIncoerente() {
        assertFalse(verifica(listOf(linked)))
        for (m in listOf(spesa.copy(amount=1.0),spesa.copy(scope=FinanceScope.PRIVATE),
            spesa.copy(jobsiteId="c2"),spesa.copy(type=FinanceType.INCOME)))
            assertFalse(verifica(listOf(linked),mov=listOf(m)))
        assertFalse(verifica(listOf(linked,b.copy(expenseGe360Id="s")),mov=listOf(spesa)))
    }
    @Test fun duplicati() {
        assertFalse(verifica(listOf(a,b.copy(documentNumber="fir 01"))))
        assertFalse(verifica(listOf(a),ids=listOf("a","a")))
    }
    @Test fun datiAssenti() {
        assertFalse(verifica(emptyList()))
        assertFalse(verifica(listOf(a.copy(type="DDT"))))
        assertFalse(verifica(listOf(a.copy(totalAmount=null))))
        assertFalse(verifica(listOf(a.copy(status=ScannerDocument.STATUS_NO_EXPENSE))))
        assertFalse(verifica(listOf(a.copy(totalAmount=Double.NaN))))
    }
}
