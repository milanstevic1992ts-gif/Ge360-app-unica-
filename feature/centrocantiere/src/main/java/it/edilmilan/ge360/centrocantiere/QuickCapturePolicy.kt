package it.edilmilan.ge360.centrocantiere

import java.time.LocalDate
import java.util.Locale
import java.util.UUID

enum class OperationsCategory(val label: String) {
    WORK("Lavorazione edile"), TRANSPORT("Trasporto materiali"), WASTE("Smaltimento ruderi"),
    PURCHASE("Acquisti"), EQUIPMENT("Attrezzature"), MAINTENANCE("Manutenzione"),
    APPOINTMENT("Appuntamento"), INSPECTION("Sopralluogo"), CALL("Telefonata"),
    ADMIN("Amministrazione"), ESTIMATE("Preventivo"), DOCUMENT("Documenti"),
    TECHNICAL_WAIT("Attesa tecnica"), GENERAL("Generica")
}

data class QuickCaptureRequest(
    val requestUuid: String,
    val siteUuid: String,
    val title: String,
    val date: LocalDate?,
    val category: OperationsCategory = OperationsCategory.GENERAL,
    val description: String = "",
    val endDate: LocalDate? = null,
    val ownerLabel: String = "",
    val details: QuickTaskDetails = QuickTaskDetails()
)

/** Compatible with existing workflow JSON, agenda projection and legacy reminders.
 * A date is a day, not an appointment time. No workPack or cost is inferred. */
object QuickCapturePolicy {
    const val GENERAL_SCOPE = "__ge360_home_general__"
    const val PHASE_PREFIX = "Operazioni · "
    private const val DATE_PREFIX = "dashboard-reminder:"

    fun candidate(request: QuickCaptureRequest, verifiedSiteUuid: String, workType: String): WorkflowTask {
        require(UUID.fromString(request.requestUuid).toString() == request.requestUuid) { "ID richiesta non valido" }
        require(request.siteUuid.isNotBlank() && request.siteUuid == verifiedSiteUuid) { "Cantiere non verificato" }
        OperationsSchedulePolicy.validateSpan(request.date,request.endDate)
        request.details.validate(request.date)
        val title = request.title.trim().replace(Regex("\\s+"), " ")
        require(title.isNotBlank() && title.length <= 180) { "Scrivi un titolo da 1 a 180 caratteri" }
        val owner = request.ownerLabel.trim().replace(Regex("\\s+"), " ")
        require(owner.length <= 120) { "Referente troppo lungo" }
        val detail = request.description.trim()
        require(detail.length <= 2000) { "Descrizione troppo lunga" }
        return WorkflowTask(ge360Id = request.requestUuid, jobsiteId = verifiedSiteUuid,
            workType = workType, templateId = DATE_PREFIX + (request.date?.toString() ?: "persistent"),
            phase = PHASE_PREFIX + request.category.label, title = title, detail = detail, owner = owner,
            source = WorkflowSources.MANUAL, operationsDate = OperationsSchedulePolicy.encode(request.date),
            operationsOriginalDate = OperationsSchedulePolicy.encode(request.date),
            operationsEndDate = request.endDate?.toString(), operationsDetails = if(request.details==QuickTaskDetails()) null else request.details.encode())
    }

    /** Same request may be retried, never overwrite a different task. */
    fun sameRequest(existing: WorkflowTask, candidate: WorkflowTask): Boolean =
        existing.ge360Id == candidate.ge360Id && existing.jobsiteId == candidate.jobsiteId &&
            existing.title == candidate.title && existing.templateId == candidate.templateId &&
            existing.phase == candidate.phase && existing.detail == candidate.detail &&
            existing.operationsEndDate == candidate.operationsEndDate && existing.owner == candidate.owner &&
            QuickTaskDetails.decode(existing.operationsDetails)==QuickTaskDetails.decode(candidate.operationsDetails) &&
            existing.source == WorkflowSources.MANUAL

    fun category(task: WorkflowTask): OperationsCategory? =
        if (task.phase.startsWith(PHASE_PREFIX))
            OperationsCategory.values().firstOrNull { task.phase == PHASE_PREFIX + it.label }
        else null

    /** Suggestions are titles only, from real records of the chosen scope.
     * No status, date, dependency, person or financial fields are copied. */
    fun suggestions(tasks: List<WorkflowTask>, siteUuid: String): List<String> =
        tasks.filter { it.jobsiteId == siteUuid && it.title.isNotBlank() && it.status != WorkflowStatuses.NOT_NEEDED }
            .groupBy { it.title.trim().lowercase(Locale.ROOT) }
            .values.sortedWith(compareByDescending<List<WorkflowTask>> { it.size }
                .thenByDescending { rows -> rows.maxOf { it.updatedAt } }
                .thenBy { it.first().title.lowercase(Locale.ROOT) })
            .take(5).map { rows -> rows.maxByOrNull { it.updatedAt }!!.title.trim() }
}
