package it.edilmilan.ge360

import android.content.Context
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.centrocantiere.*
import it.edilmilan.ge360.galleria.*
import it.edilmilan.ge360.giornata.DailyStore
import it.edilmilan.ge360.preventivi.*
import it.edilmilan.ge360.scanner.*
import it.edilmilan.ge360.spese.FinanceType
import java.time.Instant

internal class ClosingData(context: Context, val id: String) {
    init { require(id.isNotBlank()) }
    val live = LiveJobsite.read(context, id)
    val site = live.site
    val archived = site.status == JobsiteStore.STATUS_ARCHIVED
    val estimates = EstimateStore(context).use { it.forJobsite(id) }
    val docs = DocumentStore(context).use { it.forJobsite(id) }
    val firs = FirStore(context).use { it.forJobsite(id) }
    val photos = GalleryStore(context).use { it.list(id) }
    val attachments = JobsiteArchiveStore(context).use { it.files(id) }
    val memos = JobsiteArchiveStore(context).use { store ->
        JobsiteMemoTypes.ALL.flatMap { store.memos(id, it) }.sortedByDescending { it.createdAt }
    }
    val notes = JobsiteWorkflowStore(context).use { it.notes(id) }
    val tasks = JobsiteWorkflowStore(context).use { it.tasks(id) }.filter { it.status != WorkflowStatuses.NOT_NEEDED }
    val closure = if (!archived) null else JobsiteWorkflowStore(context).use { store ->
        store.eventsInRange(id, 0, Long.MAX_VALUE).lastOrNull { it.eventType == "JOBSITE_ARCHIVED" }
    }
    val sessions = DailyStore(context).use { it.sessionsForJobsite(id) }
    val report = JobsiteFinalReport(live.board, sessions.mapNotNull { LiveRules.date(it.workDate) }.minOrNull(),
        closure?.let { Instant.ofEpochMilli(it.createdAt).atZone(LiveJobsite.zone).toLocalDate() },
        JobsiteFinalReport.date(site.startDate), JobsiteFinalReport.date(site.targetEndDate))
    val crew = sessions.filterNot { it.isRunning() }.groupBy { it.collaborator }.map { (name, shifts) ->
        val minutes = shifts.sumOf { it.durationMinutes() }
        "$name · ${minutes / 60} h ${minutes % 60} min"
    }
    val checks = JobsiteClosingCheck.rows(tasks.size,
        tasks.filter { it.status != WorkflowStatuses.DONE }.map { it.title },
        photos.count { it.phase == GalleryPhases.AFTER && GalleryArchive(context).readable(it.localUri) },
        tasks.any { Regex("demol|smalt|macerie|rifiut", RegexOption.IGNORE_CASE)
            .containsMatchIn("${it.phase} ${it.title} ${it.detail}") },
        firs.size, FirStore(context).use { it.summary(id).open }, live.board.remaining,
        live.quote?.let {
            live.changes.count { change -> !change.accepted && estimates.none { doc ->
                doc.ge360Id == change.id && doc.status in setOf(EstimateStatuses.REJECTED, EstimateStatuses.EXPIRED)
            } }
        }, unresolvedSiteDocuments(docs, live.receipts.filterValues { it.type == FinanceType.EXPENSE }.keys))
}
