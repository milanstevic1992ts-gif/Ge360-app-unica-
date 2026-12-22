package it.edilmilan.ge360.centrocantiere

import it.edilmilan.ge360.preventivi.BathroomTemplate
import it.edilmilan.ge360.preventivi.EstimateItem
import it.edilmilan.ge360.preventivi.RoomLump
import it.edilmilan.ge360.preventivi.StandardWorkCatalog
import it.edilmilan.ge360.preventivi.TerraceTemplate
import org.junit.Assert.*
import org.junit.Test

class WorkPhaseRulesTest {
    private fun phase(name: String) = WorkPhaseRules.classify(name).phase
    private fun bath(o: BathroomTemplate.Options) = BathroomTemplate.items(o, 4000.0, emptyMap()).single().apply { total = 4000.0 }

    @Test fun longDescriptionsNeverMoveTheWork() {
        val expected = mapOf("CAP-01" to "Allestimento", "CAP-02" to "Demolizione", "CAP-03" to "Smaltimento", "CAP-04" to "Ripristini",
            "CAP-05" to "Ripristini", "CAP-06" to "Ripristini", "CAP-07" to "Finiture", "CAP-08" to "Finiture", "CAP-09" to "Finiture",
            "CAP-11" to "Cartongesso", "CAP-13" to "Posa", "CAP-14" to "Posa", "CAP-18" to "Posa", "CAP-20" to "Impermeabilizzazione",
            "CAP-34" to "Cartongesso", "CAP-42" to "Pulizia")
        for ((code, phase) in expected)
            assertEquals(code, phase, WorkPhaseRules.tasks(StandardWorkCatalog.byCode(code)!!.toEstimateItem()).single().phase)
    }

    @Test fun bathroomBecomesItsPhasesInOrder() {
        val tasks = WorkPhaseRules.tasks(bath(BathroomTemplate.Options()))
        assertEquals(listOf("Allestimento", "Demolizione", "Smaltimento", "Impianti", "Ripristini", "Posa", "Finiture", "Pulizia"),
            tasks.map { it.phase }.distinct())
        assertEquals(WorkPhaseRules.CLIENT_TRADES, tasks.single { WorkPhaseRules.isOthersWork(it) }.title)
        val all = WorkPhaseRules.tasks(bath(BathroomTemplate.Options(plumbing = true, electrical = true)))
        assertTrue(all.none(WorkPhaseRules::isOthersWork))
        assertEquals(2, all.count { it.phase == "Impianti" })
        assertEquals("Intervento dell'elettricista", WorkPhaseRules.tasks(bath(BathroomTemplate.Options(plumbing = true))).single(WorkPhaseRules::isOthersWork).title)
    }

    @Test fun roomLumpBecomesItsWorksWithoutLosingMoney() {
        val spec = RoomLump.Spec(listOf("CAP-02", "CAP-14", "CAP-09").map { RoomLump.Work(it, StandardWorkCatalog.byCode(it)!!.title) })
        val item = RoomLump.item(spec, "Cucina", 3000.0)
        assertEquals(listOf("Allestimento", "Demolizione", "Posa", "Finiture", "Smaltimento"), WorkPhaseRules.tasks(item).map { it.phase })
        assertEquals(3000.0, WorkPhaseRules.values(item).sumOf { it.second }, 0.001)
    }

    @Test fun bathroomValueIsSplitWithoutLosingMoney() {
        val values = WorkPhaseRules.values(bath(BathroomTemplate.Options()))
        assertEquals(4000.0, values.sumOf { it.second }, 0.001)
        assertTrue(values.none { WorkPhaseRules.isOthersWork(it.first) })
        val one = EstimateItem(name = "Pitturazione", total = 500.0)
        assertEquals(500.0, WorkPhaseRules.values(one).single().second, 0.0)
    }

    @Test fun terraceVoicesHaveTheRightPhase() {
        val phases = TerraceTemplate.voices(TerraceTemplate.Options(walls = TerraceTemplate.Walls.ARMED)).associate { it.title to phase(it.title) }
        assertEquals("Demolizione", phases["Demolizione del massetto"])
        assertEquals("Ripristini", phases["Rifacimento del massetto"])
        assertEquals("Impermeabilizzazione", phases["Rifacimento della guaina"])
        assertEquals("Posa", phases["Posa delle piastrelle"])
        assertEquals("Finiture", phases["Pittura"])
        assertEquals("Pulizia", phases["Smaltimento dei rifiuti delle lavorazioni"])
        assertEquals("Lavorazioni", phase("Montaggio cucina"))
    }
}
