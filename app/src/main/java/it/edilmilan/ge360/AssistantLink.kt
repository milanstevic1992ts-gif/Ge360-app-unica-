package it.edilmilan.ge360

import android.content.Context
import it.edilmilan.ge360.core.bridge.BridgeHttpException
import it.edilmilan.ge360.core.bridge.BridgeService
import it.edilmilan.ge360.core.bridge.BridgeServiceConfig
import it.edilmilan.ge360.core.bridge.JsonHttpClient
import it.edilmilan.ge360.core.bridge.SecureBridgeSettings
import org.json.JSONArray
import org.json.JSONObject

/** ULTRON, attraverso il server: gli si parla, arrivano le sue risposte e i suoi ordini per le liste. Mai sul thread principale. */
internal object AssistantLink {
    data class Said(val id: String, val text: String)
    data class Order(val id: String, val text: String)

    private const val PREFS = "ge360_assistant"
    private const val SEEN = "seen"
    private const val DONE = "orders"
    private const val TIMEOUT_MS = 30_000

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun config(context: Context): BridgeServiceConfig = SecureBridgeSettings(context).get(BridgeService.JARVIS)

    /** Falso quando l'assistente non è acceso sul server: allora risponde Jarvis come prima. */
    fun send(context: Context, id: String, text: String): Boolean {
        val server = config(context)
        if (!server.configured) return false
        val http = JsonHttpClient()
        val on = try { http.request(server, "/api/v1/assistant").jsonObject().optBoolean("enabled") } catch (error: BridgeHttpException) { if (error.code == 404) false else throw error }
        if (!on) return false
        http.request(server, "/api/v1/assistant/messages", "POST", JSONObject().put("id", id).put("text", text.take(2000)), timeoutMs = TIMEOUT_MS)
        return true
    }

    /** Risposte non ancora mostrate; gli ordini arrivati sono già eseguiti e tornano come frase da mostrare. */
    @Synchronized fun news(context: Context): List<Said> {
        val root = JsonHttpClient().request(config(context), "/api/v1/assistant/messages", timeoutMs = TIMEOUT_MS).jsonObject()
        val replies = said(root.optJSONArray("replies"))
        val seen = prefs(context).getStringSet(SEEN, emptySet()).orEmpty()
        val orders = carryOut(context, root.optJSONArray("orders"))
        prefs(context).edit().putStringSet(SEEN, replies.map { it.id }.toSet()).apply()
        return orders + replies.filter { it.id !in seen }
    }

    /** Dalla sincronizzazione normale, senza disturbare ULTRON. */
    @Synchronized fun orders(context: Context): List<Said> =
        carryOut(context, JsonHttpClient().request(config(context), "/api/v1/assistant/orders", followRedirects = false).jsonObject().optJSONArray("orders"))

    internal fun said(rows: JSONArray?): List<Said> = (0 until (rows?.length() ?: 0)).mapNotNull { i ->
        rows?.optJSONObject(i)?.let { Said(it.optString("id"), it.optString("text").trim()) }?.takeIf { it.id.isNotBlank() && it.text.isNotBlank() }
    }

    /** Un ordine si esegue una volta: se l'esito non arriva al server, la volta dopo si rimanda solo l'esito. */
    private fun carryOut(context: Context, rows: JSONArray?): List<Said> {
        val waiting = said(rows).map { Order(it.id, it.text) }
        val outcomes = runCatching { JSONObject(prefs(context).getString(DONE, "{}").orEmpty()) }.getOrDefault(JSONObject())
        val shown = mutableListOf<Said>()
        waiting.forEach { order ->
            if (!outcomes.has(order.id)) {
                val (done, note) = runCatching { Secretary.fromAssistant(context, order.text) }.getOrElse { false to "Non eseguito: ${it.message ?: "errore"}" }
                outcomes.put(order.id, JSONObject().put("done", done).put("note", note.take(300)))
                check(prefs(context).edit().putString(DONE, outcomes.toString()).commit()) { "Esito non salvato" }
                if (done) shown += Said(order.id, "ULTRON ha scritto in lista. $note")
            }
            runCatching { JsonHttpClient().request(config(context), "/api/v1/assistant/orders/${order.id}", "POST", outcomes.getJSONObject(order.id)) }
        }
        // Quelli che il server non rimanda più sono chiusi.
        outcomes.keys().asSequence().toList().filter { id -> waiting.none { it.id == id } }.forEach { outcomes.remove(it) }
        prefs(context).edit().putString(DONE, outcomes.toString()).apply()
        return shown
    }
}
