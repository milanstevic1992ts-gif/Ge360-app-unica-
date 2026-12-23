package it.edilmilan.ge360

import java.time.LocalDate

/** I due messaggi di Jarvis: la mattina cosa ti aspetta, la sera cosa manca. Senza Android, con test. */
internal object DayBrief {
    data class Message(val title: String, val text: String)

    data class Morning(val sites: List<String>, val appointments: List<String>, val errands: String?, val deadlines: List<String>)

    fun morning(day: Morning): Message? {
        val lines = listOfNotNull(
            day.sites.takeIf { it.isNotEmpty() }?.let { (if (it.size == 1) "Cantiere: " else "Cantieri: ") + it.joinToString(", ") },
            day.appointments.takeIf { it.isNotEmpty() }?.let { "Appuntamenti: " + it.joinToString(", ") },
            day.errands,
            day.deadlines.takeIf { it.isNotEmpty() }?.let { "Scadenze: " + it.joinToString(", ") })
        return if (lines.isEmpty()) null else Message(if (day.errands != null) "Prima di partire" else "La tua giornata", lines.joinToString("\n"))
    }

    /** [crew] cantieri dove oggi si è lavorato e non si sa chi c'era. */
    data class Evening(val question: String?, val crew: List<String>, val tomorrow: List<String>, val money: List<String>, val supplies: List<String>)

    fun evening(day: Evening): Message? {
        val asks = listOfNotNull(day.question, crewQuestion(day.crew))
        val lines = asks + listOfNotNull(
            day.tomorrow.takeIf { it.isNotEmpty() }?.let { "Domani: " + it.joinToString("\n") },
            day.supplies.takeIf { it.isNotEmpty() }?.let { "Prossima fase: " + it.joinToString("; ") },
            day.money.takeIf { it.isNotEmpty() }?.let { "Pagamenti: " + it.joinToString("; ") })
        return if (lines.isEmpty()) null else Message(if (asks.isEmpty()) "Per domani" else "Com'è andata oggi?", lines.joinToString("\n"))
    }

    fun crewQuestion(sites: List<String>): String? = when (sites.size) {
        0 -> null
        1 -> "Chi ha lavorato in ${sites.single()}?"
        else -> "Chi ha lavorato in ${sites.dropLast(1).joinToString(", ")} e ${sites.last()}?"
    }

    /** Solo quello che scade a giorni: il resto è nella pagina Scadenze. */
    fun deadlines(data: Obligations, today: LocalDate): List<String> =
        data.deadlines.filter { it.late || !it.date.isAfter(today.plusDays(SOON)) }.map { it.title + if (it.late) " (in ritardo)" else " (${near(it.date, today)})" } +
            data.documents.filter { it.expires != null && !it.expires.isAfter(today.plusDays(SOON)) }.map { it.title + if (it.expires!!.isBefore(today)) " (scaduto)" else " (${near(it.expires, today)})" }

    private fun near(day: LocalDate, today: LocalDate) = when (day) { today -> "oggi"; today.plusDays(1) -> "domani"; else -> "il " + Obligations.shortDate(day) }
    private const val SOON = 3L
}
