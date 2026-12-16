package it.edilmilan.ge360.core.bridge

import org.json.JSONObject
import java.security.MessageDigest
import java.util.UUID

/** Direct asynchronous Dots Bridge HTTP API; never calls api.openai.com. */
object UltronBridgeProtocol {
    const val CHANNEL = "ge360-ultron"
    const val MAX_TEXT = 16000
    fun validId(id: String): Boolean = id.matches(Regex("req_[A-Za-z0-9_-]{1,128}"))
    fun validKey(key: String): Boolean = runCatching { UUID.fromString(key).toString() == key }.getOrDefault(false)
    fun fingerprint(text: String): String = MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 255) }
    fun payload(text: String, key: String): JSONObject {
        require(text.isNotBlank() && text.length <= MAX_TEXT && validKey(key))
        return JSONObject().put("text", text).put("channel", CHANNEL)
            .put("idempotency_key", key).put("metadata", JSONObject().put("source", "ge360-android"))
    }
}
data class UltronUpdate(val sequence: Long, val kind: String, val text: String)
data class UltronRequestStatus(val delivery: String, val reply: String, val updates: List<UltronUpdate>, val truncated: Boolean) {
    val terminal: Boolean get() = delivery in setOf("failed", "cancelled") || reply in setOf("replied", "expired", "cancelled")
}

class UltronBridgeClient(private val config: BridgeServiceConfig, private val http: JsonHttpClient = JsonHttpClient()) {
    init {
        require(config.configured && !config.credentialUnavailable && config.token.isNotBlank() &&
            config.baseUrl.startsWith("https://", true) && !config.allowInsecureHttp) {
            "Configura HTTPS e chiave Dots Bridge"
        }
        // No accidental use of the paid OpenAI endpoint.
        val host = BridgeRequestPolicy.endpoint(config.baseUrl).host.lowercase(java.util.Locale.ROOT)
        require(host != "openai.com" && !host.endsWith(".openai.com")) { "Usa il tuo Dots Bridge, non le API OpenAI" }
    }
    fun checkConnection() {
        // Authenticated endpoint, unlike /health.
        http.request(config, "/api/subscriptions").jsonObject()
    }
    fun send(text: String, key: String): String {
        val result = http.request(config, "/api/messages", "POST",
            UltronBridgeProtocol.payload(text, key)).jsonObject()
        return result.getString("request_id").also { require(UltronBridgeProtocol.validId(it)) }
    }
    fun status(id: String): UltronRequestStatus {
        require(UltronBridgeProtocol.validId(id))
        val root = http.request(config, "/api/messages/$id").jsonObject()
        val updates = mutableListOf<UltronUpdate>()
        var after = 0L
        var full = false
        // Bounded polling. No acknowledgements or mutations while reading.
        repeat(5) {
            val page = http.request(config, "/api/messages/$id/responses?after=$after&limit=100")
                .jsonObject().getJSONArray("messages")
            full = page.length() == 100
            for (i in 0 until page.length()) {
                val m = page.getJSONObject(i)
                val seq = m.getLong("sequence")
                require(seq > after)
                after = seq
                val kind = m.getString("kind")
                if (kind in setOf("progress", "reply", "cancel")) {
                    updates.add(UltronUpdate(seq, kind, m.optString("text").take(16000)))
                }
            }
            if (!full) return UltronRequestStatus(root.getString("delivery_status"),
                root.getString("reply_status"), updates, false)
        }
        return UltronRequestStatus(root.getString("delivery_status"), root.getString("reply_status"), updates, full)
    }
}
