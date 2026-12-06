package it.edilmilan.ge360.giornata

import java.time.LocalDate
import it.edilmilan.ge360.core.common.economy.EconomicEngine

data class WorkSession(
    var id: Long = 0,
    var ge360Id: String = "",
    var personnelId: String = "",
    var jobsiteId: String = "",
    var jobsiteCode: String = "",
    var jobsiteTitle: String = "",
    var workDate: String = LocalDate.now().toString(),
    var collaborator: String = "Milan",
    var hourlyRate: Double = 0.0,
    var startedAt: Long = System.currentTimeMillis(),
    var endedAt: Long = 0,
    var note: String = "",
    var createdAt: Long = System.currentTimeMillis(),
    var updatedAt: Long = System.currentTimeMillis()
) {
    fun isRunning(): Boolean = endedAt <= 0
    fun durationMinutes(now: Long = System.currentTimeMillis()): Long =
        ((if (endedAt > 0) endedAt else now) - startedAt).coerceAtLeast(0L) / 60_000L

    fun laborCost(now: Long = System.currentTimeMillis()): Double =
        (durationMinutes(now) / 60.0) * hourlyRate.coerceAtLeast(0.0)

    /** Explicit cent-based read model. Existing historical duration/rate and
     * legacy reports are unchanged. */
    fun laborCostCents(now: Long = System.currentTimeMillis()): Long =
        EconomicEngine.labor(durationMinutes(now), EconomicEngine.decimal(hourlyRate.coerceAtLeast(0.0)))
}


data class DailyReport(
    var id: Long = 0,
    var ge360Id: String = "",
    var jobsiteId: String = "",
    var jobsiteCode: String = "",
    var jobsiteTitle: String = "",
    var workDate: String = LocalDate.now().toString(),
    var doneToday: String = "",
    var nextSteps: String = "",
    var issues: String = "",
    var materialsNeeded: String = "",
    var notes: String = "",
    var closed: Boolean = false,
    var createdAt: Long = System.currentTimeMillis(),
    var updatedAt: Long = System.currentTimeMillis()
)


data class LaborBreakdown(
    val collaborator: String,
    val minutes: Long,
    val ratedMinutes: Long,
    val unratedMinutes: Long,
    val cost: Double,
    val currentRate: Double,
    val sessionRates: List<Double>
) {
    val hasMissingRate: Boolean get() = unratedMinutes > 0
}


data class PersonnelRecord(
    var id: Long = 0,
    var ge360Id: String = "",
    var name: String = "",
    var role: String = "Collaboratore",
    var hourlyRate: Double = 0.0,
    var phone: String = "",
    var note: String = "",
    var active: Boolean = true,
    var createdAt: Long = System.currentTimeMillis(),
    var updatedAt: Long = System.currentTimeMillis()
)


data class PersonnelStats(
    val personnel: PersonnelRecord,
    val minutes: Long,
    val cost: Double,
    val sessions: Int,
    val daysWorked: Int,
    val jobsites: Int,
    val unratedMinutes: Long,
    val currentJobsiteTitle: String?,
    val currentSessionMinutes: Long,
    val jobsiteBreakdown: List<PersonnelJobsiteStats>
) {
    val averageMinutesPerDay: Long get() = if (daysWorked <= 0) 0 else minutes / daysWorked
}


data class PersonnelJobsiteStats(
    val jobsiteId: String,
    val jobsiteCode: String,
    val jobsiteTitle: String,
    val minutes: Long,
    val cost: Double,
    val sessions: Int
)


data class PersonnelAssignment(
    var id: Long = 0,
    var ge360Id: String = "",
    var personnelId: String = "",
    var personnelName: String = "",
    var jobsiteId: String = "",
    var jobsiteCode: String = "",
    var jobsiteTitle: String = "",
    var workDate: String = LocalDate.now().toString(),
    var plannedMinutes: Int = 480,
    var hourlyRate: Double = 0.0,
    var note: String = "",
    var status: String = STATUS_PLANNED,
    var createdAt: Long = System.currentTimeMillis(),
    var updatedAt: Long = System.currentTimeMillis()
) {
    fun plannedCost(): Double = plannedMinutes.coerceAtLeast(0) / 60.0 * hourlyRate.coerceAtLeast(0.0)

    companion object {
        const val STATUS_PLANNED = "Pianificato"
        const val STATUS_CANCELLED = "Annullato"
    }
}


data class PersonnelAssignmentActual(
    val assignment: PersonnelAssignment,
    val actualMinutes: Long,
    val actualCost: Double
) {
    val varianceMinutes: Long get() = actualMinutes - assignment.plannedMinutes
}


data class PersonnelPlanStats(
    val personnel: PersonnelRecord,
    val plannedMinutes: Long,
    val actualMinutes: Long,
    val plannedCost: Double,
    val actualCost: Double,
    val plannedDays: Int,
    val plannedJobsites: Int,
    val overbookedDays: Int,
    val unplannedActualMinutes: Long
) {
    val varianceMinutes: Long get() = actualMinutes - plannedMinutes
    val adherencePct: Int?
        get() = if (plannedMinutes > 0) ((actualMinutes.toDouble() / plannedMinutes.toDouble()) * 100.0).toInt() else null
}
