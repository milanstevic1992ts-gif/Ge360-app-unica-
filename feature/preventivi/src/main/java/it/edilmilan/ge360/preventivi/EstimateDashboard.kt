package it.edilmilan.ge360.preventivi

/** Riga leggera della dashboard: nessuna voce caricata, solo quante hanno il prezzo da definire. */
data class EstimateDashboardRow(
    val ge360Id: String,
    val number: String,
    val clientName: String,
    val title: String,
    val workType: String,
    val status: String,
    val finalTotal: Double,
    val updatedAt: Long,
    val pendingPrices: Int
) {
    fun displayClient(): String = clientName.trim().ifEmpty { "Cliente non indicato" }
    fun displayWork(): String = title.trim().ifEmpty { workType.trim().ifEmpty { number.ifBlank { "Preventivo" } } }
}

/**
 * Cosa mostra la dashboard Preventivi. Calcolo puro, senza database: la data
 * di "inviato" e' l'ultima modifica del preventivo, che cambia anche quando lo
 * stato passa a Inviato.
 */
object EstimateDashboard {
    const val CALL_AFTER_DAYS = 7
    private const val DAY_MS = 86_400_000L

    enum class Badge(val label: String) {
        CALL("Richiama"), PRICES("Lavori da completare"), DRAFT("Bozza"),
        READY("Pronto"), SENT("Inviato")
    }

    data class FollowUp(val row: EstimateDashboardRow, val badge: Badge)

    data class Summary(
        val toFinish: Int,
        val toFinishWithPrices: Int,
        val waiting: Int,
        val waitingValue: Double,
        val accepted: Int,
        val acceptedValue: Double,
        val toCall: Int,
        val followUps: List<FollowUp>
    )

    private val OPEN = setOf(EstimateStatuses.DRAFT, EstimateStatuses.REVIEW, EstimateStatuses.READY)
    private val WON = setOf(EstimateStatuses.ACCEPTED, EstimateStatuses.IN_PROGRESS)

    fun summarize(rows: List<EstimateDashboardRow>, now: Long, limit: Int = 5): Summary {
        val callBefore = now - CALL_AFTER_DAYS * DAY_MS
        val open = rows.filter { it.status in OPEN }
        val sent = rows.filter { it.status == EstimateStatuses.SENT }
        val toCall = sent.filter { it.updatedAt <= callBefore }.sortedBy { it.updatedAt }
        val won = rows.filter { it.status in WON }
        val followUps = buildList {
            toCall.forEach { add(FollowUp(it, Badge.CALL)) }
            open.filter { it.pendingPrices > 0 }.sortedByDescending { it.updatedAt }
                .forEach { add(FollowUp(it, Badge.PRICES)) }
            open.filter { it.pendingPrices == 0 }.sortedByDescending { it.updatedAt }.forEach {
                add(FollowUp(it, if (it.status == EstimateStatuses.READY) Badge.READY else Badge.DRAFT))
            }
            sent.filter { it.updatedAt > callBefore }.sortedByDescending { it.updatedAt }
                .forEach { add(FollowUp(it, Badge.SENT)) }
        }.take(limit.coerceAtLeast(0))
        return Summary(
            toFinish = open.size,
            toFinishWithPrices = open.count { it.pendingPrices > 0 },
            waiting = sent.size,
            waitingValue = sent.sumOf { it.finalTotal.takeIf(Double::isFinite) ?: 0.0 },
            accepted = won.size,
            acceptedValue = won.sumOf { it.finalTotal.takeIf(Double::isFinite) ?: 0.0 },
            toCall = toCall.size,
            followUps = followUps
        )
    }

    fun daysSince(updatedAt: Long, now: Long): Int = ((now - updatedAt).coerceAtLeast(0) / DAY_MS).toInt()
}
