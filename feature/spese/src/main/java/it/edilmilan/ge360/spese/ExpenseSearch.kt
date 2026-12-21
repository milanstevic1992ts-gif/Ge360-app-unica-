package it.edilmilan.ge360.spese

/** Turns what people type into something the archive can find. */
internal object ExpenseSearch {
    private val day = Regex("^(\\d{1,2})[/.-](\\d{1,2})(?:[/.-](\\d{2}|\\d{4}))?$")
    private val month = Regex("^(\\d{1,2})/(\\d{4})$")

    fun escape(text: String): String = text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

    /** 19/12, 19/12/26, 19/12/2026 or 12/2026 as a pattern on yyyy-MM-dd. */
    fun datePattern(text: String): String? {
        month.matchEntire(text.trim())?.destructured?.let { (m, y) ->
            return if (m.toInt() in 1..12) "$y-${m.padStart(2, '0')}-%" else null
        }
        val (d, m, y) = day.matchEntire(text.trim())?.destructured ?: return null
        if (d.toInt() !in 1..31 || m.toInt() !in 1..12) return null
        val year = when (y.length) { 0 -> "%"; 2 -> "20$y"; else -> y }
        return "$year-${m.padStart(2, '0')}-${d.padStart(2, '0')}"
    }
}

/** Totals shown above and inside the list. Amounts are summed in cents. */
internal object ExpenseOverview {
    data class CategoryTotal(val category: String, val cents: Long, val count: Int)

    private fun cents(row: FinanceRecord) = it.edilmilan.ge360.core.common.economy.EconomicEngine.cents(row.amount)

    fun byCategory(rows: List<FinanceRecord>): List<CategoryTotal> = rows.filter { it.type == FinanceType.EXPENSE }
        .groupBy { it.category }.map { (name, items) -> CategoryTotal(name, items.sumOf { cents(it) }, items.size) }
        .sortedWith(compareByDescending<CategoryTotal> { it.cents }.thenBy { it.category })

    /** Company expenses by jobsite; those without one are shown too, because they are nobody's cost yet. */
    fun byJobsite(rows: List<FinanceRecord>): List<CategoryTotal> =
        rows.filter { it.type == FinanceType.EXPENSE && it.scope == FinanceScope.BUSINESS }
            .groupBy { it.jobsiteId }.map { (_, items) ->
                CategoryTotal(items.first().jobsiteTitle.ifBlank { "Senza cantiere" }, items.sumOf { cents(it) }, items.size)
            }.sortedWith(compareByDescending<CategoryTotal> { it.cents }.thenBy { it.category })

    /** Expenses up to the same day of the month, to compare a month still running with the one before. */
    fun spentUntil(rows: List<FinanceRecord>, dayOfMonth: Int): Long = rows
        .filter { it.type == FinanceType.EXPENSE && (it.date.takeLast(2).toIntOrNull() ?: 99) <= dayOfMonth }.sumOf { cents(it) }

    /** Expenses of each day, by yyyy-MM-dd. */
    fun spentByDay(rows: List<FinanceRecord>): Map<String, Long> = rows.filter { it.type == FinanceType.EXPENSE }
        .groupBy { it.date }.mapValues { (_, items) -> items.sumOf { cents(it) } }

    /** Note without the technical reference of a linked invoice. */
    fun readableNote(note: String): String = note.lines().filterNot { it.startsWith("[GE360-INVOICE:") }.joinToString("\n").trim()

    fun technicalNote(note: String): String = note.lines().filter { it.startsWith("[GE360-INVOICE:") }.joinToString("\n")

    /**
     * Where a movement came from, when it did not come from the keyboard.
     * Blank for movements typed by hand: they are the normal case and need no label.
     */
    fun origin(record: FinanceRecord): String = when {
        InvoicePaymentLink.hasMarker(record.note) -> "Automatico · fattura collegata"
        collaboratorPayment(record.ge360Id) -> "Automatico · da Collaboratori"
        else -> ""
    }

    /** Payments whose note is read back by Collaboratori: here only amount, date and jobsite may change. */
    fun collaboratorPayment(id: String): Boolean =
        listOf("weekly-pay:", "monthly-pay:", "external-collab-pay:").any { id.startsWith(it) }
}
