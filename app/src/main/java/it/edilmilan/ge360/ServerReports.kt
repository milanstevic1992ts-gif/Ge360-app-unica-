package it.edilmilan.ge360

import android.content.Context
import it.edilmilan.ge360.core.bridge.BridgeHttpException
import it.edilmilan.ge360.core.bridge.BridgeService
import it.edilmilan.ge360.core.bridge.BridgeServiceConfig
import it.edilmilan.ge360.core.bridge.JsonHttpClient
import it.edilmilan.ge360.core.bridge.SecureBridgeSettings
import org.json.JSONObject

/**
 * Riepiloghi calcolati dal server, con l'ultima copia sul telefono: in cantiere
 * senza rete la pagina si apre lo stesso e dice di quando sono i numeri.
 * La copia e' ricostruibile, quindi non entra nel backup. Mai sul thread principale.
 */
internal object ServerReports {
    /** [offline]: non e' arrivata una risposta nuova, si vede la copia di [at]. */
    data class Loaded(val json: JSONObject, val at: Long, val offline: Boolean)

    fun read(context: Context, path: String): Loaded {
        val prefs = context.getSharedPreferences("ge360_server_reports", Context.MODE_PRIVATE)
        val fresh = runCatching { call { JsonHttpClient().request(config(context), path).jsonObject() } }
        fresh.getOrNull()?.let { json ->
            val now = System.currentTimeMillis()
            prefs.edit().putString(path, json.toString()).putLong("$path#at", now).apply()
            return Loaded(json, now, false)
        }
        val saved = prefs.getString(path, null)?.let { raw -> runCatching { JSONObject(raw) }.getOrNull() }
            ?: throw requireNotNull(fresh.exceptionOrNull())
        return Loaded(saved, prefs.getLong("$path#at", 0L), true)
    }

    /** L'ultima copia sul telefono, senza chiamare il server. */
    fun saved(context: Context, path: String): JSONObject? = context.getSharedPreferences("ge360_server_reports", Context.MODE_PRIVATE)
        .getString(path, null)?.let { raw -> runCatching { JSONObject(raw) }.getOrNull() }

    /** Le modifiche vanno solo al server: senza conferma non si finge di averle salvate. */
    fun put(context: Context, path: String, body: JSONObject) {
        call { JsonHttpClient().request(config(context), path, "PUT", body) }
    }

    private fun config(context: Context): BridgeServiceConfig = SecureBridgeSettings(context).get(BridgeService.JARVIS)
        .also { check(it.configured) { "Collega prima il server di JARVIS nelle impostazioni" } }

    private fun <T> call(work: () -> T): T = try {
        work()
    } catch (error: BridgeHttpException) {
        throw IllegalStateException(when (error.code) {
            401, 403 -> "Il server non riconosce il telefono: controlla il collegamento"
            404 -> "Il server va aggiornato: questa funzione non c'è ancora"
            else -> "Il server ha risposto con un errore. Riprova"
        }, error)
    } catch (error: java.io.IOException) {
        throw IllegalStateException("Server non raggiungibile", error)
    }
}
