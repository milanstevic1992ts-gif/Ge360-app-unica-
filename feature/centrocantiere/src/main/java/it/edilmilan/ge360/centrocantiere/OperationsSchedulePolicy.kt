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

    // Inclusive civil date; no timezone or invented hour. Null/empty = one day.
    fun validateSpan(start: LocalDate?, end: LocalDate?) {
        require(end == null || (start != null && !end.isBefore(start) &&
            java.time.temporal.ChronoUnit.DAYS.between(start,end) <= 365)) { "Intervallo non valido (massimo 366 giorni)" }
    }
    fun endDate(task: WorkflowTask): LocalDate? {
        val end = task.operationsEndDate?.takeIf { it.isNotEmpty() }?.let(LocalDate::parse)
        validateSpan(currentDate(task),end)
        return end
    }
    fun shiftedEnd(item: OperationsWorkflowItem,date: LocalDate?): LocalDate? =
        if(date == null || item.plannedDate == null || item.plannedEndDate == null) null
        else date.plusDays(java.time.temporal.ChronoUnit.DAYS.between(item.plannedDate,item.plannedEndDate))

    fun rescheduled(current: WorkflowTask, expected: OperationsWorkflowItem, date: LocalDate?,
                    end: LocalDate? = shiftedEnd(expected,date), startMinute:Int?=expected.details.startMinute): WorkflowTask {
        check(OperationsWorkflowPolicy.project(current) == expected) { "Attività cambiata: aggiorna la schermata" }
        require(expected.isOpen) { "Riapri l'attività prima di riprogrammarla" }
        val proposal=SmartSchedulingPolicy.proposed(expected,date,startMinute,end)
        if (expected.plannedDate == date && expected.plannedEndDate == end && proposal.details==expected.details) return current
        return current.copy(operationsDate = encode(date), operationsEndDate = if (end != null || current.operationsEndDate != null) encode(end) else null,
            operationsOriginalDate = current.operationsOriginalDate ?: encode(originalDate(current)),
            operationsDetails = if(proposal.details!=expected.details) proposal.details.encode() else current.operationsDetails)
    }
}
