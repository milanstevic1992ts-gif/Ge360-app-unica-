package it.edilmilan.ge360

import android.content.Context
import it.edilmilan.ge360.agenda.AgendaDayPlan
import it.edilmilan.ge360.agenda.AgendaSourceProjection
import it.edilmilan.ge360.agenda.AgendaStore
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Legge gli archivi per [TalkAnswers]. Sola lettura, mai sul thread principale. */
internal object TalkReader {
    fun answer(context: Context, question: TalkAnswers.Question): String = when (question) {
        TalkAnswers.Question.TODAY -> day(context, 0)
        TalkAnswers.Question.TOMORROW -> day(context, 1)
        TalkAnswers.Question.DEADLINES -> {
            val loaded = ServerReports.read(context, "/api/v1/obligations?days=120")
            TalkAnswers.deadlines(Obligations.parse(loaded.json), if (loaded.offline) date(loaded.at) else null)
        }
        TalkAnswers.Question.CLIENTS -> ClientOutlookReader.alerts(context, 5).let { found ->
            TalkAnswers.clients(found.rows.map { it.name to it.risk.title }, found.others, found.complete)
        }
    }

    /** Agenda e lavorazioni insieme: la stessa lavorazione, presente in tutte e due, conta una volta. */
    private fun day(context: Context, offset: Long): String {
        val today = LocalDate.now()
        val target = today.plusDays(offset)
        var partial = false
        val notes = runCatching { AgendaStore(context).list() }.onFailure { partial = true }.getOrDefault(emptyList())
        val external = runCatching { AgendaSourceProjection.read(context) }.onFailure { partial = true }.getOrNull()
        if (external?.warnings?.isNotEmpty() == true) partial = true
        val plan = AgendaDayPlan.build(notes, external?.deadlines.orEmpty())
        val work = runCatching { JarvisOperationsReader.read(context, today) }.onFailure { partial = true }.getOrNull()
        if (work?.summary?.warnings?.isNotEmpty() == true) partial = true
        val onDay = work?.summary?.let { if (offset == 0L) it.due else it.tomorrow }.orEmpty().filter { it.task.occursOn(target) }
        val workKeys = onDay.map { "job-task:" + it.task.taskUuid }.toSet()
        val agenda = (plan.overdue + plan.today + plan.upcoming).filter { it.at > 0 && date(it.at) == target && it.key !in workKeys }
        val items = agenda.map { TalkAnswers.Item(it.title, if (it.source != null) it.description else "", if (it.dateOnly) 0L else it.at) } +
            onDay.map { TalkAnswers.Item(it.task.title, it.site.label) }
        val late = if (offset != 0L) 0 else plan.overdue.count { date(it.at).isBefore(today) && it.key !in workKeys }
        return TalkAnswers.day(if (offset == 0L) "Oggi" else "Domani", items, late, partial)
    }

    private fun date(at: Long): LocalDate = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate()
}
