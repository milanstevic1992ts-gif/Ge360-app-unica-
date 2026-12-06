package it.edilmilan.ge360.backup

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BackupClientIdRemapperTest {
    @Test fun missingCollectionPreservesOriginalBytes() {
        val json="{ \"schema\": \"legacy\" }"
        assertEquals(json,BackupClientIdRemapper.remap(json,"estimates",emptyMap()))
    }
    @Test fun remappingPreservesUuidAndHistoricalTotal() {
        val json="""{"estimates":[{"clientGe360Id":"c","clientId":99,"finalTotal":123.45,"calculationVersion":1}]}"""
        val row=JSONObject(BackupClientIdRemapper.remap(json,"estimates",mapOf("c" to 7L))).getJSONArray("estimates").getJSONObject(0)
        assertEquals(7L,row.getLong("clientId"))
        assertEquals("c",row.getString("clientGe360Id"))
        assertEquals(123.45,row.getDouble("finalTotal"),0.0)
        assertEquals(1,row.getInt("calculationVersion"))
    }
    @Test fun missingUuidUsesZeroRatherThanOldNumericId() {
        val json="""{"jobsites":[{"clientGe360Id":"missing","clientId":99}]}"""
        val row=JSONObject(BackupClientIdRemapper.remap(json,"jobsites",emptyMap())).getJSONArray("jobsites").getJSONObject(0)
        assertEquals(0L,row.getLong("clientId"))
    }
}
