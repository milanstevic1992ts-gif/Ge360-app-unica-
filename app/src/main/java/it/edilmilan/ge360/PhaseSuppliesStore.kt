package it.edilmilan.ge360

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import it.edilmilan.ge360.attrezzi.ResourceKind
import it.edilmilan.ge360.attrezzi.ResourceRequest
import it.edilmilan.ge360.attrezzi.ToolsStore
import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.centrocantiere.JobsiteTodoPolicy
import it.edilmilan.ge360.centrocantiere.JobsiteWorkflowStore
import it.edilmilan.ge360.centrocantiere.WorkPhaseRules
import it.edilmilan.ge360.centrocantiere.WorkflowStatuses
import it.edilmilan.ge360.preventivi.EstimateRecord
import it.edilmilan.ge360.preventivi.EstimateStatuses
import it.edilmilan.ge360.preventivi.EstimateStore
import it.edilmilan.ge360.preventivi.RoomLump
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

/** Legge fasi, pacchetti e preventivi del cantiere e mette in lista gli acquisti quando servono. */
internal object PhaseSuppliesStore {
    private const val PREFS = "ge360_phase_supplies"
    private const val KEY_PREPARED = "prepared"
    private const val CHANNEL_ID = "phase_supplies"
    private const val NOTIFICATION_BASE = 59_000
    private const val BULK_ORIGIN = "Preventivo accettato"
    private val closed = setOf(JobsiteStore.STATUS_ARCHIVED, JobsiteStore.STATUS_COMPLETED)
    private val accepted = setOf(EstimateStatuses.ACCEPTED, EstimateStatuses.IN_PROGRESS, EstimateStatuses.COMPLETED)
    private val day = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ITALIAN)

    data class Read(val job: JobsiteRecord, val steps: List<PhaseSupplies.Step>, val requests: List<ResourceRequest>)

    /** Le voci del preventivo come le vede il cantiere: il bagno a corpo e' gia' diviso in fasi. */
    fun planItems(record: EstimateRecord): List<AcceptedJobPlanner.Item> =
        record.items.filter { it.included && !it.optional }.flatMap { item ->
            val tasks = WorkPhaseRules.tasks(item)
            // Ambiente a corpo dal rilievo: i m² di ogni lavoro danno materiali e giorni veri.
            if (RoomLump.isLump(item)) return@flatMap tasks.zip(RoomLump.areas(item)).map { (task, area) ->
                if (area > 0.0) AcceptedJobPlanner.Item(task.phase, task.title, area, "m²", clientTiles = true)
                else AcceptedJobPlanner.Item(task.phase, task.title, 1.0, "corpo", WorkPhaseRules.bathroomDays(task.phase))
            }
            if (tasks.size == 1) listOf(AcceptedJobPlanner.Item(tasks.single().phase, item.name, item.quantity, item.unit,
                // Le piastrelle le compra sempre il cliente: qui si controlla solo che siano arrivate.
                clientTiles = true))
            else tasks.map { AcceptedJobPlanner.Item(it.phase, it.title, 1.0, "corpo", WorkPhaseRules.bathroomDays(it.phase)) }
        }

    fun read(context: Context, jobsiteId: String, today: LocalDate = SiteDayStore.today()): Read {
        val job = JobsiteStore(context).use { it.getByGe360Id(jobsiteId) } ?: error("Cantiere non trovato")
        val phases = JobsiteWorkflowStore(context).use { it.tasks(jobsiteId) }
            .filter { it.status != WorkflowStatuses.NOT_NEEDED && it.phase !in JobsiteTodoPolicy.PHASES }
            .groupBy { it.phase.trim().ifBlank { "Lavorazioni" } }
            .map { (name, tasks) ->
                PhaseSupplies.PhaseInput(name, tasks.mapNotNull { LiveRules.date(it.operationsDate) }.minOrNull(),
                    tasks.mapNotNull { LiveRules.date(it.operationsEndDate) ?: LiveRules.date(it.operationsDate) }.maxOrNull(),
                    tasks.map { it.workPackId }.filter { it.isNotBlank() }.distinct(),
                    done = tasks.all { it.status == WorkflowStatuses.DONE },
                    started = tasks.any { it.status == WorkflowStatuses.IN_PROGRESS || it.status == WorkflowStatuses.DONE })
            }
        val items = EstimateStore(context).use { it.forJobsite(jobsiteId) }.filter { it.status in accepted }.flatMap(::planItems)
        val needs = AcceptedJobPlanner.plan(items, today).materials.groupBy({ it.phase }) {
            PhaseSupplies.Need(it.name, it.quantity, it.unit, it.from, it.client)
        }
        return Read(job, PhaseSupplies.steps(phases, SiteDayStore.packs(context), needs, today),
            ToolsStore(context).use { it.requests(jobsiteId) })
    }

    private fun requestId(jobsiteId: String, phase: String, name: String) =
        UUID.nameUUIDFromBytes("GE360/ACQUISTO/$jobsiteId/${PhaseSupplies.key(phase)}/${PhaseSupplies.key(name)}".toByteArray()).toString()

    /** L'acquisto gia' in lista per questa fase, anche se creato tutto insieme dalla versione vecchia. */
    fun requestFor(read: Read, phase: String, need: PhaseSupplies.Need): ResourceRequest? {
        val id = requestId(read.job.ge360Id, phase, need.name)
        return read.requests.firstOrNull { it.ge360Id == id } ?: read.requests.firstOrNull {
            it.requestedBy == BULK_ORIGIN && PhaseSupplies.key(PhaseSupplies.packName(it.name)) == PhaseSupplies.key(need.name)
        }
    }

    /** Cosa manca da comprare adesso: richieste aperte e acquisti delle fasi vicine. Legge soltanto. */
    fun toBuy(context: Context, read: Read): List<String> {
        val prepared = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet(KEY_PREPARED, emptySet()).orEmpty()
        val open = read.requests.filter { it.status == ResourceRequest.REQUESTED || it.status == "Approvato" }.map { it.name }
        val soon = read.steps.filter { it.moment == PhaseSupplies.Moment.NOW || it.moment == PhaseSupplies.Moment.NEXT }.flatMap { step ->
            step.buy.filter { !it.client && requestFor(read, step.phase, it) == null &&
                requestId(read.job.ge360Id, step.phase, it.name) !in prepared }.map { it.name }
        }
        return (open + soon).filter { it.isNotBlank() }.map(PhaseSupplies::packName).distinctBy(PhaseSupplies::key)
    }

    /** Mette in lista gli acquisti di una fase. Restituisce solo quelli nuovi. */
    fun prepareStep(context: Context, read: Read, step: PhaseSupplies.Step, today: LocalDate, force: Boolean = false): List<PhaseSupplies.Need> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val prepared = prefs.getStringSet(KEY_PREPARED, emptySet()).orEmpty()
        // Quello che hai tolto a mano dalla lista non torna da solo la sera dopo.
        val missing = step.buy.filter { need -> !need.client && requestFor(read, step.phase, need) == null &&
            (force || requestId(read.job.ge360Id, step.phase, need.name) !in prepared) }
        if (missing.isEmpty()) return emptyList()
        ToolsStore(context).use { tools ->
            missing.forEach { need ->
                tools.saveRequest(ResourceRequest(ge360Id = requestId(read.job.ge360Id, step.phase, need.name),
                    jobsiteId = read.job.ge360Id, jobsiteCode = read.job.code, jobsiteTitle = read.job.displayTitle(),
                    kind = ResourceKind.MATERIAL, name = need.name, quantity = need.quantity, unit = need.unit,
                    note = listOfNotNull("Fase: ${step.phase}", step.start?.let { "serve per " + it.format(day) }, need.from).joinToString(" · "),
                    urgent = step.start != null && !step.start.isAfter(today.plusDays(1)), requestedBy = "Preparazione fase"))
            }
        }
        prefs.edit().putStringSet(KEY_PREPARED, prepared + missing.map { requestId(read.job.ge360Id, step.phase, it.name) }).apply()
        return missing
    }

    /** Gli acquisti delle sole fasi vicine. Restituisce le righe per la notifica. */
    fun prepare(context: Context, jobsiteId: String, today: LocalDate = SiteDayStore.today()): List<String> {
        val read = read(context, jobsiteId, today)
        return read.steps.filter { it.moment == PhaseSupplies.Moment.NOW || it.moment == PhaseSupplies.Moment.NEXT }.mapNotNull { step ->
            val bought = prepareStep(context, read, step, today)
            // Le piastrelle del cliente si ricordano una volta, il giorno in cui la fase entra in preparazione.
            val client = step.buy.filter { it.client && step.start?.let(PhaseSupplies::prepareOn) == today }
            PhaseSupplies.notice(step.phase, step.start?.format(day) ?: "in corso", bought, client)
        }
    }

    fun evening(context: Context) {
        val app = context.applicationContext
        val jobs = JobsiteStore(app).use { it.list() }.filter { it.status !in closed && it.ge360Id.isNotBlank() }
        jobs.forEach { job ->
            val lines = runCatching { prepare(app, job.ge360Id) }.getOrDefault(emptyList())
            if (lines.isNotEmpty()) notify(app, job, lines)
        }
    }

    fun setBought(context: Context, request: ResourceRequest, bought: Boolean) = ToolsStore(context).use { tools ->
        val fresh = tools.requests(request.jobsiteId).firstOrNull { it.ge360Id == request.ge360Id } ?: error("Acquisto non più in lista")
        fresh.status = if (bought) "Comprato" else ResourceRequest.REQUESTED
        tools.saveRequest(fresh)
        SiteDayStore.bought(tools, fresh, bought)
    }

    private fun notify(app: Context, job: JobsiteRecord, lines: List<String>) {
        if (!GreetingReminders.canNotify(app)) return
        val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Materiali della prossima fase", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Pochi giorni prima di ogni fase: cosa comprare e cosa controllare"
            })
        val id = NOTIFICATION_BASE + (job.id % 1000).toInt()
        val open = PendingIntent.getActivity(app, id, PhaseSuppliesActivity.launch(app, job.ge360Id)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        manager.notify(id, NotificationCompat.Builder(app, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_site_load)
            .setContentTitle("Prossima fase · " + job.displayTitle())
            .setContentText(lines.first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(lines.joinToString("\n")))
            .setAutoCancel(true)
            .setContentIntent(open)
            .build())
    }
}
