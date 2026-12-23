package it.edilmilan.ge360.home

import android.content.Context
import it.edilmilan.ge360.core.bridge.BridgeService
import it.edilmilan.ge360.core.bridge.JsonHttpClient
import it.edilmilan.ge360.core.bridge.SecureBridgeSettings
import it.edilmilan.ge360.preventivi.WorkConsumptionStore
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Un consiglio preparato dalle IA sul server: "domani porta la staggia", "il DDT 245 manca",
 * "la posa in via Cantu consuma piu' collante del previsto". L'app lo mostra e rimanda
 * al server la risposta (fatto o ignorato), cosi' le IA imparano: e' il canale a due vie.
 */
data class AgentInsight(
    val id: String,
    val kind: String,
    val title: String,
    val detail: String,
    val jobsiteId: String,
    /** 1 = urgente, 2 = oggi, 3 = da sapere. */
    val priority: Int,
    val createdAt: Long,
    val expiresAt: Long
) {
    fun valid(): Boolean = id.isNotBlank() && title.isNotBlank() && priority in 1..3 && createdAt > 0

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("kind", kind).put("title", title).put("detail", detail)
        .put("jobsiteId", jobsiteId).put("priority", priority)
        .put("createdAt", createdAt).put("expiresAt", expiresAt)

    companion object {
        fun fromJson(o: JSONObject) = AgentInsight(
            id = o.getString("id"),
            kind = o.optString("kind", "info"),
            title = o.getString("title").take(140),
            detail = o.optString("detail").take(600),
            jobsiteId = o.optString("jobsiteId"),
            priority = o.optInt("priority", 3),
            createdAt = o.getLong("createdAt"),
            expiresAt = o.optLong("expiresAt", 0L)
        )

        /** Voci non leggibili o non valide vengono scartate, senza bloccare le altre. */
        fun listFromJson(json: String): List<AgentInsight> = runCatching {
            val array = JSONArray(json)
            (0 until array.length()).mapNotNull { i ->
                runCatching { fromJson(array.getJSONObject(i)) }.getOrNull()?.takeIf { it.valid() }
            }
        }.getOrDefault(emptyList())

        fun listToJson(rows: List<AgentInsight>): String = JSONArray(rows.map { it.toJson() }).toString()

        /** Cosa mostrare oggi: non scaduti, non gia' gestiti, prima gli urgenti, al massimo [limit]. */
        fun forToday(rows: List<AgentInsight>, handled: Set<String>, now: Long, limit: Int = 5): List<AgentInsight> =
            rows.asSequence()
                .filter { it.valid() && it.id !in handled && (it.expiresAt == 0L || it.expiresAt > now) }
                .distinctBy { it.id }
                .sortedWith(compareBy<AgentInsight> { it.priority }.thenByDescending { it.createdAt })
                .take(limit)
                .toList()
    }
}

/** Risposta dell'utente a un consiglio: torna al server come dato di apprendimento. */
data class InsightFeedback(val insightId: String, val outcome: String, val at: Long) {
    fun toJson(): JSONObject = JSONObject().put("insightId", insightId).put("outcome", outcome).put("at", at)

    companion object {
        const val DONE = "done"
        const val DISMISSED = "dismissed"
        fun fromJson(o: JSONObject) = InsightFeedback(o.getString("insightId"), o.getString("outcome"), o.getLong("at"))
    }
}

/** Copia locale: la dashboard si apre subito anche senza rete. */
class AgentInsightCache(context: Context) {
    private val prefs = context.getSharedPreferences("ge360_agent_insights", Context.MODE_PRIVATE)

    fun insights(): List<AgentInsight> = AgentInsight.listFromJson(prefs.getString(KEY_INSIGHTS, "[]").orEmpty())
    fun handled(): Set<String> = prefs.getStringSet(KEY_HANDLED, emptySet()).orEmpty().toSet()
    fun lastSync(): Long = prefs.getLong(KEY_LAST_SYNC, 0L)
    fun lastError(): String = prefs.getString(KEY_ERROR, "").orEmpty()

    fun pendingFeedback(): List<InsightFeedback> = runCatching {
        val a = JSONArray(prefs.getString(KEY_FEEDBACK, "[]"))
        (0 until a.length()).mapNotNull { runCatching { InsightFeedback.fromJson(a.getJSONObject(it)) }.getOrNull() }
    }.getOrDefault(emptyList())

    @Synchronized
    fun answer(insightId: String, outcome: String, now: Long = System.currentTimeMillis()) {
        val feedback = pendingFeedback().filter { it.insightId != insightId } + InsightFeedback(insightId, outcome, now)
        prefs.edit()
            .putStringSet(KEY_HANDLED, handled() + insightId)
            .putString(KEY_FEEDBACK, JSONArray(feedback.map { it.toJson() }).toString())
            .apply()
    }

    /** Annulla un tocco sbagliato, finche' la risposta non e' partita verso il server. */
    @Synchronized
    fun undo(insightId: String) {
        prefs.edit()
            .putStringSet(KEY_HANDLED, handled() - insightId)
            .putString(KEY_FEEDBACK, JSONArray(pendingFeedback().filter { it.insightId != insightId }.map { it.toJson() }).toString())
            .apply()
    }

    @Synchronized
    fun storeSync(insights: List<AgentInsight>, sentFeedback: Set<String>, now: Long) {
        val keepHandled = handled().filter { id -> insights.any { it.id == id } || pendingFeedback().any { it.insightId == id } }.toSet()
        prefs.edit()
            .putString(KEY_INSIGHTS, AgentInsight.listToJson(insights))
            .putString(KEY_FEEDBACK, JSONArray(pendingFeedback().filter { it.insightId !in sentFeedback }.map { it.toJson() }).toString())
            .putStringSet(KEY_HANDLED, keepHandled)
            .putLong(KEY_LAST_SYNC, now)
            .putString(KEY_ERROR, "")
            .apply()
    }

    fun storeError(message: String) { prefs.edit().putString(KEY_ERROR, message.take(120)).apply() }

    private companion object {
        const val KEY_INSIGHTS = "insights"
        const val KEY_HANDLED = "handled"
        const val KEY_FEEDBACK = "feedback"
        const val KEY_LAST_SYNC = "last_sync"
        const val KEY_ERROR = "last_error"
    }
}

/**
 * Scambio con il server GE360 (lo stesso di Jarvis, via Tailscale):
 *  - POST /api/v1/field/events   consumi e risposte ai consigli -> {"accepted":[id...]}
 *  - GET  /api/v1/field/insights consigli preparati dalle IA      -> [{...}]
 * Senza rete non succede nulla di male: i dati restano in coda e la dashboard usa la copia locale.
 */
object FieldSync {
    data class Status(val pendingEvents: Int, val sentEvents: Int, val insights: Int, val error: String)

    fun run(context: Context, now: Long = System.currentTimeMillis()): Status {
        val cache = AgentInsightCache(context)
        val config = SecureBridgeSettings(context).get(BridgeService.JARVIS)
        val consumption = WorkConsumptionStore(context)
        try {
            if (!config.configured) return Status(consumption.pendingCount(), 0, cache.insights().size, "Server non configurato")
            val http = JsonHttpClient()
            val events = consumption.pending(200)
            val feedback = cache.pendingFeedback()
            var sent = 0
            if (events.isNotEmpty() || feedback.isNotEmpty()) {
                val body = JSONObject()
                    .put("schema", "ge360.field-events.v1")
                    .put("consumption", JSONArray(events.map { it.toJson() }))
                    .put("feedback", JSONArray(feedback.map { it.toJson() }))
                val reply = http.request(config, "/api/v1/field/events", "POST", body,
                    extraHeaders = mapOf("Idempotency-Key" to UUID.nameUUIDFromBytes(body.toString().toByteArray()).toString()))
                    .jsonObject()
                val accepted = reply.optJSONArray("accepted")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty().toSet()
                sent = consumption.markSynced(events.map { it.id }.filter { it in accepted })
                cache.storeSync(cache.insights(), feedback.map { it.insightId }.filter { it in accepted }.toSet(), now)
            }
            // Sempre l'elenco intero: un avviso risolto sul server sparisce anche dal telefono.
            val raw = http.request(config, "/api/v1/field/insights?since=0").jsonArray().toString()
            val merged = AgentInsight.listFromJson(raw).distinctBy { it.id }
                .filter { it.expiresAt == 0L || it.expiresAt > now }
            cache.storeSync(merged, emptySet(), now)
            return Status(consumption.pendingCount(), sent, merged.size, "")
        } catch (e: Exception) {
            val message = "Server non raggiungibile: dati in coda"
            cache.storeError(message)
            return Status(runCatching { consumption.pendingCount() }.getOrDefault(0), 0, cache.insights().size, message)
        } finally {
            consumption.close()
        }
    }
}
