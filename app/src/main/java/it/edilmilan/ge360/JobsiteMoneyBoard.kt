package it.edilmilan.ge360

import it.edilmilan.ge360.core.common.economy.EconomicEngine as Money
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.text.NumberFormat
import java.util.Locale
import java.util.UUID

internal data class JobsiteMoneyBoard(
    val quote: Long?, val extras: Long, val paid: Long, val spent: Long
) {
    val total = quote?.let { Math.addExact(it, extras) }
    val remaining = total?.let { Math.subtractExact(it, paid) }
    val margin = total?.let { Money.profit(it, listOf(spent)).profit }

    fun proposed(change: Long) = copy(extras = Math.addExact(extras, change))

    companion object {
        fun calculate(quote: Long?, changes: List<Pair<Long, Boolean>>, paid: Long, spent: Long) =
            JobsiteMoneyBoard(quote, Money.sum(changes.filter { it.second }.map { it.first }), paid, spent)
    }
}

internal object LiveRules {
    fun euro(value: Long?): String {
        if (value == null) return "Da completare"
        return NumberFormat.getCurrencyInstance(Locale.ITALY).apply {
            minimumFractionDigits = if (value % 100 == 0L) 0 else 2
        }.format(Money.euros(value))
    }

    fun date(raw: String?) = runCatching { LocalDate.parse(raw.orEmpty()) }.getOrNull()

    fun day(start: LocalDate?, end: LocalDate?, today: LocalDate): String {
        if (start == null || end == null || end < start) return "Date da completare"
        if (today < start) return "Inizio previsto $start"
        if (today > end) return "Oltre la fine prevista"
        return "Giorno ${ChronoUnit.DAYS.between(start, today) + 1} di ${ChronoUnit.DAYS.between(start, end) + 1}"
    }

    data class Due(val id: String, val state: String, val date: LocalDate?)
    fun highlight(rows: List<Due>, today: LocalDate): String? =
        rows.filter { it.state == "Da richiedere" || (it.state == "Pianificato" && it.date != null) }
            .minWithOrNull(compareBy<Due> {
                if (it.state == "Da richiedere" || it.date?.let { d -> d <= today } == true) 0 else 1
            }.thenBy { it.date ?: LocalDate.MAX })?.id

    fun receipt(site: String, sal: String): String {
        require(site.isNotBlank() && sal.isNotBlank())
        return UUID.nameUUIDFromBytes("GE360/SAL/$site/$sal".toByteArray()).toString()
    }

    fun requestHint(note: String) =
        Regex("""\b(anche|un altro lavoro|camera|cucina)\b""", RegexOption.IGNORE_CASE).containsMatchIn(note)

    private fun greeting(name: String) = if (name.isBlank()) "Buongiorno" else "Buongiorno $name"

    fun sal(name: String, title: String, amount: Long, progress: Int?, done: String?, next: String?, vat: Boolean = false) =
        buildString {
            require(amount > 0 && title.isNotBlank())
            append("${greeting(name)},\n")
            progress?.let { append("Avanzamento lavori al $it%. ") }
            if (!done.isNullOrBlank()) append("Fase completata: $done. ")
            if (!next.isNullOrBlank()) append("Prossima fase: $next. ")
            append("Come d’accordo le chiedo ${euro(amount)}${if (vat) " + IVA" else ""} per $title. Grazie!")
        }

    fun extra(name: String, work: String, quantity: String, price: Long, change: Long, total: Long) =
        "${greeting(name)}, mi conferma ${if (change < 0) "la rimozione" else "l’aggiunta"} di $work " +
            "($quantity a ${euro(price)}, variazione ${euro(change)})? Nuovo totale lavori: ${euro(total)}."
}
