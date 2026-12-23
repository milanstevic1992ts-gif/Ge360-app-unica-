package it.edilmilan.ge360.fisco

import it.edilmilan.ge360.scanner.ScannerDocument
import it.edilmilan.ge360.spese.*
import org.junit.Assert.*
import org.junit.Test

class RiepilogoFirA01Test {
    private val xml = requireNotNull(javaClass.getResource("/a01/fattura.xml")).readText()
    private val fattura = FatturaXml.leggi(xml,"11111111111")
    private val a = ScannerDocument(type="FIR",ge360Id="doc1",jobsiteId="A",documentNumber="01",
        documentDate="2026-03-05",totalAmount=122.0,expenseGe360Id="s1",updatedAt=10)
    private val b = a.copy(ge360Id="doc2",jobsiteId="B",documentNumber="02",totalAmount=61.0,expenseGe360Id="")
    private val spesa = FinanceRecord(ge360Id="s1",jobsiteId="A",amount=122.0)
    private val links = listOf(RiepilogoFirA01.Legame("doc1",10,12200),RiepilogoFirA01.Legame("doc2",10,6100))
    private fun prova(docs: List<ScannerDocument> = listOf(a,b), f: FatturaXml = fattura,
        pagamenti: List<FinanceRecord> = listOf(spesa), ids: List<RiepilogoFirA01.Legame> = links) =
        RiepilogoFirA01.prepara(f,ids,docs,pagamenti)

    @Test fun ripetizioneStabile() {
        val r = prova()
        assertTrue(r.corrisponde)
        assertEquals(18300L,r.totale)
        assertEquals(listOf("A" to 12200L,"B" to 6100L),r.quote.map { it.cantiere to it.centesimi })
        assertEquals(listOf("s1"),r.quote.mapNotNull { it.spesa })
        assertEquals(r,prova(listOf(b,a),ids=links.reversed()))
    }
    @Test fun differenza() {
        val f = FatturaXml.leggi(xml.replace("183.00","193.00").replace("150.00","158.20")
            .replace("33.00","34.80"),"11111111111")
        val r = prova(f=f)
        assertFalse(r.corrisponde)
        assertEquals(1000L,r.differenza)
    }
    @Test fun mancanteODuplicato() {
        assertThrows(IllegalArgumentException::class.java) { prova(listOf(a)) }
        assertThrows(IllegalArgumentException::class.java) { prova(ids=links+links.first()) }
        assertThrows(IllegalArgumentException::class.java) { prova(listOf(a,b,b)) }
    }
    @Test fun rettifiche() {
        for (c in listOf(b.copy(updatedAt=11),b.copy(totalAmount=62.0),b.copy(jobsiteId=""),
            b.copy(documentDate="2026-04-01"))) {
            assertThrows(IllegalArgumentException::class.java) { prova(listOf(a,c)) }
        }
    }
    @Test fun rifiutaSpesaPrivata() {
        assertThrows(IllegalArgumentException::class.java) { prova(pagamenti=listOf(spesa.copy(scope=FinanceScope.PRIVATE))) }
    }
}
