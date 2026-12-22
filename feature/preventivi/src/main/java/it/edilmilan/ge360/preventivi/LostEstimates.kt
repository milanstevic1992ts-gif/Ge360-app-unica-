package it.edilmilan.ge360.preventivi

/** Un preventivo non andato in porto, con il motivo se lo si sa. */
data class LostEstimateRow(
    val ge360Id: String,
    val number: String,
    val clientId: String,
    val clientName: String,
    val title: String,
    val status: String,
    val total: Double,
    val createdAt: Long,
    val closedAt: Long,
    val reason: String = ""
)

/**
 * Preventivi non acquisiti: rifiutati, oppure inviati e rimasti senza risposta
 * fino alla scadenza. Regole pure, con test ([LostEstimatesTest]).
 */
object LostEstimates {
    val REASONS = listOf("Prezzo", "Tempi", "Altra impresa", "Non risponde", "Ha rinunciato al lavoro", "Altro")
    const val REASON_EVENT = "LOST_REASON"
    private const val DAY_MS = 86_400_000L
    /** Giorni di attesa garantiti dall'ultimo invio, anche se il preventivo era vecchio. */
    private const val WAIT_DAYS = 30

    /**
     * Quando un preventivo inviato si considera perso: finita la validita' scritta sul
     * documento, ma mai prima di 30 giorni (o della validita', se piu' corta) dall'ultima modifica.
     */
    fun deadline(createdAt: Long, updatedAt: Long, validityDays: Int): Long {
        val validity = validityDays.coerceAtLeast(1)
        return maxOf(createdAt + validity * DAY_MS, updatedAt + minOf(validity, WAIT_DAYS) * DAY_MS)
    }

    fun isExpired(status: String, createdAt: Long, updatedAt: Long, validityDays: Int, now: Long): Boolean =
        status == EstimateStatuses.SENT && now >= deadline(createdAt, updatedAt, validityDays)

    /** Validita' da scrivere riaprendo: altri 30 giorni da oggi, cosi' il PDF non esce gia' scaduto. */
    fun reopenedValidity(createdAt: Long, now: Long): Int =
        (((now - createdAt).coerceAtLeast(0) + DAY_MS - 1) / DAY_MS + WAIT_DAYS).coerceAtMost(365).toInt()

    /** Motivo e nota su una riga: "Prezzo · trovato a 500 € in meno". */
    fun reasonText(reason: String, note: String): String =
        listOf(reason.trim(), note.trim().replace(Regex("\\s+"), " ")).filter { it.isNotEmpty() }.joinToString(" · ")

    fun shortReason(text: String): String = text.substringBefore(" · ").trim()
    fun noteOf(text: String): String = text.substringAfter(" · ", "").trim()

    /**
     * Toglie chi alla fine ha accettato: con due varianti, quella scartata non e' un cliente perso.
     * [won] = clienti con un preventivo accettato e data in cui lo e' diventato.
     */
    fun visible(rows: List<LostEstimateRow>, won: Map<String, Long>): List<LostEstimateRow> =
        rows.filterNot { it.clientId.isNotBlank() && (won[it.clientId] ?: Long.MIN_VALUE) >= it.createdAt }
            .sortedByDescending { it.closedAt }

    /** Il motivo piu' frequente e quante volte, tra quelli segnati; null se nessuno. */
    fun topReason(rows: List<LostEstimateRow>): Pair<String, Int>? =
        rows.map { shortReason(it.reason) }.filter { it.isNotEmpty() }.groupingBy { it }.eachCount()
            .maxByOrNull { it.value }?.toPair()
}
