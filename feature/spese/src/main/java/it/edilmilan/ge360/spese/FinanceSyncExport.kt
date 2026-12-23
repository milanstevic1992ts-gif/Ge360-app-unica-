package it.edilmilan.ge360.spese

import org.json.JSONArray
import org.json.JSONObject

/**
 * Copia per il Data Hub: solo movimenti aziendali e campi elencati qui.
 * La cronologia resta sul telefono, perché può contenere versioni private dello stesso movimento.
 * Il backup completo continua a usare FinanceStore.exportJson().
 */
internal object FinanceSyncExport {
    private val FIELDS = listOf("ge360_id", "type", "amount", "category", "note", "date", "scope",
        "jobsite_id", "jobsite_code", "jobsite_title", "firefly_id", "firefly_status",
        "created_at", "updated_at")

    fun businessOnly(full: JSONObject): JSONObject {
        val rows = JSONArray()
        val ids = hashSetOf<String>()
        val source = full.getJSONArray("transactions")
        for (i in 0 until source.length()) {
            val row = source.getJSONObject(i)
            if (row.optString("scope") != "business") continue
            ids += row.getString("ge360_id")
            rows.put(JSONObject().apply { FIELDS.forEach { if (row.has(it)) put(it, row.get(it)) } })
        }
        val guards = JSONArray()
        val allGuards = full.optJSONArray("compensationGuards") ?: JSONArray()
        for (i in 0 until allGuards.length()) allGuards.getJSONObject(i)
            .takeIf { it.optString("financeUuid") in ids }?.let { guards.put(it) }
        return JSONObject().put("schema", full.getString("schema")).put("exported_at", full.get("exported_at"))
            .put("transactions", rows).put("compensationGuards", guards).put("auditHistory", JSONArray())
    }
}
