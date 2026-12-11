package it.edilmilan.ge360.giornata

import java.time.LocalDate

data class CrewPreset(val uuid: String, val name: String, val memberIds: List<String>, val updatedAt: Long)
data class CrewAvailability(val personnelId: String, val date: LocalDate, val capacityMinutes: Int,
                            val reason: String, val updatedAt: Long)
data class CrewDayLoad(val personnelId: String, val plannedMinutes: Long, val capacityMinutes: Int,
                       val jobCount: Int, val availabilityReason: String?) {
    val overCapacity get() = plannedMinutes > capacityMinutes
    val multipleSites get() = jobCount > 1
}
data class CrewBatchRequest(val personnelIds: List<String>, val date: LocalDate, val minutes: Int, val note: String = "")

object CrewPlanningPolicy {
    const val DEFAULT_CAPACITY = 480
    fun validate(request: CrewBatchRequest) {
        require(request.personnelIds.isNotEmpty() && request.personnelIds.all { it.isNotBlank() } &&
            request.personnelIds.distinct().size == request.personnelIds.size) { "Seleziona persone distinte" }
        require(request.minutes in 15..720 && request.minutes % 15 == 0) { "Durata da 15 minuti a 12 ore, a quarti d'ora" }
        require(request.note.length <= 500) { "Indicazione troppo lunga" }
    }
    fun load(id: String, date: LocalDate, assignments: List<PersonnelAssignment>,
             availability: CrewAvailability?): CrewDayLoad {
        require(availability == null || (availability.personnelId == id && availability.date == date))
        val rows = assignments.filter { it.personnelId == id && it.workDate == date.toString() &&
            it.status != PersonnelAssignment.STATUS_CANCELLED }
        return CrewDayLoad(id, rows.sumOf { it.plannedMinutes.toLong() },
            availability?.capacityMinutes ?: DEFAULT_CAPACITY, rows.map { it.jobsiteId }.distinct().size,
            availability?.reason)
    }
    /** Explicit absence is a hard stop; ordinary capacity/multi-site requires review.
     * Date-only assignments cannot prove actual clock-time overlap. */
    fun checkNew(request: CrewBatchRequest, jobsiteId: String, all: List<PersonnelAssignment>,
                 availability: List<CrewAvailability>, confirmWarnings: Boolean) {
        validate(request)
        require(jobsiteId.isNotBlank())
        request.personnelIds.forEach { id ->
            val sameDay = all.filter { it.personnelId == id && it.workDate == request.date.toString() }
            require(sameDay.none { it.jobsiteId == jobsiteId }) { "Assegnazione già presente (anche annullata): modifica l'originale" }
            val current = load(id, request.date, sameDay, availability.singleOrNull { it.personnelId == id && it.date == request.date })
            require(current.capacityMinutes > 0) { "Persona non disponibile" }
            val proposed = current.plannedMinutes + request.minutes
            require(proposed <= 1440) { "Superate 24 ore pianificate" }
            require(confirmWarnings || (proposed <= current.capacityMinutes && current.jobCount == 0)) {
                "Carico oltre disponibilità o più cantieri: verifica e conferma"
            }
        }
    }
}
