package it.edilmilan.ge360

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import it.edilmilan.ge360.cantieri.JobsiteMilestone
import it.edilmilan.ge360.cantieri.JobsiteProgressItem
import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.centrocantiere.JobsiteWorkflowStore
import it.edilmilan.ge360.centrocantiere.WorkPhaseRules
import it.edilmilan.ge360.centrocantiere.WorkflowStatuses
import it.edilmilan.ge360.core.common.economy.EconomicEngine as Money
import it.edilmilan.ge360.preventivi.EstimatePaymentPlan
import it.edilmilan.ge360.preventivi.EstimateRecord
import it.edilmilan.ge360.core.common.JobsiteFlow
import java.time.Instant
import java.time.LocalDate
import java.util.Locale

/** Collega le rate del preventivo accettato all'avanzamento del cantiere. */
internal object PaymentRatesSync {
    private const val CHANNEL_ID = "payment_rates"
    private const val NOTIFICATION_BASE = 58_000
    private val closed = setOf(JobsiteStore.STATUS_ARCHIVED, JobsiteStore.STATUS_COMPLETED)

    fun rates(estimate: EstimateRecord, start: LocalDate, workingDays: Int, others: Boolean = false): List<PaymentRates.Rate> {
        val plan = EstimatePaymentPlan.rates(estimate)
        val cents = plan.map { it.amount?.movePointRight(2)?.toLong() ?: 0L }
        return PaymentRates.build(estimate.ge360Id, estimate.number, plan.map { it.percent }, cents, start, workingDays, others)
    }

    /** Crea le rate che mancano. Quelle gia' presenti (anche chieste o pagate) non si toccano. */
    fun create(context: Context, job: JobsiteRecord, estimate: EstimateRecord, start: LocalDate, workingDays: Int): Int =
        JobsiteStore(context).use { store ->
            val existing = store.milestones(job.ge360Id)
            val ids = existing.map { it.ge360Id }.toSet()
            val own = rates(estimate, start, workingDays).map { it.key }.toSet()
            rates(estimate, start, workingDays, others = existing.any { it.ge360Id !in own }).filter { it.key !in ids }.onEach { rate ->
                store.saveMilestone(JobsiteMilestone(ge360Id = rate.key, jobsiteId = job.ge360Id, title = rate.title,
                    amount = Money.euros(rate.cents).toDouble(), dueDate = rate.due.toString(), note = rate.note))
            }.size
        }

    /** Le voci del preventivo come righe di avanzamento, pesate sul loro valore. */
    fun createProgress(context: Context, job: JobsiteRecord, estimate: EstimateRecord): Int = JobsiteStore(context).use { store ->
        if (store.progressItems(job.ge360Id).isNotEmpty()) return@use 0
        // Il bagno a corpo si divide nelle sue fasi, cosi' l'avanzamento sale con le spunte della checklist.
        val items = estimate.items.filter { it.included && !it.optional && it.name.isNotBlank() }
            .flatMap { item -> WorkPhaseRules.values(item).map { (task, value) -> Triple(item, task, value) } }
        val weights = PaymentRates.weights(items.map { it.third })
        items.forEachIndexed { index, (item, task, _) ->
            store.saveProgressItem(JobsiteProgressItem(jobsiteId = job.ge360Id,
                phase = item.room.ifBlank { item.section.ifBlank { "Lavorazioni" } }, title = task.title.trim(),
                weight = weights[index], sortOrder = index))
        }
        items.size
    }

    private fun key(title: String) = title.trim().lowercase(Locale.ITALY).replace(Regex("\\s+"), " ")

    fun progress(jobs: JobsiteStore, workflow: JobsiteWorkflowStore, jobsiteId: String): Int? {
        val done = workflow.tasks(jobsiteId).filter { it.status == WorkflowStatuses.DONE }.map { key(it.title) }.toSet()
        return PaymentRates.progress(jobs.progressItems(jobsiteId).map {
            PaymentRates.Work(it.weight, it.progressPercent, key(it.title) in done)
        })
    }

    /** Segna «Da richiedere» le rate che hanno raggiunto la soglia. Restituisce le loro chiavi. */
    fun sync(jobs: JobsiteStore, jobsiteId: String, progress: Int?): Set<String> {
        if (progress == null) return emptySet()
        return jobs.milestones(jobsiteId).filter { row ->
            row.status == JobsiteMilestone.STATUS_PLANNED && PaymentRates.threshold(row.note)?.let { progress >= it } == true
        }.onEach { jobs.setMilestoneStatus(it.id, JobsiteMilestone.STATUS_TO_REQUEST) }.map { it.ge360Id }.toSet()
    }

    /** Controllo serale di tutti i cantieri aperti, con una notifica per cantiere. */
    fun evening(context: Context) {
        val app = context.applicationContext
        val today = SiteDayStore.today()
        JobsiteStore(app).use { jobs ->
            JobsiteWorkflowStore(app).use { workflow ->
                jobs.list().filter { it.status !in closed && it.ge360Id.isNotBlank() }.forEach { job ->
                    val reached = sync(jobs, job.ge360Id, progress(jobs, workflow, job.ge360Id))
                    val lines = jobs.milestones(job.ge360Id).filter { PaymentRates.threshold(it.note) != null }.mapNotNull { row ->
                        PaymentRates.evening(PaymentRates.Open(row.title + " (" + LiveRules.euro(Money.cents(row.amount)) + " + IVA)",
                            row.status == JobsiteMilestone.STATUS_PLANNED, row.status == JobsiteMilestone.STATUS_TO_REQUEST,
                            LiveRules.date(row.dueDate), Instant.ofEpochMilli(row.updatedAt).atZone(SiteDayStore.ZONE).toLocalDate()),
                            row.ge360Id in reached, today)
                    }
                    if (lines.isNotEmpty()) notify(app, job, lines)
                }
            }
        }
    }

    private fun notify(app: Context, job: JobsiteRecord, lines: List<String>) {
        if (!GreetingReminders.canNotify(app)) return
        val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Rate da chiedere", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "La sera, quando l'avanzamento del cantiere permette di chiedere una rata"
            })
        val id = NOTIFICATION_BASE + (job.id % 1000).toInt()
        val open = PendingIntent.getActivity(app, id,
            SmartNavigation.jobsiteIntent(app, SmartNavigation.Route.JOBSITE_HUB, job.ge360Id)
                .putExtra(JobsiteFlow.EXTRA_PAGE, JobsiteFlow.MONEY)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val text = lines.joinToString("\n")
        manager.notify(id, NotificationCompat.Builder(app, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_nav_conti)
            .setContentTitle("Pagamenti · " + job.displayTitle())
            .setContentText(lines.first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(open)
            .build())
    }
}
