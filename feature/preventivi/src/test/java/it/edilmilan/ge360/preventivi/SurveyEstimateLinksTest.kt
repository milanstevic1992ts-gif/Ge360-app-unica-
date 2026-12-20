package it.edilmilan.ge360.preventivi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class SurveyEstimateLinksTest {
    private fun ref(plan: String, room: String) = SurveySurfaceRef(
        planId = plan,
        roomId = "room-$room",
        roomLabel = room,
        surface = SurveyEstimateContract.SURFACE_FLOOR,
        quantity = 10.0,
        unit = "m²",
        fingerprint = "a".repeat(64)
    )

    @Test
    fun surveyLineRemembersItsPlan() {
        val line = SurveyEstimateLine(
            id = "l1", workCode = "CAP-01", workName = "Autolivellante",
            mode = SimplePriceMode.MEASURED_TO_DEFINE, unit = "m²", price = 0.0,
            surfaces = listOf(ref("plan-A", "Cucina"))
        )
        val item = line.toEstimateItem()
        assertEquals(setOf("plan-A"), SurveyEstimateLinks.planIdsOfItem(item))
    }

    @Test
    fun pricingAPendingLinePreservesAllPlans() {
        val item = SurveyEstimateLine(
            id = "l2", workCode = "CAP-02", workName = "Posa",
            mode = SimplePriceMode.MEASURED_TO_DEFINE, unit = "m²", price = 0.0,
            surfaces = listOf(ref("plan-A", "Bagno"), ref("plan-B", "Sala"))
        ).toEstimateItem()
        val plans = setOf("plan-A", "plan-B")
        assertEquals(plans, SurveyEstimateLinks.planIdsOfItem(item))
        SimpleEstimatePricing.apply(item, SimplePriceMode.MEASURED, 20.0, "m²", 32.0)
        assertEquals(plans, SurveyEstimateLinks.planIdsOfItem(item))
    }

    @Test fun explicitPlanSurvivesBackupWithoutMeasuredLines() {
        val record = EstimateRecord(surveyId = "plan-A", surveyTitle = "Cucina")
        val copy = EstimateJsonCodec.recordFromJson(EstimateJsonCodec.recordToJson(record))
        assertEquals(setOf("plan-A"), SurveyEstimateLinks.planIdsOf(copy))
        assertEquals("Cucina", copy.surveyTitle)
        assertTrue(!EstimateJsonCodec.recordToJson(EstimateRecord()).has("surveyId"))
    }

    @Test
    fun manualItemHasNoPlan() {
        val item = EstimateItem(ge360Id = "m1", name = "Pulizia finale", internalNote = "")
        assertTrue(SurveyEstimateLinks.planIdsOfItem(item).isEmpty())
    }

    @Test
    fun brokenNoteIsIgnored() {
        val item = EstimateItem(ge360Id = "b1", name = "X", internalNote = "RILIEVO_SUPERFICI_V1:{non json")
        assertTrue(SurveyEstimateLinks.planIdsOfItem(item).isEmpty())
    }
}
