package it.edilmilan.ge360

import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Locale

/**
 * Preparazione del cantiere un passo alla volta: per ogni fase cosa comprare,
 * cosa controllare di avere, quali attrezzi portare e quali riportare via.
 *
 * Gli acquisti non partono tutti all'accettazione: entrano in lista
 * [LEAD_DAYS] giorni lavorativi prima della fase che li usa. Se la fase si
 * sposta, si sposta anche l'acquisto. Regole pure, con test ([PhaseSuppliesTest]).
 */
internal object PhaseSupplies {
    const val LEAD_DAYS = 3

    data class PhaseInput(val name: String, val start: LocalDate?, val end: LocalDate?, val packIds: List<String>, val done: Boolean, val started: Boolean = false)
    data class Need(val name: String, val quantity: Double, val unit: String, val from: String, val client: Boolean = false)
    enum class Moment(val label: String) { DONE("Fatta"), NOW("Adesso"), NEXT("Da preparare"), LATER("Più avanti"), UNDATED("Senza data") }
    data class Step(
        val phase: String, val start: LocalDate?, val end: LocalDate?, val moment: Moment,
        /** Da comprare, con le quantita' calcolate dai m². */
        val buy: List<Need>,
        /** Materiali che la fase usa ma senza quantita' calcolabile: controllare la scorta. */
        val check: List<String>,
        /** Attrezzi che servono qui per la prima volta. */
        val bring: List<String>,
        /** Attrezzi gia' portati per una fase prima, che restano. */
        val stay: List<String>,
        /** Attrezzi che dopo questa fase non servono piu'. */
        val takeBack: List<String>
    )

    /** Il calcolatore e i pacchetti chiamano la stessa cosa in due modi: vale il nome del pacchetto. */
    private val alias = mapOf("collante piastrelle" to "Colla piastrelle", "sacchi rasante" to "Rasante",
        "profili metallici" to "Profili cartongesso")
    fun packName(name: String): String = alias[key(name)] ?: name.trim()
    fun key(name: String): String = name.trim().lowercase(Locale.ITALIAN).replace(Regex("\\s+"), " ")

    private fun weekend(day: LocalDate) = day.dayOfWeek == DayOfWeek.SATURDAY || day.dayOfWeek == DayOfWeek.SUNDAY

    /** Il giorno in cui gli acquisti per [start] entrano in lista. */
    fun prepareOn(start: LocalDate): LocalDate {
        var day = start
        var left = LEAD_DAYS
        while (left > 0) { day = day.minusDays(1); if (!weekend(day)) left-- }
        return day
    }

    fun isDue(start: LocalDate?, today: LocalDate): Boolean = start != null && !today.isBefore(prepareOn(start))

    fun moment(phase: PhaseInput, today: LocalDate): Moment = when {
        phase.done -> Moment.DONE
        phase.start == null -> if (phase.started) Moment.NOW else Moment.UNDATED
        phase.started || !today.isBefore(phase.start) -> Moment.NOW
        isDue(phase.start, today) -> Moment.NEXT
        else -> Moment.LATER
    }

    fun steps(phases: List<PhaseInput>, packs: Map<String, List<SiteDayPlanner.PackItem>>, needs: Map<String, List<Need>>, today: LocalDate): List<Step> {
        val ordered = phases.sortedWith(compareBy<PhaseInput>({ it.start ?: LocalDate.MAX }, { AcceptedJobPlanner.rank(it.name) }))
        val items = ordered.map { p -> p.packIds.distinct().flatMap { packs[it].orEmpty() }.distinctBy { it.kind to key(it.name) } }
        fun tools(i: Int) = items[i].filter { it.kind == SiteDayPlanner.Kind.TOOL }.map { it.name }
        val brought = linkedSetOf<String>()
        return ordered.mapIndexed { i, phase ->
            val here = tools(i)
            val later = (i + 1..ordered.lastIndex).filterNot { ordered[it].done }.flatMap(::tools).map(::key).toSet()
            val fresh = here.filter { key(it) !in brought }
            val stay = here - fresh.toSet()
            brought += here.map(::key)
            val buy = needs[phase.name].orEmpty().map { it.copy(name = packName(it.name)) }
            val counted = buy.map { key(it.name) }.toSet()
            Step(phase.name, phase.start, phase.end, moment(phase, today), buy,
                items[i].filter { it.kind == SiteDayPlanner.Kind.MATERIAL && key(it.name) !in counted }.map { it.name },
                fresh, stay, here.filter { key(it) !in later })
        }
    }

    /** Riga della notifica: "Posa (gio 14 gen): Colla piastrelle 4 sacchi, Stucco fughe 8 kg". */
    fun notice(phase: String, day: String, bought: List<Need>, client: List<Need>): String? {
        val parts = listOfNotNull(
            bought.takeIf { it.isNotEmpty() }?.joinToString(", ") { it.name + " " + quantity(it) }?.let { "da comprare " + it },
            client.takeIf { it.isNotEmpty() }?.joinToString(", ") { it.name.lowercase(Locale.ITALIAN) }?.let { "controlla che siano arrivate le $it del cliente" })
        return if (parts.isEmpty()) null else "$phase ($day): " + parts.joinToString(" · ")
    }

    fun quantity(need: Need): String = AcceptedJobPlanner.fmt(need.quantity) + " " + need.unit
}
