package it.edilmilan.ge360.spese

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class FinanceSyncExportTest {
    private fun row(id: String, scope: String, note: String) = JSONObject().put("id", 7).put("ge360_id", id)
        .put("scope", scope).put("note", note).put("amount", 12.5).put("type", "expense")
        .put("firefly_last_error", "SEGRETO-ERRORE")
    private val full = JSONObject().put("schema", "ge360.spese.v3").put("exported_at", 5L)
        .put("transactions", JSONArray().put(row("a", "business", "Sabbia")).put(row("b", "private", "SEGRETO"))
            .put(row("c", "", "SEGRETO")))
        .put("compensationGuards", JSONArray().put(JSONObject().put("financeUuid", "a"))
            .put(JSONObject().put("financeUuid", "b")))
        .put("auditHistory", JSONArray().put(JSONObject().put("financeUuid", "a").put("before", "SEGRETO")))

    @Test fun onlyBusinessRowsAndListedFieldsLeaveThePhone() {
        val out = FinanceSyncExport.businessOnly(full)
        val rows = out.getJSONArray("transactions")
        assertEquals(1, rows.length())
        assertEquals("Sabbia", rows.getJSONObject(0).getString("note"))
        assertFalse(rows.getJSONObject(0).has("id"))
        assertEquals(1, out.getJSONArray("compensationGuards").length())
        assertEquals(0, out.getJSONArray("auditHistory").length())
        assertFalse(out.toString().contains("SEGRETO"))
    }

    @Test fun theFullBackupIsNotModified() {
        val before = full.toString()
        FinanceSyncExport.businessOnly(full)
        assertEquals(before, full.toString())
    }
}
