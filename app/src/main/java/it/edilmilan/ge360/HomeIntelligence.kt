package it.edilmilan.ge360

import it.edilmilan.ge360.agenda.AgendaDayItem
import it.edilmilan.ge360.agenda.AgendaDaySnapshot
import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.giornata.WorkSession

/** Pure presentation rules: no mutations, no guessed jobsites, no invented priorities. */
internal object HomeIntelligence {
    data class Priority(val title: String, val items: List<AgendaDayItem>, val detail: String)
    data class Work(val title: String, val detail: String, val jobs: List<JobsiteRecord>)

    fun priority(snapshot: AgendaDaySnapshot, incomplete: Boolean,
                 /** Voci scadute che non si tagliano mai: una promessa a un cliente non sta dietro a «+ altre». */
                 always: (AgendaDayItem) -> Boolean = { false },
                 /** Riordino prima del taglio a tre voci (i ricontatti dal piu' caldo). */
                 arrange: (List<AgendaDayItem>) -> List<AgendaDayItem> = { it }): Priority {
        val undatedReminders = snapshot.unplanned.filter {
            it.urgent || it.source?.subtitle?.startsWith("Promemoria") == true
        }
        val candidates = arrange((snapshot.overdue + snapshot.today + undatedReminders).distinctBy { it.key })
        val title = when {
            snapshot.overdue.isNotEmpty() -> "${snapshot.overdue.size} in arretrato"
            snapshot.today.isNotEmpty() -> "${snapshot.today.size} da fare oggi"
            undatedReminders.isNotEmpty() -> "Promemoria da seguire"
            incomplete -> "Impegni non verificati"
            else -> "Niente in scadenza oggi"
        }
        val kept = candidates.filter { always(it) && (it in snapshot.overdue || it in snapshot.today) }
        val shown = kept + (candidates - kept.toSet()).take((3 - kept.size).coerceAtLeast(0))
        val detail = buildList {
            if (shown.isEmpty()) add(if (incomplete) "Alcune fonti non sono disponibili." else "Nessuna scadenza odierna registrata.")
            if (candidates.size > shown.size) add("+ altre ${candidates.size - shown.size} priorità")
            if (snapshot.upcoming.isNotEmpty()) add("${snapshot.upcoming.size} nei prossimi 7 giorni")
            val other = snapshot.unplanned.size - undatedReminders.size
            if (other > 0) add("$other senza data in agenda")
        }.joinToString(" · ")
        return Priority(title, shown, detail)
    }

    fun work(jobs: List<JobsiteRecord>?, timers: List<WorkSession>?): Work {
        val active = jobs.orEmpty()
        val timerIds = timers.orEmpty().map { it.jobsiteId }.filter { it.isNotBlank() }.toSet()
        val ranked = active.sortedWith(compareByDescending<JobsiteRecord> { it.ge360Id in timerIds }
            .thenByDescending { it.updatedAt }.thenBy { it.ge360Id })
        val title = when {
            timers == null -> "Timer non verificati"
            timers.isNotEmpty() -> "${timers.size} timer ${if (timers.size == 1) "attivo" else "attivi"}"
            else -> "Nessun timer attivo"
        }
        val detail = buildList {
            add(if (jobs == null) "Cantieri non disponibili" else "${jobs.size} cantieri in corso")
            if (!timers.isNullOrEmpty()) {
                timers.take(2).forEach {
                    val person = it.collaborator.ifBlank { "Collaboratore" }
                    val name = it.jobsiteTitle.ifBlank { it.jobsiteCode.ifBlank { "Cantiere non indicato" } }
                    add("$person · $name")
                }
                if (timers.size > 2) add("+ altri ${timers.size - 2} timer")
            }
        }.joinToString("\n")
        return Work(title, detail, ranked.take(2))
    }
}
