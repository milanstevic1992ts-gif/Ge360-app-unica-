package it.edilmilan.ge360.centrocantiere

import java.time.LocalDate

/** Null = legacy/uninitialized; empty string = explicitly unscheduled.
 * The workflow template ID never changes when scheduling. */
object OperationsSchedulePolicy {
    private const val LEGACY_PREFIX = "dashboard-reminder:"

    private fun legacyDate(task: WorkflowTask): LocalDate? =
        if (task.templateId.startsWith(LEGACY_PREFIX)) {
            val value = task.templateId.removePrefix(LEGACY_PREFIX)
            if (value == "persistent") null else LocalDate.parse(value)
        } else null

    fun currentDate(task: WorkflowTask): LocalDate? =
        task.operationsDate?.let { if (it.isEmpty()) null else LocalDate.parse(it) }
            ?: if (task.operationsDate == null) legacyDate(task) else null

    fun originalDate(task: WorkflowTask): LocalDate? =
        task.operationsOriginalDate?.let { if (it.isEmpty()) null else LocalDate.parse(it) }
            ?: if (task.operationsOriginalDate == null) currentDate(task) else null

    fun encode(day: LocalDate?): String = day?.toString().orEmpty()

    fun rescheduled(current: WorkflowTask, expected: OperationsWorkflowItem, date: LocalDate?): WorkflowTask {
        check(OperationsWorkflowPolicy.project(current) == expected) { "Attività cambiata: aggiorna la schermata" }
        require(expected.isOpen) { "Riapri l'attività prima di riprogrammarla" }
        if (expected.plannedDate == date) return current
        return current.copy(operationsDate = encode(date),
            operationsOriginalDate = current.operationsOriginalDate ?: encode(originalDate(current)))
    }
}
