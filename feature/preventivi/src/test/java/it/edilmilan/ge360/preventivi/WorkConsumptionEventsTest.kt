package it.edilmilan.ge360.preventivi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkConsumptionEventsTest {
    private fun posa(id: String, m2: Double, collante: Double) = WorkConsumptionEvent(
        id = id,
        jobsiteId = "cantiere-1",
        workCode = "POSA-PIASTRELLE",
        workName = "Posa piastrelle",
        quantity = m2,
        unit = "m²",
        products = listOf(ProductUse("Collante", collante, "kg")),
        recordedAt = 1_000L
    )

    @Test
    fun eventSurvivesJsonRoundTrip() {
        val original = listOf(posa("e1", 10.0, 60.0))
        val back = WorkConsumptionEvent.listFromJson(WorkConsumptionEvent.listToJson(original))
        assertEquals(original, back)
    }

    @Test
    fun eventWithZeroQuantityIsRejected() {
        assertFalse(posa("e2", 0.0, 5.0).valid())
    }

    @Test
    fun brokenEntryIsSkippedAndOthersKept() {
        val good = WorkConsumptionEvent.listToJson(listOf(posa("e3", 8.0, 40.0)))
        val mixed = good.dropLast(1) + ",{\"id\":\"rotto\"}]"
        val parsed = WorkConsumptionEvent.listFromJson(mixed)
        assertEquals(1, parsed.size)
        assertEquals("e3", parsed.single().id)
    }

    @Test
    fun averageYieldIsKgPerM2() {
        val events = listOf(posa("a", 10.0, 60.0), posa("b", 10.0, 50.0))
        assertEquals(5.5, YieldSummary.averageYield(events, "POSA-PIASTRELLE", "Collante")!!, 0.001)
    }

    @Test
    fun averageYieldIsNullWithoutSamples() {
        assertNull(YieldSummary.averageYield(emptyList(), "POSA-PIASTRELLE", "Collante"))
        assertTrue(true)
    }
}
