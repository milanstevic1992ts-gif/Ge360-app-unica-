package it.edilmilan.ge360.preventivi

/** The PDF document uses the same saved commercial amounts and customer-only text. */
internal data class EstimatePdfContent(val heading: String, val body: String, val filename: String, val draft: Boolean)

internal object EstimatePdfPolicy {
    const val MAX_CHARS = 150_000
    fun content(record: EstimateRecord, unsaved: Boolean): EstimatePdfContent {
        require(record.subtotal.isFinite() && record.finalTotal.isFinite() &&
            record.items.all { it.unitPrice.isFinite() && it.quantity.isFinite() && it.total.isFinite() }) {
            "Importi non validi: verifica il preventivo"
        }
        val pending = SimpleEstimatePricing.pendingItems(record).isNotEmpty()
        val draft = unsaved || pending || record.status in setOf(EstimateStatuses.DRAFT, EstimateStatuses.REVIEW)
        val heading = when {
            unsaved -> "BOZZA NON SALVATA — NON INVIARE"
            pending -> "BOZZA — PREZZI DA DEFINIRE"
            draft -> "BOZZA — DA VERIFICARE"
            else -> "PREVENTIVO"
        }
        val body = "Tipo documento: ${record.documentType}\n" + EstimateDocumentFormatter.customerSummary(record) +
            "\n\n" + EstimatePaymentPlan.summary(record)
        require(body.length <= MAX_CHARS) { "Preventivo troppo lungo per il PDF Express" }
        val safeNumber = record.number.replace(Regex("[^A-Za-z0-9_-]"), "_").take(64).ifBlank { "bozza" }
        return EstimatePdfContent(heading, body, "Preventivo-$safeNumber.pdf", draft)
    }
}
