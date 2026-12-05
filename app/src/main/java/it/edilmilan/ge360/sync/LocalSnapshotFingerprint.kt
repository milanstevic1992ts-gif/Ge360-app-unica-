package it.edilmilan.ge360.sync

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/** Local-only fingerprint. Do not send as Python canonical_checksum. */
internal object LocalSnapshotFingerprint {
    fun calculate(schema: String, payload: JSONObject): String {
        val digest = MessageDigest.getInstance("SHA-256")
        fun add(value: String) { digest.update(value.toByteArray(Charsets.UTF_8)) }
        fun visit(value: Any?) {
            when {
                value == null || value === JSONObject.NULL -> add("n;")
                value is JSONObject -> {
                    add("{")
                    val keys = value.keys().asSequence().sorted().toList()
                    keys.forEach { key -> add(JSONObject.quote(key)); add(":"); visit(value.get(key)) }
                    add("}")
                }
                value is JSONArray -> {
                    add("[")
                    for (i in 0 until value.length()) visit(value.get(i))
                    add("]")
                }
                value is String -> { add("s"); add(JSONObject.quote(value)); add(";") }
                value is Boolean -> add(if (value) "t;" else "f;")
                value is Number -> { add("d"); add(JSONObject.numberToString(value)); add(";") }
                else -> error("Tipo snapshot Data Hub non supportato")
            }
        }
        add("ge360-local-fingerprint-v1:")
        visit(schema)
        visit(payload)
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
