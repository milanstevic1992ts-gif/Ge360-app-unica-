package it.edilmilan.ge360.giornata

import java.math.BigInteger
import java.time.LocalDate

/** Proposals only: never creates accruals, expenses or attendance records. */
internal object SmartWorkforce {
    data class TimeEntry(val siteId: String, val minutes: Long, val closed: Boolean)
    data class Share(val siteId: String, val minutes: Long, val cents: Long)
    data class Result(val shares: List<Share>, val reason: String? = null) {
        val usable get() = reason == null && shares.isNotEmpty()
    }

    fun split(total: Long, entries: List<TimeEntry>, selected: List<String>): Result {
        fun unavailable(reason: String) = Result(emptyList(), reason)
        if (total <= 0L || selected.isEmpty() || selected.any { it.isBlank() } || selected.distinct().size != selected.size)
            return unavailable("Importo o cantieri non validi")
        if (entries.isEmpty()) return unavailable("Nessuna ora registrata nel periodo")
        if (entries.any { !it.closed }) return unavailable("Ci sono sessioni ancora aperte")
        if (entries.any { it.minutes < 0 || it.siteId.isBlank() }) return unavailable("Ore o cantieri da verificare")
        val bySite = linkedMapOf<String, Long>()
        try {
            entries.filter { it.minutes > 0 }.forEach { row ->
                bySite[row.siteId] = Math.addExact(bySite[row.siteId] ?: 0L, row.minutes)
            }
        } catch (_: ArithmeticException) { return unavailable("Ore fuori limite") }
        if (bySite.isEmpty()) return unavailable("Nessuna ora positiva nel periodo")
        if (bySite.keys != selected.toSet()) return unavailable("I cantieri selezionati non coincidono con tutte le ore registrate")
        val minutes = bySite.values.fold(BigInteger.ZERO) { sum, value -> sum + BigInteger.valueOf(value) }
        val amount = BigInteger.valueOf(total)
        data class Part(val id: String, val min: Long, val base: Long, val remainder: BigInteger)
        val parts = selected.map { id ->
            val min = bySite.getValue(id)
            val quotient = amount.multiply(BigInteger.valueOf(min)).divideAndRemainder(minutes)
            Part(id, min, quotient[0].longValueExact(), quotient[1])
        }
        val left = (total - parts.sumOf { it.base }).toInt()
        val extra = parts.sortedWith(compareByDescending<Part> { it.remainder }.thenBy { it.id })
            .take(left).map { it.id }.toSet()
        val shares = parts.map { Share(it.id, it.min, it.base + if (it.id in extra) 1L else 0L) }
        if (shares.any { it.cents <= 0L }) return unavailable("Importo insufficiente per una quota positiva a ogni cantiere")
        return Result(shares)
    }

    fun isReviewableWeek(monday: LocalDate, today: LocalDate): Boolean =
        monday.dayOfWeek.value == 1 && !monday.isAfter(today) && !monday.isBefore(today.minusDays(370))
}
