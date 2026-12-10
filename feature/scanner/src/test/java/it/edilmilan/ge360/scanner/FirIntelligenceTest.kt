package it.edilmilan.ge360.scanner
import org.junit.Assert.*
import org.junit.Test

class FirIntelligenceTest {
    @Test fun labeledFieldsAndWeights() {
        val p = FirIntelligence.extract("""
            FORMULARIO DI IDENTIFICAZIONE RIFIUTI
            ABCDE 000123 XY
            CODICE EER: 17 09 04
            DESCRIZIONE RIFIUTO: Miscugli da demolizione
            PRODUTTORE: Impresa
            TRASPORTATORE: Trasporti Rossi
            TARGA: AB123CD
            DESTINATARIO: Impianto A
            PESO LORDO: 3850 KG
            TARA: 2150 KG
            PESO NETTO: 1700 KG
        """.trimIndent())
        assertTrue(p.fullForm)
        assertEquals("17 09 04", p.fields.eerCode)
        assertEquals("AB123CD", p.fields.vehiclePlate)
        assertEquals("Impresa", p.producer)
        assertEquals(1700.0, p.fields.netWeightKg!!, 0.0)
        assertNull(p.fields.acceptedQuantity)
        assertNull(p.computedNet)
    }
    @Test fun netIsNotInventedOrInverted() {
        assertNull(FirIntelligence.net(100.0, 200.0))
        assertEquals(1700.0, FirIntelligence.net(3850.0, 2150.0)!!, 0.0)
        val p = FirIntelligence.extract("PESO LORDO 3850 KG\nTARA 2150 KG")
        assertNull(p.fields.netWeightKg)
        assertEquals(1700.0, p.computedNet!!, 0.0)
        assertNotNull(FirIntelligence.weightProblem(3850.0, null, 2150.0, 1800.0))
    }
    @Test fun isolatedGrossAndTareAreWeighingNotInvoice() {
        val text = "PESO LORDO 3850 KG\nTARA 2150 KG"
        assertTrue(DocumentClassificationEngine.classify(text).weighingOnly)
        assertEquals(DocumentClassificationEngine.State.UNCERTAIN, DocumentClassificationEngine.classify(text).state)
        val p = FirIntelligence.extract("CODICE EER 17 09 04\nTARGA AB123CD\nPESO NETTO: 1,7 T")
        assertEquals("17 09 04", p.fields.eerCode)
        assertEquals("AB123CD", p.fields.vehiclePlate)
        assertEquals(1700.0, p.fields.netWeightKg!!, 0.0)
    }
    @Test fun ambiguousFieldsAreNotChosen() {
        val p = FirIntelligence.extract("CODICE EER: 17 09 04\nCODICE EER: 17 01 07\nPESO NETTO: 1.700 KG\nDATA EMISSIONE: 31/02/2026")
        assertEquals("", p.fields.eerCode)
        assertNull(p.fields.netWeightKg)
        assertEquals("", p.fields.issueDate)
        assertTrue(p.warnings.size >= 3)
        assertNull(FirIntelligence.decimal("1.700"))
        assertEquals(1700.5, FirIntelligence.decimal("1.700,50")!!, 0.0)
        assertTrue(FirIntelligence.validEer("17 06 05*"))
    }
    @Test fun existingDataArePreservedUntilExplicitEdit() {
        val old = FirRecord(eerCode = "17 01 07", netWeightKg = 200.0)
        val p = FirIntelligence.extract("CODICE EER: 17 09 04\nTARGA: AB123CD\nPESO NETTO: 300 KG")
        val (next, conflicts) = FirIntelligence.suggest(old, p)
        assertEquals(old.eerCode, next.eerCode)
        assertEquals(old.netWeightKg, next.netWeightKg)
        assertEquals("AB123CD", next.vehiclePlate)
        assertEquals(2, conflicts.size)
    }
    @Test fun totalsExcludeDuplicatesOpenAndInconsistent() {
        val a = FirRecord(firNumber = "ABCDE 000123 XY", status = FirStore.STATUS_CLOSED, netWeightKg = 1700.0)
        val totals = FirIntelligence.totals(listOf(a, a.copy(firNumber = "ABCDE000123XY"),
            a.copy(firNumber = "ABCDE000124XY", netWeightKg = 200.0),
            a.copy(firNumber = "ABCDE000125XY", status = FirStore.STATUS_DRAFT),
            a.copy(firNumber = "ABCDE000126XY", entryWeightKg = 10.0, exitWeightKg = 20.0)))
        assertEquals(1, totals.counted)
        assertEquals(4, totals.excluded)
        assertEquals(200.0, totals.kg.toDouble(), 0.0)
    }
}
