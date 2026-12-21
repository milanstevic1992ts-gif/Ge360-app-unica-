package it.edilmilan.ge360.preventivi

import org.junit.Assert.*
import org.junit.Test

class EstimateValueGuideTest {
    private fun record(vararg names: String) = EstimateRecord(items = names.map { EstimateItem(name = it) }.toMutableList())
    private fun titles(r: EstimateRecord) = EstimateValueGuide.points(r).map { it.title }

    @Test fun excludesOptionalAndUnselectedWork() {
        val r = record("Rasatura", "Pitturazione", "Impermeabilizzazione doccia")
        r.items[0].optional = true
        r.items[2].included = false
        assertEquals(listOf("Pitturazione"), titles(r))
    }

    @Test fun noInferencesFromNotesOrMaterials() {
        val r = record("Intervento su misura", "Senza pittura", "Rasatura esclusa", "Fornitura cartongesso")
        r.items.first().apply { description = "Prima della rasatura"; internalNote = "Pitturazione"; category = "Cartongesso" }
        assertEquals("", EstimateValueGuide.summary(r))
    }

    @Test fun noDuplicatesForMultipleRooms() {
        val r = record("Rasatura parete", "STUCCATURA", "Tinteggiatura")
        r.items[1].room = "Cucina"
        assertEquals(listOf("Preparazione delle superfici", "Pitturazione"), titles(r))
    }

    @Test fun removalDoesNotImplyInstallation() {
        assertEquals(listOf("Demolizioni e rimozioni"), titles(record("Demolizione cartongesso", "Rimozione pavimento in piastrelle")))
    }

    @Test fun catalogAndBothSupplyTypes() {
        val r = record()
        listOf("CAP-21", "CAP-14", "CAP-34").forEach { r.items += StandardWorkCatalog.byCode(it)!!.toEstimateItem() }
        r.materialsClient = "Piastrelle"
        r.materialsIncluded = "Collante"
        assertEquals(listOf("Impermeabilizzazione", "Posa e rivestimenti", "Cartongesso e controsoffitti", "Forniture"), titles(r))
    }

    @Test fun expressIncludesGuideWithoutPrivateDataOrChanges() {
        val r = record("Pitturazione")
        r.items[0].internalNote = "MARGINE PRIVATO"
        r.finalTotal = 1000.06
        val before = r.toString()
        val body = EstimatePdfPolicy.content(r, false).body
        assertTrue(body.contains(EstimateValueGuide.summary(r)))
        assertTrue(body.contains("numero di mani"))
        assertFalse(body.contains("MARGINE PRIVATO"))
        assertEquals(before, r.toString())
    }
}
