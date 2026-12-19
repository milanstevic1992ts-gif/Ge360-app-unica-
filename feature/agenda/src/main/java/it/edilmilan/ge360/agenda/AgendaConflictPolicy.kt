package it.edilmilan.ge360.agenda

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Local overlap check between appointments. It warns, it never blocks or moves anything. */
internal object AgendaConflictPolicy {
    /** Used only to compare entries without a duration; the same default as Google Calendar sync. */
    const val ASSUMED_MINUTES = 30
    private const val LOOKAHEAD_MS = 50L * 24 * 60 * 60 * 1000

    data class Clash(val entry: AgendaEntry, val at: Long)

    fun blocksTime(entry: AgendaEntry): Boolean =
        entry.kind == AgendaEntry.EVENT || (entry.kind == AgendaEntry.TASK && entry.durationMinutes > 0)

    fun length(entry: AgendaEntry): Long =
        (entry.durationMinutes.takeIf { it > 0 } ?: ASSUMED_MINUTES) * 60_000L

    /** Repeated appointments are compared for the next 50 days. */
    fun clashes(candidate: AgendaEntry, all: List<AgendaEntry>): List<Clash> {
        if (!blocksTime(candidate) || candidate.completed || candidate.dueAt <= 0L) return emptyList()
        val until = candidate.dueAt + if (candidate.repeat == AgendaEntry.REPEAT_NONE) 1L else LOOKAHEAD_MS
        val mine = AgendaCalendar.occurrences(candidate, candidate.dueAt, until).map { it.at }
        if (mine.isEmpty()) return emptyList()
        val ownLength = length(candidate)
        return all.filter { it.id != candidate.id && !it.completed && blocksTime(it) }.mapNotNull { other ->
            val otherLength = length(other)
            AgendaCalendar.occurrences(other, (mine.first() - otherLength).coerceAtLeast(1L), mine.last() + ownLength)
                .map { it.at }
                .firstOrNull { at -> mine.any { start -> start < at + otherLength && at < start + ownLength } }
                ?.let { Clash(other, it) }
        }.sortedWith(compareBy<Clash> { it.at }.thenBy { it.entry.id })
    }

    fun describe(clashes: List<Clash>): String {
        val format = SimpleDateFormat("EEE d MMM HH:mm", Locale.ITALY)
        return clashes.take(5).joinToString("\n") { "• " + it.entry.title + " · " + format.format(Date(it.at)) } +
            (if (clashes.size > 5) "\n…e altri " + (clashes.size - 5) else "") +
            (if (clashes.any { it.entry.durationMinutes == 0 }) "\n\nSenza una durata impostata considero $ASSUMED_MINUTES minuti." else "")
    }
}
