package it.edilmilan.ge360.planimetrie

import org.junit.Assert.*
import org.junit.Test

class SmartSurveyMetricsTest {
    @Test fun decimalAndInvalidInput() {
        assertEquals(2.795, SmartSurveyMetrics.number("2,795")!!, 0.0)
        assertEquals(0.0, SmartSurveyMetrics.number("")!!, 0.0)
        assertNull(SmartSurveyMetrics.number("2,8.5"))
        assertNull(SmartSurveyMetrics.number("-2"))
        assertNull(SmartSurveyMetrics.number("NaN"))
    }

    @Test fun rectangularPreviewUsesCanonicalGrossQuantities() {
        val room = FloorPlanRoom(length = 4.0, width = 3.0, height = 2.7)
        SmartSurveyMetrics.validate(room)
        val summary = SmartSurveyMetrics.summary(listOf(room), emptyMap())
        assertTrue(summary.contains("Pavimento: 12 m²"))
        assertTrue(summary.contains("Soffitto: 12 m²"))
        assertTrue(summary.contains("Pareti lorde: 37,80 m²"))
    }

    @Test fun incompleteProfileNotReportedAsComplete() {
        val valid = FloorPlanRoom(length = 4.0, width = 3.0, height = 2.7)
        val incomplete = FloorPlanRoom(mode = FloorPlanRoomModes.WALLS)
        val summary = SmartSurveyMetrics.summary(listOf(valid, incomplete), emptyMap())
        assertTrue(summary.contains("Pavimento: da completare (1/2)"))
        assertFalse(summary.contains("Pavimento: 12 m²"))
        assertTrue(SmartSurveyMetrics.room(valid.copy(height=0.0), emptyList()).contains("Pareti lorde da rilevare"))
    }

    @Test fun rejectsInvalidLShape() {
        assertTrue(runCatching {
            SmartSurveyMetrics.validate(FloorPlanRoom(mode=FloorPlanRoomModes.L_SHAPE,
                length=4.0, width=3.0, cutWidth=4.0, cutHeight=1.0))
        }.isFailure)
    }
}
