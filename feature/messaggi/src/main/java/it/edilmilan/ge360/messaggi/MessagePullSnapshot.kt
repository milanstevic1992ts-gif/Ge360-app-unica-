package it.edilmilan.ge360.messaggi

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/** Exact wire shape of the existing messages export; no lenient legacy coercion. */
object MessagePullSnapshot {
    const val SCHEMA = "ge360.messaggi.v1"
    private val fields = setOf("title", "body", "category", "tags", "favorite",
        "usage_count", "created_at", "updated_at", "last_used_at")
    private fun keys(o: JSONObject) = o.keys().asSequence().toSet()
    private fun text(o: JSONObject, field: String, limit: Int): String {
        val value = o.get(field) as? String ?: error("Campo modello non testuale")
        require(value.length <= limit && Charsets.UTF_8.newEncoder().canEncode(value)) { "Testo modello non valido" }
        return value
    }
    private fun number(o: JSONObject, field: String): Long {
        val value = o.get(field)
        require(value is Number && value.toString().matches(Regex("^[0-9]+$"))) { "Intero modello non valido" }
        return value.toString().toLongOrNull() ?: error("Intero modello fuori intervallo")
    }

    fun validate(payload: JSONObject): List<MessageTemplate> {
        require(keys(payload) == setOf("app", "module", "formatVersion", "templates") &&
            payload.get("app") == "GE360" && payload.get("module") == "messaggi" &&
            number(payload, "formatVersion") == 1L) { "Formato snapshot Messaggi non supportato" }
        val rows = payload.getJSONArray("templates")
        require(rows.length() <= 5000) { "Troppi modelli da ricevere" }
        var previousUpdated = Long.MAX_VALUE
        return (0 until rows.length()).map { i ->
            val row = rows.getJSONObject(i)
            require(keys(row) == fields) { "Campi modello incompleti o sconosciuti" }
            val title = text(row, "title", 4096)
            val body = text(row, "body", 100000)
            val category = text(row, "category", 4096)
            val tags = text(row, "tags", 16000)
            require(title.isNotBlank() && body.isNotBlank() && category.isNotBlank()) { "Modello incompleto" }
            val favorite = row.get("favorite") as? Boolean ?: error("Preferito non booleano")
            val usage = number(row, "usage_count")
            require(usage <= Int.MAX_VALUE)
            val created = number(row, "created_at")
            val updated = number(row, "updated_at")
            require(updated <= previousUpdated) { "Ordine modelli non compatibile con export Android" }
            previousUpdated = updated
            MessageTemplate(title = title, body = body, category = category, tags = tags,
                favorite = favorite, usageCount = usage.toInt(), createdAt = created,
                updatedAt = updated, lastUsedAt = number(row, "last_used_at"))
        }
    }

    // Python json.dumps(ensure_ascii=False, sort_keys=True, separators=(",",":"))
    // for THIS restricted schema only (ASCII field names and integer numbers).
    fun checksum(payload: JSONObject): String {
        validate(payload)
        val out = StringBuilder()
        fun quote(value: String) {
            out.append('"')
            value.forEach { ch ->
                when (ch) {
                    '"' -> out.append("\\\"")
                    '\\' -> out.append("\\\\")
                    '\b' -> out.append("\\b")
                    '\u000c' -> out.append("\\f")
                    '\n' -> out.append("\\n")
                    '\r' -> out.append("\\r")
                    '\t' -> out.append("\\t")
                    else -> if (ch.code < 32) out.append("\\u").append(ch.code.toString(16).padStart(4, '0'))
                        else out.append(ch)
                }
            }
            out.append('"')
        }
        fun write(value: Any) {
            when (value) {
                is JSONObject -> {
                    out.append('{')
                    value.keys().asSequence().sorted().forEachIndexed { index, key ->
                        if (index > 0) out.append(',')
                        quote(key); out.append(':'); write(value.get(key))
                    }
                    out.append('}')
                }
                is JSONArray -> {
                    out.append('[')
                    for (i in 0 until value.length()) {
                        if (i > 0) out.append(',')
                        write(value.get(i))
                    }
                    out.append(']')
                }
                is String -> quote(value)
                is Boolean, is Number -> out.append(value.toString())
                else -> error("Tipo JSON non supportato")
            }
        }
        write(payload)
        return MessageDigest.getInstance("SHA-256").digest(out.toString().toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
}
