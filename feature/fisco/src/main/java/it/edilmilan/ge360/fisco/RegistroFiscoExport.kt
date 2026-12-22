package it.edilmilan.ge360.fisco

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.UUID

/** Contratto C01 `ge360.fisco.registro.v1`. Solo dati, nessun accesso ad archivi o rete. */
internal object RegistroFiscoExport {
    const val SCHEMA = "ge360.fisco.registro.v1"

    data class Fattura(val id: String, val revisione: Long, val vendita: Boolean, val numero: String,
                       val data: String, val totale: Long, val confermata: Boolean, val aggiornata: Long)
    data class Quota(val id: String, val fattura: String, val documento: String, val revisione: Long,
                     val cantiere: String?, val importo: Long?, val spesa: String?)

    /** Cambia solo se cambia un dato inviato: l'esportazione ripetuta resta identica. */
    fun impronta(f: Fattura, quote: List<Quota>): String {
        val testo = JSONArray().put(f.vendita).put(f.numero).put(f.data).put(f.totale).put(f.confermata)
        quote.sortedBy { it.id }.forEach { q ->
            testo.put(JSONArray().put(q.id).put(q.documento).put(q.revisione)
                .put(q.cantiere.orEmpty()).put(q.importo ?: "").put(q.spesa.orEmpty()))
        }
        return MessageDigest.getInstance("SHA-256").digest(testo.toString().toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    fun json(fatture: List<Fattura>, quote: List<Quota>): JSONObject {
        val righe = JSONArray()
        fatture.sortedBy { it.id }.forEach { f ->
            righe.put(JSONObject().put("id", uuid(f.id)).put("revision", f.revisione)
                .put("direction", if (f.vendita) "issued" else "received")
                .put("number", f.numero).put("date", f.data).put("currency", "EUR")
                .put("totalCents", f.totale)
                .put("status", if (f.confermata) "confirmed" else "suspended")
                .put("updatedAt", f.aggiornata))
        }
        val parti = JSONArray()
        quote.sortedBy { it.id }.forEach { q ->
            // null esplicito: put(chiave, null) toglierebbe il campo.
            parti.put(JSONObject().put("id", uuid(q.id)).put("invoiceId", uuid(q.fattura))
                .put("scannerDocumentId", uuid(q.documento)).put("documentRevision", q.revisione)
                .put("jobsiteId", q.cantiere?.let(::uuid) ?: JSONObject.NULL)
                .put("amountCents", q.importo ?: JSONObject.NULL)
                .put("expenseId", q.spesa?.let(::uuid) ?: JSONObject.NULL))
        }
        return JSONObject().put("schema", SCHEMA).put("invoices", righe).put("allocations", parti)
    }

    private fun uuid(v: String): String {
        require(runCatching { UUID.fromString(v).toString() == v }.getOrDefault(false)) {
            "Identificativo non valido nel registro fatture"
        }
        return v
    }
}
