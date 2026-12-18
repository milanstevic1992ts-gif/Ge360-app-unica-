package it.edilmilan.ge360.home

import java.time.LocalDate
import java.time.YearMonth

/**
 * Conti e previsioni senza accesso ai dati: riceve movimenti e cantieri gia' letti.
 * Le previsioni sono semplici e spiegabili: media degli ultimi 3 mesi chiusi e
 * quanto resta da incassare sui preventivi accettati.
 */
object ContiEngine {
    data class Movement(val date: LocalDate, val income: Boolean, val amount: Double, val category: String, val jobsiteId: String)
    data class Month(val month: YearMonth, val income: Double, val expense: Double, val forecast: Boolean)
    data class Site(val id: String, val title: String, val quoted: Double, val collected: Double, val cost: Double) {
        val toCollect: Double get() = (quoted - collected).coerceAtLeast(0.0)
        val marginPercent: Int? get() = if (quoted > 0.0) Math.round((quoted - cost) / quoted * 100).toInt() else null
    }
    data class CashPoint(val day: Int, val balance: Double)
    data class Summary(
        val months: List<Month>,
        val collectedThisYear: Double,
        val toCollect: Double,
        val averageMargin: Int?,
        val cash: List<CashPoint>,
        val categories: List<Pair<String, Double>>,
        val notes: List<String>
    )

    fun summarize(movements: List<Movement>, sites: List<Site>, today: LocalDate, pastMonths: Int, forecastMonths: Int = 3): Summary {
        require(pastMonths in 1..24 && forecastMonths in 0..6)
        val current = YearMonth.from(today)
        val byMonth = movements.groupBy { YearMonth.from(it.date) }
        fun month(m: YearMonth) = byMonth[m].orEmpty().let { rows ->
            Month(m, rows.filter { it.income }.sumOf { it.amount }, rows.filter { !it.income }.sumOf { it.amount }, false)
        }
        val past = (pastMonths - 1 downTo 0).map { month(current.minusMonths(it.toLong())) }
        val closed = (1..3).map { month(current.minusMonths(it.toLong())) }
        val avgIncome = closed.sumOf { it.income } / 3.0
        val avgExpense = closed.sumOf { it.expense } / 3.0
        val toCollect = sites.sumOf { it.toCollect }
        // Quanto resta da incassare entra nei prossimi mesi in parti uguali, sopra la media gia' vista.
        val extraPerMonth = if (forecastMonths > 0) toCollect / forecastMonths else 0.0
        val future = (1..forecastMonths).map {
            Month(current.plusMonths(it.toLong()), round(maxOf(avgIncome, extraPerMonth)), round(avgExpense), true)
        }

        val balance = movements.sumOf { if (it.income) it.amount else -it.amount }
        val dailyIncome = maxOf(avgIncome, extraPerMonth) / 30.0
        val dailyExpense = avgExpense / 30.0
        val cash = listOf(0, 15, 30, 45, 60, 75, 90).map { CashPoint(it, round(balance + (dailyIncome - dailyExpense) * it)) }

        val periodStart = current.minusMonths((pastMonths - 1).toLong()).atDay(1)
        val categories = movements.filter { !it.income && !it.date.isBefore(periodStart) }
            .groupBy { it.category.ifBlank { "Altro" } }
            .map { (k, rows) -> k to round(rows.sumOf { it.amount }) }
            .sortedByDescending { it.second }

        val margins = sites.mapNotNull { it.marginPercent }
        val notes = buildList {
            val low = cash.minByOrNull { it.balance }
            if (low != null && low.balance < 0) add("Tra ${low.day} giorni la cassa può andare sotto zero: chiedi un acconto prima.")
            if (toCollect > 0) add("Da incassare sui lavori accettati: ${money(toCollect)}.")
            if (avgExpense > avgIncome && avgIncome > 0) add("Negli ultimi 3 mesi hai speso più di quanto hai incassato.")
            sites.filter { (it.marginPercent ?: 100) < LOW_MARGIN }.forEach { add("${it.title}: margine al ${it.marginPercent}%, sotto il $LOW_MARGIN%.") }
        }
        return Summary(
            months = past + future,
            collectedThisYear = round(movements.filter { it.income && it.date.year == today.year }.sumOf { it.amount }),
            toCollect = round(toCollect),
            averageMargin = if (margins.isEmpty()) null else margins.average().let { Math.round(it).toInt() },
            cash = cash,
            categories = categories,
            notes = notes
        )
    }

    const val LOW_MARGIN = 25

    fun money(value: Double): String = java.text.NumberFormat.getCurrencyInstance(java.util.Locale.ITALY).apply {
        maximumFractionDigits = 0
    }.format(value)

    private fun round(value: Double) = Math.round(value * 100.0) / 100.0
}
