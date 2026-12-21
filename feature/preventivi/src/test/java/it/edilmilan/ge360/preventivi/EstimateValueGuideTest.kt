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

    @Test fun coversAllStandardTitles() {
        val missed = StandardWorkCatalog.entries.filter { EstimateValueGuide.classify(it.toEstimateItem()) == null }
        assertTrue(missed.map { it.title }.toString(), missed.isEmpty())
    }

    @Test fun differentTradesUseSpecificLanguage() {
        for ((job, word) in listOf("Rasatura" to "luce", "Controsoffitto" to "lastre",
            "Posa laminato" to "soglie", "Isolamento" to "isolante",
            "Impermeabilizzazione terrazzo" to "raccordi", "Rimozione pavimento" to "rimozione")) {
            val text = EstimateValueGuide.summary(record(job)).lowercase()
            assertTrue(job, word in text)
            assertFalse(job, "bagni" in text)
        }
    }

    @Test fun mixedWorksAreBoundedAndDoNotIncludeOptionalJobs() {
        val r = record("Pitturazione", "Pulizia finale", "Rasatura", "Impermeabilizzazione doccia",
            "Posa piastrelle", "Isolamento", "Smaltimento", "Massetto", "Cartongesso")
        r.items[3].optional = true
        assertEquals(5, EstimateValueGuide.highlights(r).size)
        assertFalse("doccia" in EstimateValueGuide.summary(r))
    }

    @Test fun referencesFollowTheActualOperation() {
        assertEquals("demolizione", EstimateNorms.forItem(EstimateItem(name = "Demolizione piastrelle"))?.key)
        assertFalse("14891" in EstimateNorms.forItem(EstimateItem(name = "Impermeabilizzazione doccia"))!!.text)
        assertFalse("13300" in EstimateValueGuide.summary(record("Pittura esterna")))
        assertFalse("11493" in EstimateValueGuide.summary(record("Posa laminato")))
        assertTrue("11493" in EstimateValueGuide.summary(record("Posa piastrelle")))
    }
    @Test fun guideNamesTheIncludedWorkAndItsRoom() {
        val r = record("Rasatura armata con rete")
        r.items.first().room = "Soggiorno"
        assertTrue("Rasatura armata con rete · Soggiorno" in EstimateValueGuide.summary(r))
    }

    @Test fun coverUsesIncludedWorkOnly() {
        val r = record("Impermeabilizzazione doccia", "Rasatura", "Pitturazione interna")
        assertTrue(EstimateValueGuide.coverLine(r).contains("protezione"))
        r.items.first().optional = true
        assertTrue(EstimateValueGuide.coverLine(r).contains("pittura"))
        r.items.last().included = false
        assertTrue(EstimateValueGuide.coverLine(r).contains("rasatura"))
    }

    @Test fun coverDistinguishesTradesAndWholeApartment() {
        for ((job, word) in listOf("Posa laminato" to "posa", "Isolamento" to "isolamento",
            "Controsoffitto" to "lastre", "Impermeabilizzazione terrazzo" to "tenuta",
            "Demolizione cartongesso" to "Rimuovere", "Altro" to "Ogni fase")) {
            assertTrue(job, EstimateValueGuide.coverLine(record(job)).contains(word))
        }
        val r = record("Impermeabilizzazione doccia", "Posa laminato", "Pitturazione")
        r.title = "Appartamento completo"
        assertTrue(EstimateValueGuide.coverLine(r).contains("casa"))
    }
    @Test fun comparisonReflectsTheScope() {
        val r = record("Impermeabilizzazione doccia", "Posa piastrelle", "Pitturazione")
        r.items.last().optional = true
        val questions = EstimateValueGuide.questions(r)
        assertEquals(5, questions.distinct().size)
        assertTrue(questions.first().contains("acqua"))
        assertTrue(questions.none { "pittura" in it })
        assertTrue(EstimateValueGuide.questions(record("Controsoffitto")).first().contains("lastre"))
        assertEquals(5, EstimateValueGuide.questions(record("Altro")).size)
    }
}
