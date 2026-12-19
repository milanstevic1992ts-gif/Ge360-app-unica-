package it.edilmilan.ge360.agenda

import java.util.Calendar

data class AgendaOccurrence(val entry: AgendaEntry, val at: Long)

/** Calendar projection only: future repetitions never create duplicate records. */
object AgendaCalendar {
    fun midnight(epoch: Long): Long = Calendar.getInstance().apply {
        timeInMillis = epoch
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    fun nextDay(epoch: Long): Long = Calendar.getInstance().apply {
        timeInMillis = midnight(epoch)
        add(Calendar.DAY_OF_YEAR, 1)
    }.timeInMillis

    fun occurrences(entry: AgendaEntry, from: Long, until: Long): List<AgendaOccurrence> {
        if (entry.kind == AgendaEntry.NOTE || entry.completed || entry.dueAt <= 0 || from >= until) return emptyList()
        var next = entry.dueAt
        if (next < from && entry.repeat != AgendaEntry.REPEAT_NONE) {
            next = AgendaRecurrence.nextAfter(next, from - 1, entry.repeat, entry.repeatAnchorDay)
        }
        val result = mutableListOf<AgendaOccurrence>()
        while (next >= from && next < until && result.size < 65) {
            result += AgendaOccurrence(entry, next)
            if (entry.repeat == AgendaEntry.REPEAT_NONE) break
            next = AgendaRecurrence.nextAfter(next, next, entry.repeat, entry.repeatAnchorDay)
        }
        return result
    }
}
