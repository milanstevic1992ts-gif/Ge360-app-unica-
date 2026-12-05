package it.edilmilan.ge360.sync

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/**
 * Conservative candidate for backend Python json.dumps(sort_keys=True,
 * ensure_ascii=False, separators=(",",":")). Never used to authorize a
 * write alone: both outbound proof and remote checksum must match.
 * Unsupported numeric forms return null, not an approximate hash.
 */
internal object WireChecksumCandidate {
    private val integer = Regex("^-?(0|[1-9][0-9]*)$")
    private val decimal = Regex("^-?(0|[1-9][0-9]*)\\.[0-9]+$")

    fun candidate(payload: JSONObject): String? = runCatching {
        val out = StringBuilder()
        fun quote(value: String) {
            require(Charsets.UTF_8.newEncoder().canEncode(value))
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
        fun write(value: Any?, depth: Int) {
            require(depth <= 64)
            when {
                value == null || value === JSONObject.NULL -> out.append("null")
                value is JSONObject -> {
                    out.append('{')
                    val keys = value.keys().asSequence().sorted().toList()
                    // Java UTF-16 and Python Unicode ordering need not agree
                    // for supplementary-plane object keys. Fail closed.
                    require(keys.none { it.any { ch -> Character.isSurrogate(ch) } })
                    keys.forEachIndexed { index, key ->
                        if (index > 0) out.append(',')
                        quote(key); out.append(':'); write(value.get(key), depth + 1)
                    }
                    out.append('}')
                }
                value is JSONArray -> {
                    out.append('[')
                    for (i in 0 until value.length()) {
                        if (i > 0) out.append(',')
                        write(value.get(i), depth + 1)
                    }
                    out.append(']')
                }
                value is String -> quote(value)
                value is Boolean -> out.append(value.toString())
                value is Number -> {
                    val raw = value.toString()
                    // No exponent conversion, no rounding or guessing.
                    require(integer.matches(raw) || decimal.matches(raw))
                    out.append(raw)
                }
                else -> error("Tipo JSON non supportato")
            }
        }
        write(payload, 0)
        MessageDigest.getInstance("SHA-256").digest(out.toString().toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }.getOrNull()

    fun outbound(payload: JSONObject): String? = runCatching {
        // Hash the JSON shape the HTTP writer actually serializes, not the
        // in-memory number representation before serialization.
        candidate(JSONObject(payload.toString()))
    }.getOrNull()
}
