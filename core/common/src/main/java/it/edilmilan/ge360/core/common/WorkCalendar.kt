package it.edilmilan.ge360.core.common

import android.content.Context
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * I giorni in cui non si lavora, uguali per tutta l'app: sabato e domenica,
 * Natale, Pasqua e Pasquetta, e le ferie segnate in «Programma ferie».
 * Le altre feste contano solo se Milan le segna. Regole pure, con test.
 */
object WorkCalendar {
    /** Ferie o festa dell'impresa, estremi compresi. */
    data class Closure(val start: LocalDate, val end: LocalDate, val label: String) {
        operator fun contains(day: LocalDate) = !day.isBefore(start) && !day.isAfter(end)
    }

    /** Letto all'avvio da [WorkCalendarStore]; vuoto nei test. */
    @Volatile var closures: List<Closure> = emptyList()

    fun weekend(day: LocalDate): Boolean = day.dayOfWeek == DayOfWeek.SATURDAY || day.dayOfWeek == DayOfWeek.SUNDAY

    fun christmas(year: Int): Closure = LocalDate.of(year, 12, 25).let { Closure(it, it, "Natale") }
    fun easter(year: Int): Closure = GreetingCalendar.easterSunday(year).let { Closure(it, it.plusDays(1), "Pasqua e Pasquetta") }

    /** Il periodo libero che contiene [day], escluso il semplice fine settimana. */
    fun closureAt(day: LocalDate, own: List<Closure> = closures): Closure? =
        own.firstOrNull { day in it } ?: listOf(christmas(day.year), easter(day.year)).firstOrNull { day in it }

    fun isOff(day: LocalDate, own: List<Closure> = closures): Boolean = weekend(day) || closureAt(day, own) != null

    fun nextWorkday(day: LocalDate, off: (LocalDate) -> Boolean = { isOff(it) }): LocalDate {
        var next = day
        while (off(next)) next = next.plusDays(1)
        return next
    }

    /**
     * Dove finisce [day] quando da [from] i giorni liberi cambiano da [before] ad [after]:
     * resta lo stesso numero di giorni lavorativi. Se fino a [day] non cambia niente, non si muove.
     */
    fun remap(day: LocalDate, from: LocalDate, before: (LocalDate) -> Boolean, after: (LocalDate) -> Boolean): LocalDate {
        if (day.isBefore(from)) return day
        var changed = false
        var worked = 0
        var cursor = from
        while (!cursor.isAfter(day)) {
            if (before(cursor) != after(cursor)) changed = true
            if (cursor.isBefore(day) && !before(cursor)) worked++
            cursor = cursor.plusDays(1)
        }
        if (!changed) return day
        var target = nextWorkday(from, after)
        repeat(worked) { target = nextWorkday(target.plusDays(1), after) }
        return target
    }

    private val feasts = listOf(
        Triple(1, 1, "Capodanno"), Triple(1, 6, "Epifania"), Triple(4, 25, "25 aprile"), Triple(5, 1, "1° maggio"),
        Triple(6, 2, "2 giugno"), Triple(8, 15, "Ferragosto"), Triple(10, 4, "San Francesco"), Triple(11, 1, "Ognissanti"),
        Triple(11, 3, "San Giusto"), Triple(12, 8, "Immacolata"), Triple(12, 26, "Santo Stefano"))

    /** Le altre feste dei prossimi dodici mesi che cadono in un giorno di lavoro: si segnano solo se si sta a casa. */
    fun suggestions(today: LocalDate): List<Closure> = (today.year..today.year + 1).flatMap { year ->
        feasts.map { (month, day, label) -> LocalDate.of(year, month, day).let { Closure(it, it, label) } }
    }.filter { !it.start.isBefore(today) && it.start.isBefore(today.plusYears(1)) && !weekend(it.start) }.sortedBy { it.start }

    fun encode(rows: List<Closure>): String = rows.joinToString("\n") { "${it.start}|${it.end}|${it.label.replace(Regex("[|\\n\\r]"), " ").trim()}" }

    /** Una riga rovinata si salta: le altre ferie restano valide. */
    fun decode(text: String): List<Closure> = text.lines().mapNotNull { line ->
        val parts = line.split('|', limit = 3)
        if (parts.size != 3) null else runCatching { Closure(LocalDate.parse(parts[0]), LocalDate.parse(parts[1]), parts[2]) }.getOrNull()
            ?.takeIf { !it.end.isBefore(it.start) }
    }.distinct().sortedBy { it.start }
}

/** Dove stanno le ferie. Entrano nel backup con la Giornata (`DailyStore.exportJson`). */
object WorkCalendarStore {
    private const val PREFS = "ge360_work_calendar"
    private const val KEY = "closures"

    fun load(context: Context): List<WorkCalendar.Closure> =
        WorkCalendar.decode(context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "").orEmpty())
            .also { WorkCalendar.closures = it }

    fun save(context: Context, rows: List<WorkCalendar.Closure>) {
        rows.forEach { require(!it.end.isBefore(it.start)) { "La fine viene prima dell'inizio" } }
        val clean = WorkCalendar.decode(WorkCalendar.encode(rows))
        check(context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY, WorkCalendar.encode(clean)).commit()) { "Ferie non salvate" }
        WorkCalendar.closures = clean
    }
}
