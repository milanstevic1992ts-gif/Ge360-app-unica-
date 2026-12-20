package it.edilmilan.ge360.centrocantiere

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Regole della lista "Da fare" del cantiere: due gruppi, scadenze, avvisi. Nessun accesso ai dati. */
object JobsiteTodoPolicy {
    const val PHASE_PAPER = "Burocrazia e pratiche"
    const val PHASE_PRACTICAL = "Pratica in cantiere"
    val PHASES = listOf(PHASE_PAPER, PHASE_PRACTICAL)

    const val FILTER_OPEN = "open"
    const val FILTER_DONE = "done"
    const val FILTER_ALL = "all"

    private val CLOSED = setOf(WorkflowStatuses.DONE, WorkflowStatuses.NOT_NEEDED)
    private val dayFormat = DateTimeFormatter.ofPattern("d MMM", Locale.ITALIAN)

    fun isTodo(task: WorkflowTask): Boolean = task.phase in PHASES
    fun isOpen(task: WorkflowTask): Boolean = task.status !in CLOSED

    fun due(task: WorkflowTask): LocalDate? = task.operationsDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    /** In scadenza: aperta e con scadenza entro domani (o gia' passata). */
    fun urgent(task: WorkflowTask, today: LocalDate): Boolean =
        isOpen(task) && due(task)?.let { !it.isAfter(today.plusDays(1)) } == true

    fun dueLabel(task: WorkflowTask, today: LocalDate): String {
        val d = due(task) ?: return "Nessuna scadenza"
        return when {
            d.isBefore(today) -> "Scaduta il ${d.format(dayFormat)}"
            d == today -> "Oggi"
            d == today.plusDays(1) -> "Domani"
            else -> "Entro il ${d.format(dayFormat)}"
        }
    }

    fun visible(tasks: List<WorkflowTask>, filter: String): List<WorkflowTask> = tasks.filter(::isTodo).filter {
        when (filter) {
            FILTER_DONE -> !isOpen(it)
            FILTER_ALL -> true
            else -> isOpen(it)
        }
    }.sortedWith(compareBy<WorkflowTask>({ !isOpen(it) }, { due(it) ?: LocalDate.MAX }, { it.sortOrder }))

    data class Badges(val urgent: Int, val open: Int)

    fun badges(tasks: List<WorkflowTask>, today: LocalDate): Badges {
        val todos = tasks.filter(::isTodo)
        return Badges(todos.count { urgent(it, today) }, todos.count(::isOpen))
    }
}
