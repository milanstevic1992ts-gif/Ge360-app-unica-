package it.edilmilan.ge360.preventivi

import org.json.JSONArray
import org.json.JSONObject

/** Contratto M01 `ge360.work-progress.v1`: stato attuale delle lavorazioni e ultimi cambi. */
internal object WorkProgressExport {
    const val SCHEMA = "ge360.work-progress.v1"

    data class Item(val itemId: String, val estimateId: String, val status: String, val updatedAt: Long)
    data class Change(val itemId: String, val estimateId: String, val previous: String, val status: String, val at: Long)

    fun json(items: List<Item>, changes: List<Change>): String = JSONObject()
        .put("schema", SCHEMA)
        .put("items", JSONArray().apply {
            items.forEach { put(JSONObject().put("itemGe360Id", it.itemId).put("estimateGe360Id", it.estimateId)
                .put("status", it.status).put("updatedAt", it.updatedAt)) }
        })
        .put("changes", JSONArray().apply {
            changes.forEach { put(JSONObject().put("itemGe360Id", it.itemId).put("estimateGe360Id", it.estimateId)
                .put("previous", it.previous).put("status", it.status).put("at", it.at)) }
        })
        .toString()
}
