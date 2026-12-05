package it.edilmilan.ge360.sync

import org.json.JSONArray
import org.json.JSONObject

/** Compare contents without guessing record identity or exposing raw values. */
internal object ConflictSnapshotComparison {
    data class Difference(val field: String, val localCount: Int?, val remoteCount: Int?,
                          val onlyLocal: Int?, val onlyRemote: Int?, val orderOnly: Boolean)

    private fun fingerprint(value: Any): String =
        LocalSnapshotFingerprint.calculate("ge360.conflict.field.v1", JSONObject().put("value", value))

    private fun multiset(rows: JSONArray): Map<String, Int> =
        (0 until rows.length()).map { fingerprint(rows.get(it)) }.groupingBy { it }.eachCount()

    fun compare(local: JSONObject, remote: JSONObject): List<Difference> {
        val fields = (local.keys().asSequence().toSet() + remote.keys().asSequence().toSet()).sorted()
        return fields.mapNotNull { field ->
            val left = local.opt(field)
            val right = remote.opt(field)
            if (left != null && right != null && fingerprint(left) == fingerprint(right)) return@mapNotNull null
            if (left is JSONArray && right is JSONArray) {
                val l = multiset(left)
                val r = multiset(right)
                val onlyL = l.entries.sumOf { (key, n) -> (n - (r[key] ?: 0)).coerceAtLeast(0) }
                val onlyR = r.entries.sumOf { (key, n) -> (n - (l[key] ?: 0)).coerceAtLeast(0) }
                Difference(field, left.length(), right.length(), onlyL, onlyR, onlyL == 0 && onlyR == 0)
            } else Difference(field, (left as? JSONArray)?.length(), (right as? JSONArray)?.length(), null, null, false)
        }
    }
}
