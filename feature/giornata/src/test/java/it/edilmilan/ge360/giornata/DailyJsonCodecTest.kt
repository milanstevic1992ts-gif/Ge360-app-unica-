package it.edilmilan.ge360.giornata

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DailyJsonCodecTest {
    @Test fun sessionHistoricalRateSurvivesRoundTrip() {
        val session=WorkSession(ge360Id="s",personnelId="p",jobsiteId="j",workDate="2026-11-30",
            hourlyRate=23.45,startedAt=60000,endedAt=3660000,createdAt=1,updatedAt=2)
        assertEquals(session,DailyJsonCodec.sessionFromJson(JSONObject(DailyJsonCodec.sessionToJson(session).toString()),99.0))
    }
    @Test fun missingRateUsesLegacyButExplicitZeroDoesNot() {
        assertEquals(17.5,DailyJsonCodec.sessionFromJson(JSONObject(),17.5).hourlyRate,0.0)
        assertEquals(0.0,DailyJsonCodec.sessionFromJson(JSONObject("""{"hourlyRate":0}"""),17.5).hourlyRate,0.0)
    }
    @Test fun assignmentRoundTrip() {
        val row=PersonnelAssignment(ge360Id="a",personnelId="p",jobsiteId="j",workDate="2026-12-01",
            plannedMinutes=480,hourlyRate=21.5,createdAt=1,updatedAt=2)
        assertEquals(row,DailyJsonCodec.assignmentFromJson(DailyJsonCodec.assignmentToJson(row)))
    }
}
