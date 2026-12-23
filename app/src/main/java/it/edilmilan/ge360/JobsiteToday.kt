package it.edilmilan.ge360

import it.edilmilan.ge360.SiteDayPlanner.PhaseDay
import it.edilmilan.ge360.SiteDayPlanner.Site
import it.edilmilan.ge360.SiteDayPlanner.Task
import it.edilmilan.ge360.centrocantiere.JobsiteTodoPolicy
import it.edilmilan.ge360.core.common.WorkCalendar
import java.text.Normalizer
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

/** Regole della pagina «Oggi», della chiusura giornata e della ricerca in archivio. Senza Android, con test. */
internal object JobsiteToday {
    /** [late]: voci con la data passata e non ancora fatte. [undated]: la prima fase, se il cantiere non ha date. */
    data class Focus(val current: List<PhaseDay>, val late: List<Task>, val next: PhaseDay?, val undated: List<Task>)

    /** Burocrazia e pratiche hanno la loro lista: non sono fasi di lavoro. */
    fun works(site: Site): Site = site.copy(tasks = site.tasks.filter { it.phase !in JobsiteTodoPolicy.PHASES && it.counts })

    fun focus(all: Site, today: LocalDate): Focus {
        val site = works(all)
        val late = site.tasks.filter { task ->
            !task.done && !SiteDayPlanner.covers(task, today) && lastDay(task)?.isBefore(today) == true
        }.sortedBy { it.order }
        val dated = site.tasks.any { it.start != null }
        val open = site.tasks.filter { !it.done }.sortedBy { it.order }
        return Focus(SiteDayPlanner.phasesOn(site, today), late, SiteDayPlanner.nextPhase(site, today),
            if (dated) emptyList() else open.filter { it.phase == open.first().phase })
    }

    private fun lastDay(task: Task): LocalDate? = task.start?.let { start -> task.end?.takeIf { !it.isBefore(start) } ?: start }

    /** Il prossimo giorno, entro una settimana, in cui su questo cantiere c'e' ancora da fare. */
    fun nextWorkDay(all: Site, today: LocalDate): LocalDate? {
        val site = works(all)
        return (1L..7L).map { today.plusDays(it) }.firstOrNull { day -> SiteDayPlanner.phasesOn(site, day).any { !it.done } }
    }

    /** Una voce che cambia date perche' un giorno e' saltato. */
    data class Shift(val task: Task, val start: LocalDate, val end: LocalDate?)

    fun addWorkdays(from: LocalDate, days: Int): LocalDate {
        var day = from
        var left = days
        while (left > 0) {
            day = day.plusDays(1)
            if (!WorkCalendar.isOff(day)) left--
        }
        return day
    }

    /**
     * [day] e' saltato: i lavori aperti da quel giorno in poi slittano di [days] giorni lavorativi.
     * Una fase gia' iniziata tiene l'inizio e allunga la fine. Quelli fatti e quelli gia' in ritardo restano fermi.
     */
    fun shift(all: Site, day: LocalDate, days: Int): List<Shift> = if (days <= 0) emptyList() else
        works(all).tasks.sortedBy { it.order }.mapNotNull { task ->
            val start = task.start ?: return@mapNotNull null
            val last = lastDay(task) ?: return@mapNotNull null
            if (task.done || last.isBefore(day)) return@mapNotNull null
            if (start.isBefore(day)) Shift(task, start, addWorkdays(last, days))
            else Shift(task, addWorkdays(start, days), task.end?.let { addWorkdays(last, days) })
        }

    /** I lavori aperti che cambiano data quando cambiano i giorni liberi. [map] dice dove va ogni giorno. */
    fun remap(all: Site, from: LocalDate, map: (LocalDate) -> LocalDate): List<Shift> = works(all).tasks.sortedBy { it.order }.mapNotNull { task ->
        val start = task.start ?: return@mapNotNull null
        if (task.done || lastDay(task)?.isBefore(from) != false) return@mapNotNull null
        Shift(task, map(start), task.end?.let(map)).takeIf { it.start != start || it.end != task.end }
    }

    /** Il primo giorno libero (non un semplice fine settimana) su cui inizia o finisce un lavoro ancora da fare. */
    fun onClosedDay(all: Site, today: LocalDate): LocalDate? = works(all).tasks.filterNot { it.done }
        .flatMap { listOfNotNull(it.start, it.end) }.filter { !it.isBefore(today) && !WorkCalendar.weekend(it) && WorkCalendar.closureAt(it) != null }.minOrNull()

    const val IDLE = "Non si è lavorato: "
    val IDLE_REASONS = listOf("Pioggia", "Materiale in ritardo", "Cliente assente", "Altro")

    /** Riga del rapportino, da cui l'app riconosce anche dopo la giornata saltata. */
    fun idleLine(reason: String, note: String): String {
        val clean = note.trim().replace(Regex("\\s+"), " ").take(300)
        return IDLE + if (reason == IDLE_REASONS.last()) clean else listOf(reason.lowercase(Locale.ITALIAN), clean).filter { it.isNotBlank() }.joinToString(", ")
    }

    fun idleReason(issues: String): String? =
        issues.lines().map { it.trim().removePrefix("•").trim() }.firstOrNull { it.startsWith(IDLE) }?.removePrefix(IDLE)

    /** Promemoria serale: si e' lavorato (o era in programma) e la giornata e' ancora aperta. */
    fun shouldClose(all: Site, today: LocalDate, present: Boolean, ticked: Boolean, closed: Boolean): Boolean =
        !closed && (present || ticked || SiteDayPlanner.phasesOn(works(all), today).isNotEmpty())

    fun closingHint(present: Boolean, photos: Boolean): String {
        if (present && photos) return "Presenze e foto ci sono: controlla e chiudi"
        return if (present) "Manca una foto" else if (photos) "Mancano le presenze" else "Mancano le presenze e una foto"
    }

    /** La prossima volta che sono le [hour]:[minute] in [zone]. */
    fun nextAt(now: ZonedDateTime, hour: Int, minute: Int, zone: ZoneId): ZonedDateTime {
        val today = now.withZoneSameInstant(zone).toLocalDate()
        fun at(day: LocalDate) = day.atTime(hour, minute).atZone(zone)
        return at(today).takeIf { it.isAfter(now) } ?: at(today.plusDays(1))
    }

    enum class Kind { LATE, RATE, FIR, BUY, TODO, EXTRA, FINISH }
    data class Alert(val kind: Kind, val title: String, val detail: String, val value: String = "", val urgent: Boolean = false)
    data class RateFact(val title: String, val amount: String, val toRequest: Boolean, val threshold: Int?)
    data class Facts(val late: Int = 0, val rates: List<RateFact> = emptyList(), val progress: Int? = null, val firOpen: Int = 0,
        val buy: List<String> = emptyList(), val todos: List<String> = emptyList(), val pendingExtras: Int = 0, val allDone: Boolean = false)

    /** Solo quello che chiede qualcosa a Milan: se non c'e' niente la lista e' vuota. */
    fun alerts(facts: Facts): List<Alert> = buildList {
        if (facts.late > 0) add(Alert(Kind.LATE, if (facts.late == 1) "1 lavoro in ritardo" else "${facts.late} lavori in ritardo",
            "Spuntali se sono fatti, oppure sposta la data", urgent = true))
        facts.rates.filter { it.toRequest }.forEach { add(Alert(Kind.RATE, it.title, "Puoi chiederla adesso", it.amount, true)) }
        if (facts.progress != null) facts.rates.firstOrNull { !it.toRequest && it.threshold != null && it.threshold - facts.progress in 1..NEAR }
            ?.let { add(Alert(Kind.RATE, it.title, "Quasi raggiunta: sei ${at(facts.progress)}, si chiede ${at(it.threshold ?: 0)}", it.amount)) }
        if (facts.firOpen > 0) add(Alert(Kind.FIR, if (facts.firOpen == 1) "1 FIR da chiudere" else "${facts.firOpen} FIR da chiudere",
            "Manca la copia completa", urgent = true))
        if (facts.buy.isNotEmpty()) add(Alert(Kind.BUY, "Da comprare", shortList(facts.buy), facts.buy.size.toString()))
        if (facts.todos.isNotEmpty()) add(Alert(Kind.TODO, "In scadenza", shortList(facts.todos), facts.todos.size.toString(), true))
        if (facts.pendingExtras > 0) add(Alert(Kind.EXTRA, "Modifiche da far confermare",
            "Lavori aggiunti o tolti senza il sì del cliente", facts.pendingExtras.toString()))
        if (facts.allDone) add(Alert(Kind.FINISH, "Lavori tutti fatti", "Puoi chiudere il cantiere"))
    }

    private const val NEAR = 5

    /** «al 40%», ma «all'80%». */
    fun at(percent: Int): String = (if (percent in setOf(1, 8, 11) || percent in 80..89) "all'" else "al ") + "$percent%"

    fun shortList(names: List<String>, max: Int = 3): String =
        names.take(max).joinToString(", ") + when (val left = names.size - max) {
            in Int.MIN_VALUE..0 -> ""
            1 -> " e un altro"
            else -> " e altri $left"
        }

    /** Le fasi da proporre in «Che lavoro ha fatto?»: prima quelle di oggi, poi le aperte, poi le finite. */
    data class DayWorks(val all: List<String>, val today: List<String>)

    fun dayWorks(site: Site, day: LocalDate): DayWorks {
        val today = SiteDayPlanner.phasesOn(works(site), day).map { it.phase }.distinct()
        val rest = works(site).tasks.sortedWith(compareBy<Task>({ it.done }, { it.order })).map { it.phase }
        return DayWorks((today + rest).filter { it.isNotBlank() }.distinct(), today)
    }

    private const val NOTE_SPLIT = " · "

    /** Il lavoro sta nella nota della presenza: il server lo riconosce e l'archivio non cambia formato. */
    fun workOf(note: String, works: List<String>): String =
        note.split(NOTE_SPLIT).map { it.trim() }.firstNotNullOfOrNull { part -> works.firstOrNull { it.equals(part, true) } }.orEmpty()

    /** Cambia solo il lavoro: quello che hai scritto a mano resta. */
    fun withWork(note: String, works: List<String>, work: String): String =
        (listOf(work) + note.split(NOTE_SPLIT).map { it.trim() }.filter { part -> works.none { it.equals(part, true) } })
            .filter { it.isNotBlank() }.joinToString(NOTE_SPLIT)

    const val HALF = 4.0
    const val FULL = 8.0
    fun hours(value: Double): String = when (value) {
        FULL -> "intera"
        HALF -> "mezza"
        else -> SiteDayPlanner.number(value) + " h"
    }

    /** Aggiunge al rapportino solo le righe nuove: quello che c'e' gia' scritto non si tocca. */
    fun merge(old: String, lines: List<String>): String {
        fun key(line: String) = line.trim().removePrefix("•").trim().lowercase(Locale.ITALIAN)
        val present = old.lines().map(::key).toMutableSet()
        val fresh = lines.filter { it.isNotBlank() && present.add(key(it)) }.map { "• " + it.trim() }
        return (listOf(old.trim()) + fresh).filter { it.isNotBlank() }.joinToString("\n")
    }

    data class Item(val at: Long, val kind: String, val title: String, val detail: String, val search: String = "", val id: String = "")

    private fun plain(text: String) = Normalizer.normalize(text, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase(Locale.ITALIAN)

    /** Tutte le parole cercate devono comparire, in qualunque ordine; accenti e maiuscole non contano. */
    fun find(items: List<Item>, kind: String?, query: String): List<Item> {
        val words = plain(query).split(Regex("\\s+")).filter { it.isNotBlank() }
        return items.filter { item ->
            (kind == null || item.kind == kind) &&
                (words.isEmpty() || plain("${item.kind} ${item.title} ${item.detail} ${item.search}").let { text -> words.all { it in text } })
        }.sortedByDescending { it.at }
    }
}
