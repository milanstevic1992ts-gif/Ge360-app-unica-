package it.edilmilan.ge360.fisco

import org.junit.Test
import org.junit.Assert.*
import it.edilmilan.ge360.scanner.ScannerDocument

class FatturaXmlTest {
    private val mio = "11111111111"
    private val altro = "22222222222"
    private fun parte(tag: String, id: String) = """
        <$tag><DatiAnagrafici><IdFiscaleIVA><IdPaese>IT</IdPaese><IdCodice>$id</IdCodice></IdFiscaleIVA>
        <Anagrafica><Denominazione>Parte $id</Denominazione></Anagrafica></DatiAnagrafici></$tag>"""
    private fun rif(n: String) = "<DatiDDT><NumeroDDT>$n</NumeroDDT><DataDDT>2026-03-01</DataDDT></DatiDDT>"
    private val xml = """
        <p:FatturaElettronica xmlns:p="urn:prova"><FatturaElettronicaHeader>
        ${parte("CedentePrestatore",altro)}${parte("CessionarioCommittente",mio)}
        </FatturaElettronicaHeader><FatturaElettronicaBody><DatiGenerali><DatiGeneraliDocumento>
        <TipoDocumento>TD24</TipoDocumento><Divisa>EUR</Divisa><Data>2026-03-31</Data>
        <Numero>A/10</Numero><ImportoTotaleDocumento>122.00</ImportoTotaleDocumento>
        </DatiGeneraliDocumento>${rif("1")}${rif("2")}</DatiGenerali><DatiBeniServizi>
        <DatiRiepilogo><ImponibileImporto>100.00</ImponibileImporto><Imposta>22.00</Imposta></DatiRiepilogo>
        </DatiBeniServizi></FatturaElettronicaBody></p:FatturaElettronica>""".trimIndent()
    private val a = ScannerDocument(type="DDT",supplierVat=altro,documentNumber="1",documentDate="2026-03-01",totalAmount=62.0)
    private val b = a.copy(documentNumber="2",totalAmount=60.0)
    private fun leggi(s: String = xml) = FatturaXml.leggi(s,mio)
    @Test fun acquisto() {
        val f = leggi()
        assertFalse(f.vendita)
        assertEquals(10000L,f.netto)
        assertEquals(2200L,f.iva)
        assertTrue(f.verifica(listOf(a,b)).ok)
    }
    @Test fun emessa() {
        val f = FatturaXml.leggi(xml,altro)
        assertTrue(f.vendita)
        assertTrue(f.verifica(emptyList()).ok)
    }
    @Test fun anomalie() {
        val f = leggi()
        for (x in listOf(b.copy(totalAmount=59.99), b.copy(totalAmount=null), b.copy(supplierVat=mio),
            b.copy(documentDate="2026-03-02"))) assertFalse(f.verifica(listOf(a,x)).ok)
        assertFalse(f.verifica(listOf(a)).ok)
        assertFalse(f.verifica(listOf(a,b,b)).ok)
    }
    @Test fun riferimentiRipetuti() {
        assertTrue(leggi(xml.replace(rif("1"),rif("1")+rif("1"))).verifica(listOf(a,b)).ok)
    }
    @Test fun senzaRiferimenti() {
        val s = xml.replace(rif("1")+rif("2"),"")
        assertFalse(leggi(s).verifica(emptyList()).ok)
        assertTrue(leggi(s.replace("TD24","TD01")).verifica(emptyList()).ok)
    }
    @Test fun rifiuta() {
        for (s in listOf(xml.replace("TD24","TD04"), xml.replace("122.00","120.00"),
            xml.replace(mio,"33333333333"), "<!DOCTYPE a>"+xml, xml.replace("2026","2025")))
            assertTrue(runCatching { leggi(s) }.isFailure)
    }
}
