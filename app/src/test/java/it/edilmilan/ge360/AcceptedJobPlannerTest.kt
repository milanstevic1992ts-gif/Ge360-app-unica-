package it.edilmilan.ge360

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class AcceptedJobPlannerTest {
    private fun item(phase: String, text: String, q: Double = 1.0, unit: String = "corpo") =
        AcceptedJobPlanner.Item(phase, text, q, unit)

    @Test fun bathroomPhasesComeInSiteOrderWithEstimatedDays() {
        val plan = AcceptedJobPlanner.plan(listOf(
            item("Posa", "Rivestimento pareti in gres", 21.4, "m²"),
            item("Demolizione", "Rimozione vasca e rivestimenti"),
            item("Impianti", "Scarico a pavimento"),
            item("Smaltimento", "Smaltimento macerie e FIR")
        ), LocalDate.of(2026, 1, 12))
        assertEquals(listOf("Demolizione", "Smaltimento", "Impianti", "Posa"), plan.phases.map { it.name })
        assertEquals(listOf(1, 0, 2, 2), plan.phases.map { it.days })
        assertEquals(5, plan.workingDays)
        assertEquals(LocalDate.of(2026, 1, 16), plan.end)
    }

    @Test fun endDateSkipsWeekends() {
        assertEquals(LocalDate.of(2026, 1, 19), AcceptedJobPlanner.endDate(LocalDate.of(2026, 1, 15), 3)) // gio → lun
        assertEquals(LocalDate.of(2026, 1, 19), AcceptedJobPlanner.endDate(LocalDate.of(2026, 1, 17), 1)) // sab → lun
    }

    @Test fun materialsUseTheCalculatorOnlyForAreaItems() {
        assertEquals("PIASTRELLE", AcceptedJobPlanner.materialSpec(item("Posa", "Posa piastrelle 60x60", 10.0, "mq")))
        assertNull(AcceptedJobPlanner.materialSpec(item("Posa", "Posa piastrelle", 1.0, "corpo")))
        val plan = AcceptedJobPlanner.plan(listOf(
            item("Posa", "Rivestimento piastrelle", 12.0, "m²"),
            item("Posa", "Pavimento in gres", 8.0, "m2")
        ), LocalDate.of(2026, 1, 12))
        val names = plan.materials.map { it.name }
        assertTrue(names.toString(), names.containsAll(listOf("Piastrelle", "Collante piastrelle", "Stucco fughe")))
        // 20 m² · 4 kg/m² · 1.05 = 84 kg → 4 sacchi da 25 kg
        assertEquals(4.0, plan.materials.first { it.name == "Collante piastrelle" }.quantity, 0.0)
    }

    @Test fun nextMondayIsAlwaysInTheFuture() {
        assertEquals(LocalDate.of(2026, 1, 12), AcceptedJobPlanner.nextMonday(LocalDate.of(2026, 1, 5))) // lun → lun dopo
        assertEquals(LocalDate.of(2026, 1, 12), AcceptedJobPlanner.nextMonday(LocalDate.of(2026, 1, 9)))
    }

    @Test fun phaseWindowsFollowEachOtherAndSkipWeekends() {
        val plan = AcceptedJobPlanner.plan(listOf(
            item("Posa", "Rivestimento pareti in gres", 21.4, "m²"),
            item("Demolizione", "Rimozione vasca e rivestimenti"),
            item("Impianti", "Scarico a pavimento"),
            item("Smaltimento", "Smaltimento macerie e FIR")
        ), LocalDate.of(2026, 1, 15))
        val w = AcceptedJobPlanner.windows(plan, LocalDate.of(2026, 1, 15)) // giovedi'
        assertEquals(LocalDate.of(2026, 1, 15) to LocalDate.of(2026, 1, 15), w["Demolizione"])
        assertEquals(LocalDate.of(2026, 1, 15) to LocalDate.of(2026, 1, 15), w["Smaltimento"]) // 0 giorni: stesso giorno
        assertEquals(LocalDate.of(2026, 1, 16) to LocalDate.of(2026, 1, 19), w["Impianti"]) // ven → lun
        assertEquals(LocalDate.of(2026, 1, 20) to LocalDate.of(2026, 1, 21), w["Posa"])
        assertEquals(plan.end, w.values.maxOf { it.second })
    }
}
