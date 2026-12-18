package it.edilmilan.ge360.attrezzi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TomorrowPlannerTest {
    private val cantu = TomorrowPlanner.Job("cantu", "Via Cantu")
    private val giulia = TomorrowPlanner.Job("giulia", "Via Giulia")

    private fun res(job: String, kind: ResourceKind, name: String, qty: Double = 1.0, unit: String = "pz",
                    status: String = JobResource.STATUS_TO_BRING) =
        JobResource(jobsiteId = job, kind = kind, name = name, quantity = qty, unit = unit, status = status)

    private val resources = mapOf(
        "cantu" to listOf(
            res("cantu", ResourceKind.TOOL, "Staggia"),
            res("cantu", ResourceKind.MATERIAL, "Collante", 4.0, "sacchi"),
            res("cantu", ResourceKind.TOOL, "Flessibile", status = "In cantiere")
        ),
        "giulia" to listOf(
            res("giulia", ResourceKind.TOOL, "staggia"),
            res("giulia", ResourceKind.MATERIAL, "Collante", 2.0, "sacchi"),
            res("giulia", ResourceKind.MATERIAL, "Primer", 1.0, "lt")
        )
    )

    @Test fun mergesAcrossJobsitesAndBuysOnlyTheShortfall() {
        val plan = TomorrowPlanner.plan(listOf(cantu, giulia), resources,
            stock = { name, _ -> if (name == "Collante") 3.0 else if (name == "Primer") 5.0 else null }, marginPercent = 0)
        val glue = plan.toBuy.single()
        assertEquals("Collante", glue.name)
        assertEquals(6.0, glue.needed, 0.0)
        assertEquals(3.0, glue.toBuy, 0.0)
        assertEquals(listOf("Primer"), plan.fromStock.map { it.name })
    }

    @Test fun sharedToolIsFlaggedAndToolsAlreadyOnSiteAreSkipped() {
        val plan = TomorrowPlanner.plan(listOf(cantu, giulia), resources, stock = { _, _ -> null }, marginPercent = 0)
        assertEquals(listOf("Staggia"), plan.tools.map { it.name })
        assertTrue(plan.tools.single().conflict)
    }

    @Test fun marginAddsSafetyStock() {
        val plan = TomorrowPlanner.plan(listOf(cantu), resources, stock = { _, _ -> 0.0 }, marginPercent = 25)
        assertEquals(5.0, plan.toBuy.single().toBuy, 0.0)
        assertTrue(TomorrowPlanner.shoppingText(plan, "domani").contains("Collante: 5 sacchi"))
    }
}
