package it.edilmilan.ge360.centrocantiere

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class PlannedMaterialAmountTest {
    private val id="c3029691-961e-4e8e-9ac9-f027201c7e15"
    @Test fun decimalRoundTripAndLegacy() {
        val a=PlannedMaterialAmount.parse("2,50","kg")
        val d=QuickTaskDetails(materialIds=listOf(id),materialAmounts=mapOf(id to a))
        d.validate(null)
        assertEquals(d,QuickTaskDetails.decode(d.encode()))
        assertEquals("2.50",a.quantity)
        assertTrue(QuickTaskDetails.decode(org.json.JSONObject(d.encode()).apply { remove("materialAmounts") }.toString()).materialAmounts.isEmpty())
    }
    @Test fun rejectsZeroOrUnknownReference() {
        assertTrue(runCatching { PlannedMaterialAmount.parse("0","kg") }.isFailure)
        assertTrue(runCatching { PlannedMaterialAmount.parse("NaN","kg") }.isFailure)
        assertTrue(runCatching { QuickTaskDetails(materialAmounts=mapOf(id to PlannedMaterialAmount("1","kg"))).validate(null) }.isFailure)
    }
}
