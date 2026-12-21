package it.edilmilan.ge360

import it.edilmilan.ge360.PhaseSupplies.Moment
import it.edilmilan.ge360.PhaseSupplies.Need
import it.edilmilan.ge360.PhaseSupplies.PhaseInput
import it.edilmilan.ge360.SiteDayPlanner.Kind
import it.edilmilan.ge360.SiteDayPlanner.PackItem
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class PhaseSuppliesTest {
    private val monday = LocalDate.of(2027, 1, 11)
    private fun tool(n: String) = PackItem(Kind.TOOL, n)
    private fun mat(n: String) = PackItem(Kind.MATERIAL, n)
    private val packs = mapOf(
        "demolizioni" to listOf(tool("Martello demolitore"), tool("Aspiratore"), mat("Sacchi macerie")),
        "piastrelle" to listOf(tool("Tagliapiastrelle"), tool("Aspiratore"), mat("Colla piastrelle"), mat("Stucco fughe"), mat("Livellatori piastrelle")))
    private val needs = mapOf("Posa" to listOf(Need("Collante piastrelle", 4.0, "sacchi 25 kg", "Posa"), Need("Stucco fughe", 8.0, "kg", "Posa"),
        Need("Piastrelle", 60.0, "pz", "Posa", client = true)))
    private fun steps(today: LocalDate) = PhaseSupplies.steps(listOf(
        PhaseInput("Posa", LocalDate.of(2027, 1, 18), LocalDate.of(2027, 1, 20), listOf("piastrelle"), false),
        PhaseInput("Demolizione", monday, monday.plusDays(1), listOf("demolizioni"), false)), packs, needs, today)

    @Test fun purchasesWaitForTheirPhase() {
        // Posa lunedi' 18: tre giorni lavorativi prima e' mercoledi' 13.
        assertEquals(LocalDate.of(2027, 1, 13), PhaseSupplies.prepareOn(LocalDate.of(2027, 1, 18)))
        assertEquals(listOf(Moment.NOW, Moment.LATER), steps(monday).map { it.moment })
        assertEquals(Moment.LATER, steps(LocalDate.of(2027, 1, 12)).last().moment)
        assertEquals(Moment.NEXT, steps(LocalDate.of(2027, 1, 13)).last().moment)
    }

    @Test fun calculatedMaterialReplacesTheGenericOne() {
        val posa = steps(monday).last()
        assertEquals(listOf("Colla piastrelle", "Stucco fughe", "Piastrelle"), posa.buy.map { it.name })
        assertEquals(listOf("Livellatori piastrelle"), posa.check)
    }

    @Test fun toolsComeAndGoWithThePhases() {
        val (demo, posa) = steps(monday)
        assertEquals(listOf("Martello demolitore", "Aspiratore"), demo.bring)
        assertEquals(listOf("Martello demolitore"), demo.takeBack)
        assertEquals(listOf("Tagliapiastrelle"), posa.bring)
        assertEquals(listOf("Aspiratore"), posa.stay)
        assertEquals(listOf("Tagliapiastrelle", "Aspiratore"), posa.takeBack)
    }

    @Test fun doneAndUndatedPhases() {
        fun m(p: PhaseInput) = PhaseSupplies.moment(p, monday)
        assertEquals(Moment.DONE, m(PhaseInput("A", monday, null, emptyList(), true)))
        assertEquals(Moment.UNDATED, m(PhaseInput("A", null, null, emptyList(), false)))
        assertEquals(Moment.NOW, m(PhaseInput("A", monday.plusDays(30), null, emptyList(), false, started = true)))
    }

    @Test fun noticeSaysWhatToBuyAndWhatToCheck() {
        val text = PhaseSupplies.notice("Posa", "lun 18 gen", needs.getValue("Posa").filter { !it.client }, needs.getValue("Posa").filter { it.client })!!
        assertTrue(text.contains("Stucco fughe 8 kg") && text.contains("piastrelle del cliente"))
        assertNull(PhaseSupplies.notice("Posa", "x", emptyList(), emptyList()))
    }

    @Test fun plannerDoesNotBuyForRemovalsOrTwice() {
        fun item(phase: String, text: String) = AcceptedJobPlanner.Item(phase, text, 12.0, "m²")
        assertNull(AcceptedJobPlanner.materialSpec(item("Demolizione", "Rimozione delle piastrelle esistenti")))
        assertNull(AcceptedJobPlanner.materialSpec(item("Posa", "Fugatura delle piastrelle")))
        assertEquals("PIASTRELLE", AcceptedJobPlanner.materialSpec(item("Posa", "Posa delle piastrelle")))
        val bath = AcceptedJobPlanner.plan(listOf(AcceptedJobPlanner.Item("Allestimento", "Allestimento", 1.0, "corpo"),
            AcceptedJobPlanner.Item("Demolizione", "Demolizioni", 1.0, "corpo", 2), AcceptedJobPlanner.Item("Posa", "Posa", 1.0, "corpo", 4),
            AcceptedJobPlanner.Item("Posa", "Fughe", 1.0, "corpo", 4), AcceptedJobPlanner.Item("Pulizia", "Pulizia finale", 1.0, "corpo")), monday)
        assertEquals(6, bath.workingDays)
        assertEquals(listOf("Allestimento", "Demolizione", "Posa", "Pulizia"), bath.phases.map { it.name })
        val windows = AcceptedJobPlanner.windows(bath, monday)
        assertEquals(monday to monday, windows["Allestimento"])
        assertEquals(bath.end to bath.end, windows["Pulizia"])
    }
}
