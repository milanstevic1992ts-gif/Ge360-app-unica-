package it.edilmilan.ge360.agenda

import it.edilmilan.ge360.centrocantiere.OperationsWorkflowItem
import it.edilmilan.ge360.centrocantiere.OperationsExecutionState
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

internal enum class OperationsPeriod { DAY, WEEK, MONTH, AGENDA }
internal data class PlanningRow(val siteLabel: String, val item: OperationsWorkflowItem)
internal data class PlanningSelection(val dated: List<PlanningRow>, val overdue: List<PlanningRow>,
                                      val undated: List<PlanningRow>)
internal object OperationsPlanningPolicy {
    fun bounds(mode: OperationsPeriod, anchor: LocalDate): Pair<LocalDate, LocalDate> {
        val start = when (mode) {
            OperationsPeriod.DAY, OperationsPeriod.AGENDA -> anchor
            OperationsPeriod.WEEK -> anchor.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            OperationsPeriod.MONTH -> anchor.withDayOfMonth(1)
        }
        return start to when(mode) {
            OperationsPeriod.DAY -> start.plusDays(1)
            OperationsPeriod.WEEK -> start.plusWeeks(1)
            OperationsPeriod.MONTH -> start.plusMonths(1)
            OperationsPeriod.AGENDA -> start.plusDays(30)
        }
    }

    fun select(rows: List<PlanningRow>, mode: OperationsPeriod, anchor: LocalDate, selected: LocalDate?,
               today: LocalDate, site: String?, owner: String?): PlanningSelection {
        val (from, until) = bounds(mode, anchor)
        val filtered = rows.filter { it.item.state != OperationsExecutionState.NOT_NEEDED &&
            (site == null || it.item.jobsiteUuid == site) &&
            (owner == null || it.item.ownerLabel == owner) }
        val ordered = filtered.sortedWith(compareBy<PlanningRow> { it.item.plannedDate }
            .thenBy { it.siteLabel }.thenBy { it.item.taskUuid })
        val dated = ordered.filter { row -> row.item.plannedDate?.let {
            val end = row.item.plannedEndDate ?: it
            it < until && end >= from && (selected == null || row.item.occursOn(selected))
        } == true }
        val datedIds = dated.map { it.item.taskUuid }.toSet()
        return PlanningSelection(dated, ordered.filter { row ->
            row.item.isOpen && row.item.taskUuid !in datedIds && (row.item.plannedEndDate ?: row.item.plannedDate)?.isBefore(today) == true
        }, ordered.filter { it.item.isOpen && it.item.plannedDate == null })
    }
}
