package it.edilmilan.ge360.core.common.economy

/** Comparison only. Equal business fields are a warning, not proof of identity. */
object ExpenseControlPolicy {
    data class Key(val type: String, val scope: String, val date: String,
                   val amountCents: Long, val category: String, val jobsite: String)
    fun possibleDuplicate(a: Key, b: Key): Boolean = a == b
    fun validOverride(reason: String?): Boolean = reason.orEmpty().trim().length >= 8
    const val COMPENSATION_PREFIX = "ge360-compensi-payment:"
    fun generatedCompensation(id: String): Boolean = id.startsWith(COMPENSATION_PREFIX)
    fun remainingAllocation(total: Long, values: Iterable<Long>): Long {
        require(total >= 0)
        val rows = values.toList()
        require(rows.all { it > 0 })
        val allocated = EconomicEngine.sum(rows)
        require(allocated <= total) { "Ripartizione superiore al maturato" }
        return total - allocated
    }
}
