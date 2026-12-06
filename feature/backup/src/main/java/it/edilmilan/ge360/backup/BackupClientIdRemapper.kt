package it.edilmilan.ge360.backup

import org.json.JSONObject

/** Rebind only local numeric IDs. UUIDs and the remainder of the document stay untouched. */
internal object BackupClientIdRemapper {
    fun remap(json: String, collection: String, clientIds: Map<String, Long>): String {
        val root = JSONObject(json)
        val rows = root.optJSONArray(collection) ?: return json
        for (i in 0 until rows.length()) {
            val row = rows.getJSONObject(i)
            val uuid = row.optString("clientGe360Id", "")
            row.put("clientId", clientIds[uuid] ?: 0L)
        }
        return root.toString()
    }
}
