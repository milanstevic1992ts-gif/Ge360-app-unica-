package it.edilmilan.ge360.scanner

import org.junit.Assert.*
import org.junit.Test

class SmartArchivePolicyTest {
    private val a=ScannerDocument(ge360Id="550e8400-e29b-41d4-a716-446655440000",type="DDT",
        supplier="Edil Alfa",supplierVat="12345678903",documentNumber="10/26",documentDate="2026-12-01",
        jobsiteId="siteA",jobsiteTitle="Via Giulia",ocrText="DOCUMENTO DI TRASPORTO\nCollànte SACCHI 10")
    private val b=a.copy(ge360Id="550e8400-e29b-41d4-a716-446655440001",documentNumber="11/26",
        jobsiteId="siteB",jobsiteTitle="Altro",ocrText="DOCUMENTO DI TRASPORTO\nMalta SACCHI 5")
    @Test fun searchAcrossFieldsAndOcrIsScoped() {
        val index=SmartArchivePolicy.build(listOf(a,b),emptyList(),"siteA",0){true}
        assertEquals(1,SmartArchivePolicy.filter(index,"giulia collante",SmartArchivePolicy.Filter(),50).total)
        assertEquals(0,SmartArchivePolicy.filter(index,"malta",SmartArchivePolicy.Filter(),50).total)
        assertEquals(0,SmartArchivePolicy.filter(index,"%",SmartArchivePolicy.Filter(),50).total)
        assertTrue(SmartArchivePolicy.filter(index,"collante",SmartArchivePolicy.Filter(),50).hits.single().snippet.contains("Collànte"))
    }
    @Test fun filtersAndFoldersDoNotCopyDocuments() {
        val fir=a.copy(type="FIR",documentNumber="ABCDE 000123 XY")
        val second=fir.copy(ge360Id=b.ge360Id,documentNumber="ABCDE000123XY")
        val foreign=second.copy(ge360Id="third",jobsiteId="siteB")
        val index=SmartArchivePolicy.build(listOf(fir,second,foreign),emptyList(),"",0){true}
        assertEquals(2,SmartArchivePolicy.filter(index,"",SmartArchivePolicy.Filter(fir=SmartArchivePolicy.folder(fir)),50).total)
        assertEquals(2,SmartArchivePolicy.filter(index,"",SmartArchivePolicy.Filter(site="siteA",month="2026-12"),50).total)
        assertEquals(0,SmartArchivePolicy.filter(index,"",SmartArchivePolicy.Filter(site=""),50).total)
    }
    @Test fun problemsIncludeGlobalDuplicateAndMissingPdf() {
        val duplicate=a.copy(ge360Id=b.ge360Id,jobsiteId="siteB")
        val index=SmartArchivePolicy.build(listOf(a,duplicate),emptyList(),"siteA",2){false}
        val row=index.entries.single()
        assertTrue("Possibile duplicato" in row.issues)
        assertTrue("PDF mancante" in row.issues)
        assertEquals(2,index.drafts)
        assertEquals(1,SmartArchivePolicy.filter(index,"",SmartArchivePolicy.Filter(issuesOnly=true),50).total)
    }
    @Test fun paginationAndUnavailableFinance() {
        val rows=(1..120).map{a.copy(ge360Id="id"+it,documentNumber=it.toString(),expenseGe360Id="missing")}
        val index=SmartArchivePolicy.build(rows,null,"",0){true}
        val result=SmartArchivePolicy.filter(index,"",SmartArchivePolicy.Filter(),50)
        assertEquals(120,result.total)
        assertEquals(50,result.hits.size)
        assertEquals(120,result.issues)
        assertFalse(index.financeAvailable)
        assertTrue("Spese non verificabili" in result.hits.first().entry.issues)
    }
    @Test fun changedDdtMakesReconciliationReviewable() {
        val invoice=a.copy(ge360Id="550e8400-e29b-41d4-a716-446655440002",type="FATTURA",
            documentNumber="20/26",documentDate="2026-12-10")
        val linked=invoice.copy(ddtReconciliation=DocumentReconciliation.encode(invoice,listOf(a)))
        val index=SmartArchivePolicy.build(listOf(linked,a),emptyList(),"",0){true}
        assertTrue(index.entries.first{it.doc.type=="FATTURA"}.relation.startsWith("DDT collegati"))
        val changed=SmartArchivePolicy.build(listOf(linked,a.copy(ocrText="changed")),emptyList(),"",0){true}
        assertTrue("Collegamenti DDT da verificare" in changed.entries.first{it.doc.type=="FATTURA"}.issues)
        assertTrue("Collegamenti fattura da verificare" in changed.entries.first{it.doc.type=="DDT"}.issues)
    }
}
