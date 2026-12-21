package it.edilmilan.ge360

import android.content.Context
import it.edilmilan.ge360.core.bridge.BridgeService
import it.edilmilan.ge360.core.bridge.JsonHttpClient
import it.edilmilan.ge360.core.bridge.SecureBridgeSettings
import it.edilmilan.ge360.core.common.FollowUpStrategy
import org.json.JSONArray
import org.json.JSONObject
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Passo 2 — riscrittura del messaggio di sollecito con Qwen, tramite il gateway
 * IA di casa (API compatibile OpenAI: POST /v1/chat/completions).
 *
 * Al modello arrivano solo i fatti utili: nome, lavoro, importo, giorni
 * dall'invio, profilo e mossa scelta dalle regole. Mai telefono, indirizzo o
 * note libere. La risposta passa da [FollowUpStrategy.acceptAi]: se cita
 * importi non presenti nei dati, o e' vuota o troppo lunga, si usa il modello fisso.
 */
internal object FollowUpAi {
    private const val PREFS = "ge360_gateway_ai"
    private const val KEY_MODEL = "model"
    const val DEFAULT_MODEL = "qwen"

    fun configured(context: Context): Boolean =
        runCatching { SecureBridgeSettings(context).get(BridgeService.GATEWAY).configured }.getOrDefault(false)

    fun model(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_MODEL, DEFAULT_MODEL).orEmpty().ifBlank { DEFAULT_MODEL }

    /** Salva indirizzo, token (cifrato da SecureBridgeSettings) e nome del modello. */
    fun save(context: Context, url: String, token: String, model: String) {
        SecureBridgeSettings(context).save(BridgeService.GATEWAY, url, token, false)
        check(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_MODEL, model.trim().ifBlank { DEFAULT_MODEL }).commit())
    }

    fun prompt(facts: FollowUpStrategy.Facts, plan: FollowUpStrategy.Plan): JSONArray {
        val date = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ITALIAN)
        val system = """
            Sei l'assistente di Milan, titolare di una piccola impresa edile a Trieste (Edil Milan Stevic).
            Scrivi UN messaggio WhatsApp in italiano per ricontattare un cliente privato dopo l'invio di un preventivo.
            Regole: tono umano e cortese, frasi brevi, massimo 600 caratteri, dai del lei.
            Non inventare prezzi, sconti, date o promesse: usa solo i fatti forniti. Niente urgenze finte, niente pressioni.
            Chiudi con la firma indicata. Rispondi SOLO con il testo del messaggio, senza virgolette e senza spiegazioni.
        """.trimIndent()
        val user = buildString {
            appendLine("Cliente: ${facts.firstName.ifBlank { facts.fullName }}")
            appendLine("Lavoro: ${facts.estimateTitle.ifBlank { "lavori di ristrutturazione" }}")
            appendLine("Totale preventivo: ${FollowUpStrategy.euro(facts.total)}")
            appendLine("Inviato il: ${facts.sentOn.format(date)}")
            appendLine("Passo: ${plan.step.label}")
            appendLine("Profilo: ${facts.profile.summary().ifBlank { "non compilato" }}")
            appendLine("Budget detto dal cliente: ${facts.profile.budget.label}")
            facts.cheaperVariant?.let { appendLine("Variante più economica già pronta: «${it.first}», ${FollowUpStrategy.euro(it.second)} in meno") }
                ?: appendLine("Nessuna variante più economica pronta: non proporre sconti.")
            facts.possibleStart?.let { appendLine("Si può iniziare da: ${it.format(date)}") }
            appendLine("Strategia scelta: ${plan.why}")
            appendLine("Messaggio di partenza da migliorare (stesso contenuto, più naturale):")
            appendLine(plan.message)
            append("Firma: ").append(if (plan.message.contains("Cordiali saluti")) "Cordiali saluti, Milan – Edil Milan Stevic" else "Milan")
        }
        return JSONArray()
            .put(JSONObject().put("role", "system").put("content", system))
            .put(JSONObject().put("role", "user").put("content", user))
    }

    /** Testo di Qwen gia' verificato, oppure errore (chi chiama torna al modello fisso). */
    fun rewrite(context: Context, facts: FollowUpStrategy.Facts, plan: FollowUpStrategy.Plan): String {
        val config = SecureBridgeSettings(context).get(BridgeService.GATEWAY)
        require(config.configured) { "Gateway IA non collegato" }
        val body = JSONObject()
            .put("model", model(context))
            .put("messages", prompt(facts, plan))
            .put("temperature", 0.4)
            .put("max_tokens", 400)
            .put("stream", false)
        val response = JsonHttpClient().request(config, "/v1/chat/completions", "POST", body, timeoutMs = 45_000).jsonObject()
        val text = response.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content").orEmpty()
            .trim().trim('"', '«', '»').trim()
        require(FollowUpStrategy.acceptAi(text, plan)) { "Testo IA non conforme: uso il modello fisso" }
        return text
    }
}
