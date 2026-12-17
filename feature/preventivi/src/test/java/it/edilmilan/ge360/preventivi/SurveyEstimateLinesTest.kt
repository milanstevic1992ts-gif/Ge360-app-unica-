package it.edilmilan.ge360.preventivi

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class SurveyEstimateLinesTest {
    private fun floor(room: String, m2: Double) = SurveySurfaceRef(
        planId = "plan-1",
        roomId = "room-$room",
        roomLabel = room,
        surface = SurveyEstimateContract.SURFACE_FLOOR,
        quantity = m2,
        unit = "m²",
        fingerprint = "a".repeat(64)
    )

    private fun skirting(room: String, ml: Double) = SurveySurfaceRef(
        planId = "plan-1",
        roomId = "room-$room",
        roomLabel = room,
        surface = SurveyEstimateContract.SURFACE_SKIRTING,
        quantity = ml,
        unit = "ml",
        fingerprint = "b".repeat(64)
    )

    @Test
    fun measuredLinesAreGroupedByUnitAndSummed() {
        var n = 0
        val lines = SurveyLineBuilder.build(
            listOf(floor("Cucina", 10.0), floor("Bagno", 2.5), skirting("Cucina", 14.0)),
            workCode = "CAP-01",
            workName = "Posa piastrelle",
            mode = SimplePriceMode.MEASURED,
            price = 28.0,
            newId = { "line-${n++}" }
        )
        assertEquals(2, lines.size)
        val area = lines.single { it.unit == "m²" }
        assertEquals(12.5, area.quantity, 0.001)
        assertEquals(2, area.surfaces.size)
        assertEquals(14.0, lines.single { it.unit == "ml" }.quantity, 0.001)
        assertTrue(lines.all { it.valid() })
    }

    @Test
    fun measuredPriceReachesTheEstimateItem() {
        val line = SurveyLineBuilder.build(
            listOf(floor("Cucina", 10.0), floor("Bagno", 2.5)),
            "CAP-01", "Posa piastrelle", SimplePriceMode.MEASURED, 28.0
        ).single()
        val item = line.toEstimateItem()
        assertEquals("unit", item.priceMode)
        assertEquals(12.5, item.quantity, 0.001)
        assertEquals(28.0, item.unitPrice, 0.001)
        assertFalse(SimpleEstimatePricing.isToDefine(item))
        assertEquals("Cucina, Bagno", item.room)
        assertEquals("Posa piastrelle", item.name)
    }

    @Test
    fun toDefineLineStaysPendingAndEditableInTheSimpleFlow() {
        val line = SurveyLineBuilder.build(
            listOf(floor("Cucina", 10.0)), "CAP-02", "Autolivellante", SimplePriceMode.MEASURED_TO_DEFINE, null
        ).single()
        val item = line.toEstimateItem()
        assertTrue(SimpleEstimatePricing.isToDefine(item))
        assertEquals(0.0, item.unitPrice, 0.0)
        assertEquals(10.0, item.quantity, 0.001)
        assertTrue(SimpleEstimatePricing.simpleEditable(item))
        assertFalse(item.internalNote.contains("GE360_"))
        assertTrue(item.internalNote.contains(SurveyEstimateContract.SOURCE_MARKER))
    }

    @Test
    fun lumpSumIsOneLineWithOneUnitPrice() {
        val lines = SurveyLineBuilder.build(
            listOf(floor("Cucina", 10.0), skirting("Cucina", 14.0)),
            "CAP-03", "Demolizione", SimplePriceMode.LUMP_SUM, 850.0
        )
        assertEquals(1, lines.size)
        val item = lines.single().toEstimateItem()
        assertEquals("body", item.priceMode)
        assertEquals("corpo", item.unit)
        assertEquals(850.0, item.unitPrice, 0.001)
        assertTrue(SimpleEstimatePricing.isLump(item))
    }

    @Test
    fun linesSurviveTheJsonRoundTrip() {
        val lines = SurveyLineBuilder.build(
            listOf(floor("Cucina", 10.0), skirting("Cucina", 14.0)),
            "CAP-04", "Rasatura", SimplePriceMode.MEASURED, 12.0, newId = { "fixed" }
        )
        assertEquals(lines, SurveyEstimateLine.listFromJson(SurveyEstimateLine.listToJson(lines)))
    }

    @Test
    fun unreadableJsonGivesNoLines() {
        assertTrue(SurveyEstimateLine.listFromJson("non è json").isEmpty())
        assertTrue(SurveyEstimateLine.listFromJson("").isEmpty())
    }

    @Test
    fun missingPriceIsRefusedBeforeAnythingIsWritten() {
        val line = SurveyLineBuilder.build(
            listOf(floor("Cucina", 10.0)), "CAP-05", "Rasatura", SimplePriceMode.MEASURED, 0.0
        ).single()
        assertFalse(line.valid())
        assertThrows(IllegalArgumentException::class.java) { line.toEstimateItem() }
    }

    @Test
    fun surfaceUnitMustMatchItsKind() {
        val wrongUnit = floor("Cucina", 10.0).copy(unit = "ml")
        assertFalse(wrongUnit.valid())
        assertTrue(floor("Cucina", 10.0).valid())
        assertTrue(skirting("Cucina", 14.0).valid())
    }
}
