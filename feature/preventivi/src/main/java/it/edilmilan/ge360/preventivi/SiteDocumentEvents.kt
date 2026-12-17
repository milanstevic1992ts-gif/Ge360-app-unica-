package it.edilmilan.ge360.preventivi

import org.json.JSONArray
import org.json.JSONObject

/** Riga di materiale letta da un DDT o da un FIR. */
data class DocumentLine(val product: String, val quantity: Double, val unit: String) {
    fun valid(): Boolean = product.isNotBlank() && unit.isNotBlank() && quantity.isFinite() && quantity >= 0.0

    fun toJson(): JSONObject = JSONObject()
        .put("product", product)
        .put("quantity", quantity)
        .put("unit", unit)

    companion object {
        fun fromJson(o: JSONObject) = DocumentLine(
            product = o.getString("product"),
            quantity = o.getDouble("quantity"),
            unit = o.getString("unit")
        )
    }
}

/**
 * Dati estratti da un documento del cantiere (DDT o FIR). Non contiene le immagini:
 * il file resta nell'archivio, identificato dall'impronta SHA-256, e il server riceve solo i campi.
 */
data class SiteDocumentEvent(
    val id: String,
    val jobsiteId: String,
    val type: String,
    val documentNumber: String,
    val issuedOn: String,
    val supplierOrProducer: String,
    val cerCode: String = "",
    val lines: List<DocumentLine>,
    val fingerprint: String,
    val recordedAt: Long
) {
    fun valid(): Boolean = id.isNotBlank() && jobsiteId.isNotBlank() &&
        type in TYPES && documentNumber.isNotBlank() &&
        ISO_DATE.matches(issuedOn) && FINGERPRINT.matches(fingerprint) &&
        lines.all { it.valid() }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("jobsiteId", jobsiteId)
        .put("type", type)
        .put("documentNumber", documentNumber)
        .put("issuedOn", issuedOn)
        .put("supplierOrProducer", supplierOrProducer)
        .put("cerCode", cerCode)
        .put("lines", JSONArray(lines.map { it.toJson() }))
        .put("fingerprint", fingerprint)
        .put("recordedAt", recordedAt)

    companion object {
        const val TYPE_DDT = "DDT"
        const val TYPE_FIR = "FIR"
        private val TYPES = setOf(TYPE_DDT, TYPE_FIR)
        private val ISO_DATE = Regex("\\d{4}-\\d{2}-\\d{2}")
        private val FINGERPRINT = Regex("[0-9a-f]{64}")

        fun fromJson(o: JSONObject): SiteDocumentEvent {
            val array = o.getJSONArray("lines")
            return SiteDocumentEvent(
                id = o.getString("id"),
                jobsiteId = o.getString("jobsiteId"),
                type = o.getString("type"),
                documentNumber = o.getString("documentNumber"),
                issuedOn = o.getString("issuedOn"),
                supplierOrProducer = o.getString("supplierOrProducer"),
                cerCode = o.optString("cerCode"),
                lines = (0 until array.length()).map { DocumentLine.fromJson(array.getJSONObject(it)) },
                fingerprint = o.getString("fingerprint"),
                recordedAt = o.getLong("recordedAt")
            )
        }

        fun listToJson(events: List<SiteDocumentEvent>): String =
            JSONArray(events.map { it.toJson() }).toString()

        /** Le righe non leggibili vengono scartate, senza bloccare le altre. */
        fun listFromJson(json: String): List<SiteDocumentEvent> = runCatching {
            val array = JSONArray(json)
            (0 until array.length()).mapNotNull { index ->
                runCatching { fromJson(array.getJSONObject(index)) }.getOrNull()
            }
        }.getOrDefault(emptyList())
    }
}
