package it.edilmilan.ge360.attrezzi

import it.edilmilan.ge360.core.common.economy.EconomicEngine

/** Operator-confirmed overlap, not an invoice, payment or stock adjustment.
 * Expense facts are rechecked against the authoritative Spese archive at read time. */
object InventoryExpenseReconciliation {
    data class Expense(val id: String, val job: String, val cents: Long, val date: String)
    data class Consumption(val id: String, val job: String, val cents: Long)
    data class Link(val id: String, val movementId: String, val expense: Expense, val cents: Long,
                    val createdAt: Long, val reason: String, val voidedAt: Long = 0L, val voidReason: String = "") {
        val active: Boolean get() = voidedAt == 0L
        init {
            require(id.isNotBlank() && movementId.isNotBlank() && expense.id.isNotBlank() &&
                expense.job.isNotBlank() && expense.date.isNotBlank() && expense.cents > 0 &&
                cents > 0 && cents <= expense.cents && createdAt > 0 && reason.trim().length >= 8)
            require(if (active) voidReason.isEmpty() else voidedAt >= createdAt && voidReason.trim().length >= 8)
        }
    }

    fun validate(row: Link, consumption: Consumption, existing: List<Link>) {
        require(row.active && row.movementId == consumption.id && row.expense.job == consumption.job &&
            consumption.cents > 0 && consumption.job.isNotBlank())
        require(existing.none { it.id == row.id })
        val active = existing.filter { it.active }
        val forExpense = active.filter { it.expense.id == row.expense.id }
        require(forExpense.all { it.expense == row.expense }) { "Spesa cambiata: annulla gli abbinamenti precedenti" }
        require(active.none { it.expense.id == row.expense.id && it.movementId == row.movementId }) {
            "Coppia già riconciliata: annulla prima il collegamento precedente"
        }
        require(EconomicEngine.sum(forExpense.map { it.cents } + row.cents) <= row.expense.cents)
        require(EconomicEngine.sum(active.filter { it.movementId == row.movementId }.map { it.cents } + row.cents)
            <= consumption.cents) { "Quota superiore al valore del consumo" }
    }

    data class Summary(val purchaseCents: Long, val consumedCents: Long, val verifiedOverlap: Long,
                       val invalidLinks: Int, val lowerEstimate: Long, val upperEstimate: Long)
    /** Range of known amounts only. Without full evidence, never present the
     * arithmetic union as a definitive cost. */
    fun summarize(purchases: List<Expense>, consumed: List<Consumption>, links: List<Link>): Summary {
        require(purchases.distinctBy { it.id }.size == purchases.size &&
            consumed.distinctBy { it.id }.size == consumed.size && links.distinctBy { it.id }.size == links.size)
        require(purchases.all { it.cents > 0 } && consumed.all { it.cents >= 0 })
        val byExpense = purchases.associateBy { it.id }
        val byMovement = consumed.associateBy { it.id }
        val accepted = mutableListOf<Link>()
        var invalid = 0
        links.filter { it.active }.sortedWith(compareBy<Link> { it.createdAt }.thenBy { it.id }).forEach { row ->
            val movement = byMovement[row.movementId]
            if (movement != null && byExpense[row.expense.id] == row.expense &&
                runCatching { validate(row,movement,accepted) }.isSuccess) accepted += row
            else invalid++
        }
        val purchased = EconomicEngine.sum(purchases.map { it.cents })
        val used = EconomicEngine.sum(consumed.map { it.cents })
        val overlap = EconomicEngine.sum(accepted.map { it.cents })
        return Summary(purchased,used,overlap,invalid,maxOf(purchased,used),
            Math.addExact(purchased,Math.subtractExact(used,overlap)))
    }
}
