package it.edilmilan.ge360.spese

import android.content.Context
import it.edilmilan.ge360.core.bridge.BridgeHttpException
import it.edilmilan.ge360.core.bridge.BridgeService
import it.edilmilan.ge360.core.bridge.BridgeServiceConfig
import it.edilmilan.ge360.core.bridge.JsonHttpClient
import it.edilmilan.ge360.core.bridge.SecureBridgeSettings
import it.edilmilan.ge360.core.common.ui.GeLog
import org.json.JSONObject
import java.io.IOException
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.concurrent.thread

data class FireflySyncResult(
    val ok: Boolean,
    val message: String,
    val fireflyId: String = "",
    /** True quando non si sa se la transazione e' stata creata. */
    val uncertain: Boolean = false,
    /** True quando nulla e' partito: il movimento aspetta, senza errori. */
    val deferred: Boolean = false
)

data class FireflyBatchResult(
    val synced: Int,
    val failed: Int,
    /** Movimenti saltati perche' il loro esito precedente e' ignoto. */
    val skippedUncertain: Int = 0,
    /** Motivo per cui non e' partito nulla; vuoto se l'invio e' stato tentato. */
    val unavailable: String = ""
) {
    val message: String
        get() = if (unavailable.isNotBlank()) unavailable else buildString {
            append("Firefly: $synced sincronizzati")
            if (failed > 0) append(" · $failed errori")
            if (skippedUncertain > 0) append(" · $skippedUncertain da verificare")
        }
}

/**
 * Invio dei movimenti a Firefly III attraverso il bridge GE360.
 *
 * ## Il doppione che questo codice evita
 *
 * La creazione di una transazione e' una POST. Se la POST arriva al server ma
 * la risposta si perde — timeout di 10 secondi, Tailscale che cade, app uccisa
 * dal sistema — il movimento resta senza `fireflyId`. Prima veniva segnato come
 * errore e la sincronizzazione successiva rifaceva la POST: due transazioni
 * identiche su Firefly, e un saldo sbagliato.
 *
 * Due difese, indipendenti:
 *
 * 1. **Chiave di idempotenza.** Ogni creazione porta `Idempotency-Key` derivata
 *    dal `ge360Id` del movimento, quindi stabile tra i tentativi. Un server che
 *    la rispetta restituisce la transazione gia' creata invece di crearne
 *    un'altra. Il contratto lato server e' in `docs/FIREFLY_SYNC.md`.
 * 2. **Esito ignoto distinto dall'errore.** Se non si sa se la richiesta e'
 *    arrivata, il movimento diventa [FireflySyncStatus.UNCERTAIN] e il
 *    ritentativo automatico lo salta. Questa difesa funziona anche se il server
 *    ignora la chiave, ed e' quella che protegge oggi.
 */
object FireflyFinanceSync {
    private const val PREFS = "ge360_firefly"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_DELETES = "deletes"
    private const val MAX_DELETE_ATTEMPTS = 10
    private const val OPENING_LIMIT = 30
    private const val STATUS_TIMEOUT_MS = 6_000

    /** One movement at a time: two parallel sends of the same one would create two transactions. */
    private val lock = Any()

    /**
     * Nothing was sent, so the movement simply waits. Firefly switched off on the server, or the
     * phone without Tailscale, must never lock a movement as "uncertain".
     */
    private class FireflyUnavailable(message: String) : Exception(message)

    /** Last known answer of the server: when Firefly is off the screens do not mention it. */
    fun enabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, false)

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun syncAsync(context: Context, record: FinanceRecord, callback: ((FireflySyncResult) -> Unit)? = null) {
        val app = context.applicationContext
        thread(name = "ge360-firefly-${record.ge360Id.take(8)}", isDaemon = true) {
            val result = FinanceStore(app).use { store ->
                try {
                    val config = reachable(app)
                    sendOne(store, config, record.ge360Id, includeUncertain = false)
                } catch (error: FireflyUnavailable) {
                    FireflySyncResult(false, error.message.orEmpty(), deferred = true)
                }
            }
            callback?.invoke(result)
        }
    }

    /**
     * Ritenta i movimenti non sincronizzati.
     *
     * Quelli con esito ignoto vengono saltati: per quelli serve guardare
     * Firefly e decidere, non ritentare alla cieca. Con [includeUncertain] si
     * forza il ritentativo, da usare solo dopo aver verificato che la
     * transazione non c'e' (o quando il server rispetta la chiave di
     * idempotenza).
     */
    fun syncPendingAsync(
        context: Context,
        records: List<FinanceRecord>,
        includeUncertain: Boolean = false,
        callback: ((FireflyBatchResult) -> Unit)? = null
    ) {
        val app = context.applicationContext
        val notSynced = records.filter { it.fireflyStatus != FireflySyncStatus.SYNCED }
        val uncertain = notSynced.filter {
            it.fireflyStatus == FireflySyncStatus.UNCERTAIN && it.fireflyId.isBlank()
        }
        val pending = if (includeUncertain) notSynced else notSynced - uncertain.toSet()

        thread(name = "ge360-firefly-retry", isDaemon = true) {
            var synced = 0
            var failed = 0
            var unavailable = ""
            FinanceStore(app).use { store ->
                try {
                    val config = reachable(app)
                    flushDeletes(app, config)
                    for (record in pending) {
                        val result = sendOne(store, config, record.ge360Id, includeUncertain)
                        if (result.ok) synced++ else failed++
                        // The connection broke: sending the others would only make them uncertain too.
                        if (result.uncertain) break
                    }
                } catch (error: FireflyUnavailable) {
                    unavailable = error.message.orEmpty()
                }
            }
            callback?.invoke(FireflyBatchResult(synced, failed, if (includeUncertain) 0 else uncertain.size, unavailable))
        }
    }

    /** Quiet attempt when Spese opens: payments recorded in other sections reach Firefly too. */
    fun syncOpening(context: Context, callback: (FireflyBatchResult) -> Unit) {
        val app = context.applicationContext
        if (!enabled(app)) {
            // Firefly may have been switched on after the last check: only ask, send from the next time.
            thread(name = "ge360-firefly-status", isDaemon = true) { runCatching { reachable(app) } }
            return
        }
        thread(name = "ge360-firefly-opening", isDaemon = true) {
            val waiting = runCatching { FinanceStore(app).use { it.all() } }.getOrDefault(emptyList())
                .filter { it.fireflyStatus == FireflySyncStatus.PENDING || it.fireflyStatus == FireflySyncStatus.ERROR }
                .take(OPENING_LIMIT)
            if (waiting.isNotEmpty() || pendingDeletes(app).length() > 0) syncPendingAsync(app, waiting, callback = callback)
        }
    }

    /** A movement deleted here must not stay in the Firefly balance. Kept in a queue until it is confirmed. */
    fun deleteAsync(context: Context, fireflyId: String) {
        if (fireflyId.isBlank()) return
        val app = context.applicationContext
        synchronized(lock) { saveDeletes(app, pendingDeletes(app).put(fireflyId.trim(), 0)) }
        thread(name = "ge360-firefly-delete", isDaemon = true) {
            runCatching { flushDeletes(app, reachable(app)) }
        }
    }

    private fun pendingDeletes(context: Context): JSONObject =
        runCatching { JSONObject(prefs(context).getString(KEY_DELETES, "{}").orEmpty()) }.getOrDefault(JSONObject())

    private fun saveDeletes(context: Context, value: JSONObject) {
        prefs(context).edit().putString(KEY_DELETES, value.toString()).commit()
    }

    private fun flushDeletes(context: Context, config: BridgeServiceConfig) = synchronized(lock) {
        val queue = pendingDeletes(context)
        for (id in queue.keys().asSequence().toList()) {
            try {
                JsonHttpClient().request(config, "/api/v1/integrations/firefly/transactions/$id", method = "DELETE")
                queue.remove(id)
            } catch (error: BridgeHttpException) {
                // The server answers the same way when it was already removed by hand: do not insist forever.
                val attempts = queue.optInt(id) + 1
                if (attempts >= MAX_DELETE_ATTEMPTS) queue.remove(id) else queue.put(id, attempts)
            } catch (_: IOException) {
                break
            }
        }
        saveDeletes(context, queue)
    }

    /** Asks the server before sending anything: a failure here proves that nothing was created. */
    private fun reachable(context: Context): BridgeServiceConfig {
        val config = SecureBridgeSettings(context).get(BridgeService.JARVIS)
        if (!config.configured) {
            prefs(context).edit().putBoolean(KEY_ENABLED, false).apply()
            throw FireflyUnavailable("Server GE360 non configurato")
        }
        val status = try {
            JsonHttpClient().request(config, "/api/v1/integrations/firefly/status", timeoutMs = STATUS_TIMEOUT_MS).jsonObject()
        } catch (_: Exception) {
            throw FireflyUnavailable("Server non raggiungibile: i movimenti restano in attesa")
        }
        val configured = status.optBoolean("configured")
        prefs(context).edit().putBoolean(KEY_ENABLED, configured).apply()
        if (!configured) throw FireflyUnavailable("Firefly non è attivo sul server")
        if (!status.optBoolean("reachable")) throw FireflyUnavailable("Firefly non risponde: i movimenti restano in attesa")
        return config
    }

    private fun sendOne(store: FinanceStore, config: BridgeServiceConfig, uuid: String,
                        includeUncertain: Boolean): FireflySyncResult = synchronized(lock) {
        // Read again inside the lock: it may have been corrected, deleted or already sent.
        val record = store.getByGe360Id(uuid) ?: return@synchronized FireflySyncResult(true, "Movimento non più presente")
        if (record.fireflyStatus == FireflySyncStatus.SYNCED)
            return@synchronized FireflySyncResult(true, "Sincronizzato con Firefly", record.fireflyId)
        if (record.fireflyStatus == FireflySyncStatus.UNCERTAIN && record.fireflyId.isBlank() && !includeUncertain)
            return@synchronized FireflySyncResult(false, "Da verificare su Firefly", uncertain = true)
        try {
            val fireflyId = syncNow(config, record)
            store.markFireflySynced(record.ge360Id, fireflyId, record.updatedAt)
            FireflySyncResult(true, "Sincronizzato con Firefly", fireflyId)
        } catch (error: Exception) {
            recordFailure(store, record, error)
        }
    }

    /**
     * Decide se il fallimento e' definitivo o di esito ignoto, e lo registra.
     *
     * La distinzione la fornisce il livello HTTP: un 4xx significa che la
     * richiesta e' stata rifiutata senza produrre nulla, mentre un 5xx o
     * l'assenza di risposta lasciano aperta la possibilita' che la transazione
     * esista.
     */
    private fun recordFailure(
        store: FinanceStore,
        record: FinanceRecord,
        error: Throwable
    ): FireflySyncResult {
        val detail = error.message?.take(500) ?: "Errore sincronizzazione Firefly"
        val outcomeUnknown = isOutcomeUnknown(
            creating = record.fireflyId.isBlank(),
            error = error
        )

        return if (outcomeUnknown) {
            val message = "Esito non confermato · verifica su Firefly prima di riprovare ($detail)"
            store.markFireflyUncertain(record.ge360Id, message)
            GeLog.e(
                "Firefly",
                "esito ignoto per il movimento ${record.ge360Id.take(8)} di ${record.amount} €",
                error
            )
            FireflySyncResult(false, message, uncertain = true)
        } else {
            store.markFireflyError(record.ge360Id, detail)
            GeLog.w(
                "Firefly",
                "invio rifiutato per il movimento ${record.ge360Id.take(8)}",
                error
            )
            FireflySyncResult(false, detail)
        }
    }

    /**
     * Se dopo questo fallimento la transazione possa esistere o no.
     *
     * Funzione pura e separata perche' e' la regola che evita i doppioni, ed e'
     * l'unica parte di questo file che si puo' (e si deve) coprire con un test.
     *
     * - [creating] false: e' un aggiornamento su una transazione che esiste
     *   gia'. Ripeterlo non crea nulla, quindi l'esito non e' mai "ignoto".
     * - Only known validation/auth/not-found codes are treated as rejection.
     * - Redirect, conflict, timeout and other HTTP errors: the outcome may be unknown.
     * - altra [IOException]: nessuna risposta, non si sa se sia arrivata.
     * - Local configuration/validation errors are not sent. Malformed success
     *   responses are surfaced as IOException and require reconciliation.
     */
    internal fun isOutcomeUnknown(creating: Boolean, error: Throwable): Boolean {
        if (!creating) return false
        return when (error) {
            is BridgeHttpException -> error.code !in setOf(400,401,403,404,422)
            is IOException -> true
            else -> false
        }
    }

    private fun syncNow(config: BridgeServiceConfig, record: FinanceRecord): String {
        val body = JSONObject()
            .put("kind", if (record.type == FinanceType.INCOME) "income" else "expense")
            .put("amount_cents", amountCents(record.amount))
            .put("occurred_at", record.date)
            .put("description", ExpenseOverview.readableNote(record.note).lines().first().ifBlank { record.category })
            .put("source_record_id", record.ge360Id)
            .put("category", record.category)
            .put("jobsite", jobsiteLabel(record))
            .put("notes", record.note)
            .put("scope", if (record.scope == FinanceScope.PRIVATE) "private" else "business")
            .put("currency_code", "EUR")

        val creating = record.fireflyId.isBlank()
        val path = if (creating) {
            "/api/v1/integrations/firefly/transactions"
        } else {
            "/api/v1/integrations/firefly/transactions/${record.fireflyId}"
        }

        // La chiave e' derivata dal movimento, non dal tentativo: due invii
        // dello stesso movimento portano la stessa chiave.
        val headers = if (creating) {
            mapOf("Idempotency-Key" to idempotencyKey(record))
        } else {
            emptyMap()
        }

        val response = JsonHttpClient()
            .request(
                config = config,
                path = path,
                method = if (creating) "POST" else "PUT",
                body = body,
                extraHeaders = headers
            )
        val parsed = try { response.jsonObject() } catch (_: Exception) {
            throw IOException("Risposta Firefly non verificabile")
        }
        val fireflyId = parsed.optString("fireflyTransactionId", record.fireflyId).trim()
        if (fireflyId.isBlank()) throw IOException("Firefly non ha confermato l'ID della transazione")
        return fireflyId
    }

    /**
     * Chiave di idempotenza del movimento.
     *
     * Solo caratteri ammessi negli header: il `ge360Id` e' un UUID, ma la
     * ripulitura evita che un dato importato da un backup con un id strano
     * faccia rifiutare l'header dal client HTTP.
     */
    internal fun idempotencyKey(record: FinanceRecord): String =
        "ge360-finance-" + record.ge360Id.trim().replace(Regex("[^A-Za-z0-9-]"), "")

    internal fun amountCents(amount: Double): Long =
        BigDecimal.valueOf(amount)
            .movePointRight(2)
            .setScale(0, RoundingMode.HALF_UP)
            .longValueExact()

    private fun jobsiteLabel(record: FinanceRecord): String =
        listOf(record.jobsiteCode.trim(), record.jobsiteTitle.trim())
            .filter { it.isNotBlank() }
            .joinToString(" · ")
}
