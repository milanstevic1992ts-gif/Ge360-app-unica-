package it.edilmilan.ge360.agenda

import it.edilmilan.ge360.core.common.ui.GeSheetBuilder
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import it.edilmilan.ge360.attrezzi.WorkPreparationActivity
import it.edilmilan.ge360.attrezzi.MaterialEvidenceActivityV13
import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.cantieri.JobsiteProgressActivity
import it.edilmilan.ge360.centrocantiere.JobsiteTaskPlanActivity
import it.edilmilan.ge360.cantieri.ProgressFinishAssessment
import java.time.temporal.ChronoUnit
import it.edilmilan.ge360.core.common.Ge360Contracts
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import it.edilmilan.ge360.giornata.DailyStore
import it.edilmilan.ge360.giornata.PersonnelAssignment
import it.edilmilan.ge360.giornata.PersonnelRecord
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.math.roundToInt

/** Weekly field planner. Canonical assignments are stored ONLY by DailyStore. */
class WeeklySitePlannerActivity : AppCompatActivity() {
    private var monday = WeeklySitePlanner.mondayOf(LocalDate.now())
    private val contextJobsiteId by lazy {
        intent.getStringExtra(Ge360Contracts.EXTRA_JOBSITE_ID).orEmpty()
    }
    private var snapshot: WeeklyPlannerSnapshot? = null
    private lateinit var items: LinearLayout
    private var requestNumber = 0
    private val shortDate = DateTimeFormatter.ofPattern("EEE dd MMM", Locale.ITALY)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(buildScreen())
    }

    override fun onResume() {
        super.onResume()
        reload()
    }

    override fun onDestroy() {
        requestNumber++
        super.onDestroy()
    }

    private fun buildScreen(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(15), dp(15), dp(15), dp(12))
            setBackgroundColor(Ge360Brand.Background)
        }
        root.addView(TextView(this).apply {
            text = "‹  GE360 · ORGANIZZAZIONE"
            textSize = 12f
            setTextColor(Ge360Brand.PrimaryDark)
            isClickable = true
            isFocusable = true
            setPadding(0, 0, 0, dp(13))
            setOnClickListener { finish() }
        })
        root.addView(TextView(this).apply {
            text = "Settimana cantieri"
            textSize = 26f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Ge360Brand.ForestDark)
        })
        root.addView(TextView(this).apply {
            text = "Squadra, appuntamenti, lavorazioni e materiali. Senza duplicare le informazioni."
            textSize = 12f
            setTextColor(Ge360Brand.TextSecondary)
            setPadding(0, dp(4), 0, dp(10))
        })
        val nav = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(
            "‹" to { move(-1L) },
            "Questa settimana" to { monday = WeeklySitePlanner.mondayOf(LocalDate.now()); reload() },
            "›" to { move(1L) }
        ).forEach { (text, callback) ->
            nav.addView(MaterialButton(this).apply {
                this.text = text
                isAllCaps = false
                textSize = 12f
                setOnClickListener { callback() }
            }, LinearLayout.LayoutParams(0, dp(47), if (text == "Questa settimana") 2f else 1f))
        }
        root.addView(nav)
        root.addView(geSecondaryButton("Squadre e disponibilità") { startActivity(Intent(this, CrewPlannerActivity::class.java)) })
        root.addView(geSecondaryButton("Calendario lavorazioni") {
            startActivity(Intent(this, OperationsPlanningActivity::class.java).putExtra(Ge360Contracts.EXTRA_JOBSITE_ID, contextJobsiteId))
        })
        items = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(24))
        }
        root.addView(ScrollView(this).apply {
            clipToPadding = false
            addView(items)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return root
    }

    private fun move(weeks: Long) {
        monday = monday.plusWeeks(weeks)
        reload()
    }

    private fun reload() {
        val request = ++requestNumber
        val anchor = monday
        snapshot = null
        items.removeAllViews()
        items.addView(hint("Caricamento pianificazione e materiali…"))
        thread(name = "ge360-weekly-planner", isDaemon = true) {
            val result = runCatching { WeeklySitePlanner.load(applicationContext, anchor) }
            runOnUiThread {
                if (isFinishing || isDestroyed || request != requestNumber) return@runOnUiThread
                result.onSuccess { snapshot = it; render(it) }
                    .onFailure {
                        items.removeAllViews()
                        items.addView(hint("Pianificazione non leggibile. Non è stato modificato alcun dato."))
                    }
            }
        }
    }

    private fun render(model: WeeklyPlannerSnapshot) {
        items.removeAllViews()
        items.addView(header("DAL " + monday.format(shortDate) + " AL " +
            monday.plusDays(6).format(shortDate)))
        val warnings = model.warnings
        // Current factual signals are independent of the historical/future week selected.
        val isCurrentWeek = model.monday == WeeklySitePlanner.mondayOf(LocalDate.now())
        val assessed = model.jobs.map { state ->
            val currentWeekLabor = if (isCurrentWeek) model.execution?.byJob?.get(state.job.ge360Id) else null
            state to JobsiteDelaySignals.evaluate(state, laborThisWeek = currentWeekLabor)
        }
            .sortedWith(compareBy<Pair<WeeklyJobHealth, JobsiteDelayAssessment>> { it.second.level.order }
                .thenBy { it.first.job.displayTitle() })
        val assessedByJob = assessed.associate { it.first.job.ge360Id to it.second }
        val plannedHours = model.days.flatMap { it.assignments }.sumOf { it.plannedMinutes } / 60.0
        items.addView(info(
            model.assignmentCount.toString() + " assegnazioni · " +
                String.format(Locale.ITALY, "%.1f", plannedHours) + " ore previste",
            model.appointmentCount.toString() + " appuntamenti · " +
                model.openIssues + " cantieri da verificare · " +
                model.conflicts.size + " sovrapposizioni"
        ))
        items.addView(header("SEGNALI DI RITARDO · STATO ATTUALE"))
        val critical = assessed.count { it.second.level == JobsiteDelayAssessment.Level.OVERDUE }
        val high = assessed.count { it.second.level == JobsiteDelayAssessment.Level.HIGH }
        val incomplete = assessed.count { it.second.missingEvidence.size > 1 }
        items.addView(info(
            critical.toString() + " fini previste superate · " + high +
                " attenzioni alte · " + incomplete + " con dati da completare",
            "Analisi di oggi, anche se stai navigando un'altra settimana. Non è una previsione di data o una probabilità."
        ))
        if (assessed.isEmpty()) items.addView(hint(
            "Nessun cantiere attivo da analizzare. Consulta la scheda Cantieri."
        ))
        val urgent = assessed.filter { it.second.level in setOf(
            JobsiteDelayAssessment.Level.OVERDUE, JobsiteDelayAssessment.Level.HIGH,
            JobsiteDelayAssessment.Level.ATTENTION
        ) }
        urgent.take(5).forEach { (state, alert) ->
            items.addView(rowCard(
                state.job.displayTitle() + " · " + alert.level.title,
                alert.reasons.take(2).joinToString(" · ").ifBlank { "Dati da verificare" } +
                    "\nProssima azione: " + alert.suggestedAction,
                if (alert.level == JobsiteDelayAssessment.Level.OVERDUE) 0xFFFFE7DD.toInt()
                else 0xFFFFF2E9.toInt(),
                onOpen = { openJobsite(state.job) }
            ))
        }
        if (urgent.size > 5) items.addView(hint(
            "Altri " + (urgent.size - 5) + " cantieri con segnali da verificare: vedi le schede sotto."
        ))
        if (urgent.isEmpty() && assessed.isNotEmpty()) items.addView(hint(
            "Nessuna scadenza superata o criticità alta nota. Non significa che la data di consegna sia garantita."
        ))
        val comparison = model.execution
        if (comparison == null) {
            items.addView(hint("Confronto delle ore non disponibile. Consulta il registro Giornata."))
        } else {
            items.addView(header("PROGRAMMATO / REGISTRATO"))
            items.addView(info(
                "Settimana: " + hours(comparison.plannedMinutes) + " previste · " +
                    hours(comparison.recordedMinutes) + " registrate finora",
                if (comparison.completedDays == 0) "Nessuna giornata conclusa da confrontare."
                else "Giornate passate: " + hours(comparison.closedPlannedMinutes) +
                    " previste · " + hours(comparison.closedRecordedMinutes) + " registrate" +
                    (if (comparison.daily.any { it.incompleteTimers > 0 })
                        " · timer storici aperti: scostamento non definitivo"
                     else " · differenza " + signedHours(comparison.closedVariance))
            ))
            if (comparison.unplannedMinutes > 0L) items.addView(hint(
                "⚠ " + hours(comparison.unplannedMinutes) +
                    " registrate senza assegnazione corrispondente. Controlla il registro prima di correggere il piano."
            ))
            if (comparison.runningTimers > 0) items.addView(hint(
                comparison.runningTimers.toString() +
                    " timer ancora aperti: i valori registrati possono aumentare."
            ))
            items.addView(hint(
                "La differenza riguarda le ore annotate nei timer, non la produttività. " +
                    "Un'assenza di timbratura non prova che il lavoro non sia stato eseguito."
            ))
        }

        if (model.people.isEmpty()) items.addView(hint(
            "Nessun collaboratore attivo registrato. Aggiungilo nella sezione Collaboratori/Giornata."
        ))
        if (model.jobs.isEmpty()) items.addView(hint(
            "Nessun cantiere operativo. Le note e gli appuntamenti restano comunque accessibili."
        ))
        warnings.forEach { items.addView(hint("Attenzione: " + it)) }

        model.days.forEach { day -> renderDay(day, model) }

        items.addView(header("PREPARAZIONE CANTIERI"))
        val relevantJobs = assessed.map { it.first }
        relevantJobs.forEach { state ->
            val risk = assessedByJob[state.job.ge360Id]
            val details = buildString {
                if (risk != null) {
                    append("SCADENZA: ").append(risk.level.title)
                    val keyReasons = risk.reasons.filterNot { it.startsWith("Avanzamento registrato:") }
                    if (keyReasons.isNotEmpty()) append(" · ").append(keyReasons.take(3).joinToString(" · "))
                    append("\nCosa fare: ").append(risk.suggestedAction)
                    if (risk.missingEvidence.size > 1) {
                        append("\nDati mancanti: ")
                            .append(risk.missingEvidence.take(2).joinToString("; "))
                    }
                    append("\n")
                }
                append(state.openWork).append(" lavorazioni aperte")
                append(" · ").append(state.doneWork).append(" completate (stato attuale)")
                state.progressPercent?.let { append(" · avanzamento attuale ").append(it).append("%") }
                state.finishScenarios?.let { forecast ->
                    append("\nScenari completamento: ").append(forecast.quality)
                    if (!forecast.canShowDates) {
                        append("\n").append(forecast.reasons.firstOrNull().orEmpty())
                    } else {
                        forecast.scenarios.forEach { scenario ->
                            val targetGap = forecast.targetEnd?.let { due ->
                                val days = ChronoUnit.DAYS.between(due, scenario.date)
                                if (days > 0L) " (+" + days + " gg rispetto al previsto)"
                                else if (days < 0L) " (" + (-days) + " gg prima del previsto)"
                                else " (come data prevista)"
                            }.orEmpty()
                            append("\n").append(scenario.label).append(": ")
                                .append(scenario.date).append(targetGap)
                        }
                        if (forecast.state == ProgressFinishAssessment.State.READY_WITH_BLOCKERS) {
                            append("\n⚠ Scenari condizionati allo sblocco di materiali/lavorazioni.")
                        }
                        append("\nDate teoriche del 100% fisico, non date di consegna.")
                    }
                }
                state.taskSchedule?.let { plan ->
                    append("\nPiano lavorazioni: ").append(plan.scheduled).append("/")
                        .append(plan.active).append(" attività con data teorica")
                    if (plan.possibleFinish != null) append(
                        "\nFine ipotetica sequenza attività: "
                    ).append(plan.possibleFinish).append(" (senza capacità squadra)")
                    else if (plan.problems.isNotEmpty()) append("\nPiano: ")
                        .append(plan.problems.take(2).joinToString("; "))
                }
                state.progressHistory?.let { trend ->
                    append("\nStorico: ").append(trend.observations).append(" rilevazioni · ")
                        .append(trend.observedDays).append(" giorni osservati")
                    val deltaPoints = trend.deltaPoints
                    if (deltaPoints != null) append(" · ")
                        .append(if (deltaPoints > 0) "+" else "")
                        .append(deltaPoints).append(" punti (non previsione)")
                }
                model.execution?.byJob?.get(state.job.ge360Id)?.let { labor ->
                    append("\nOre settimana: ").append(hours(labor.plannedMinutes))
                        .append(" previste · ").append(hours(labor.recordedMinutes))
                        .append(" registrate")
                    if (labor.closedPlannedMinutes > 0 || labor.closedRecordedMinutes > 0) {
                        append("\nGiornate passate: ").append(hours(labor.closedPlannedMinutes))
                            .append(" pianificate · ").append(hours(labor.closedRecordedMinutes))
                            .append(" registrate")
                    }
                }
                if (state.blockedWork > 0) append(" · ").append(state.blockedWork).append(" bloccate")
                if (state.resources == null) append(" · materiali non disponibili")
                else {
                    append(" · ").append(state.resources.missing).append(" materiali mancanti")
                    append(" · ").append(state.resources.openRequests).append(" richieste aperte")
                    append(" · ").append(state.resources.toBring).append(" da preparare")
                }
            }
            items.addView(rowCard(
                state.job.displayTitle(),
                details,
                if (risk?.level == JobsiteDelayAssessment.Level.OVERDUE) 0xFFFFE7DD.toInt()
                else if (risk?.isActionable == true) 0xFFFFF2E9.toInt()
                else Ge360Brand.Surface,
                onOpen = { openJobsite(state.job) },
                secondaryLabel = "Piano lavorazioni",
                onSecondary = { openTaskPlan(state.job) },
                tertiaryLabel = "Fasi / materiali",
                onTertiary = { chooseModules(state.job) }
            ))
        }
        items.addView(hint(
            "Le mancanze materiali non hanno una data di consegna implicita. Apri Preparazione lavoro per aggiornare la fonte."
        ))
    }

    private fun renderDay(day: WeeklyPlannerDay, model: WeeklyPlannerSnapshot) {
        items.addView(header(day.date.format(shortDate).replaceFirstChar { it.uppercase() }))
        model.execution?.daily?.firstOrNull { it.date == day.date }?.let { audit ->
            val status = when {
                day.date.isAfter(LocalDate.now()) -> "da eseguire"
                day.date == LocalDate.now() -> "in corso / parziale"
                audit.incompleteTimers > 0 -> "timer aperti da verificare"
                else -> "giornata conclusa"
            }
            items.addView(hint(
                "Ore: " + hours(audit.plannedMinutes) + " previste · " +
                    hours(audit.recordedMinutes) + " registrate · " + status +
                    (if (audit.unplannedMinutes > 0L) " · " + hours(audit.unplannedMinutes) + " senza piano" else "")
            ))
        }
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(MaterialButton(this).apply {
            text = "＋ Assegna squadra"
            isAllCaps = false
            textSize = 12f
            isEnabled = model.people.isNotEmpty() && model.jobs.isNotEmpty()
            setOnClickListener { assignmentDialog(day.date, model) }
        }, LinearLayout.LayoutParams(0, dp(48), 1f))
        actions.addView(MaterialButton(this).apply {
            text = "＋ Sopralluogo"
            isAllCaps = false
            textSize = 12f
            setOnClickListener { createVisit(day.date) }
        }, LinearLayout.LayoutParams(0, dp(48), 1f))
        items.addView(actions)

        if (day.assignments.isEmpty() && day.agenda.isEmpty() && day.deadlines.isEmpty()) {
            items.addView(hint("Giornata libera: nessun impegno pianificato."))
        }
        day.conflicts.forEach { problem ->
            val person = model.people.firstOrNull { it.ge360Id == problem.personId }?.name
                ?: "Collaboratore"
            items.addView(hint(
                "⚠ " + person + ": " + (problem.plannedMinutes / 60.0) +
                    " ore su " + problem.differentJobs + " cantieri. Verifica le sovrapposizioni."
            ))
        }
        day.assignments.forEach { assignment ->
            items.addView(rowCard(
                assignment.personnelName + " · " + assignment.jobsiteTitle,
                String.format(Locale.ITALY, "%.1f h", assignment.plannedMinutes / 60.0) +
                    " previste · " + assignment.note.ifBlank { "tocca per modificare" },
                Ge360Brand.Surface, onOpen = {
                    assignmentDialog(day.date, model, assignment)
                }
            ))
        }
        day.agenda.sortedBy { it.at }.forEach { occurrence ->
            val entry = occurrence.entry
            items.addView(rowCard(
                if (entry.scope == AgendaEntry.PRIVATE) "Impegno privato" else entry.title,
                (if (entry.kind == AgendaEntry.EVENT) "Appuntamento" else "Attività") +
                    " · " + SimpleDateFormat("HH:mm", Locale.ITALY).format(Date(occurrence.at)),
                Ge360Brand.Surface, onOpen = {
                    startActivity(Intent(this, AgendaActivity::class.java)
                        .putExtra(AgendaActivity.EXTRA_EDIT_ENTRY_ID, entry.id))
                }
            ))
        }
        day.deadlines.forEach { source ->
            items.addView(rowCard(source.title,
                source.subtitle + " · scadenza senza orario", Ge360Brand.Surface,
                onOpen = { openSource(source) }
            ))
        }
    }

    private fun assignmentDialog(date: LocalDate, model: WeeklyPlannerSnapshot, existing: PersonnelAssignment? = null) {
        val people = model.people.filter { it.ge360Id.isNotBlank() }
        val jobs = model.jobs.map { it.job }.filter { it.ge360Id.isNotBlank() }
        if (people.isEmpty() || jobs.isEmpty()) {
            toast("Servono almeno una persona attiva e un cantiere valido")
            return
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
        }
        box.addView(hint(date.format(shortDate)))
        val personSpinner = Spinner(this)
        personSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item,
            people.map { it.name })
        val jobSpinner = Spinner(this)
        jobSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item,
            jobs.map { it.code + " · " + it.displayTitle() })
        val personIdx = people.indexOfFirst { it.ge360Id == existing?.personnelId }
        val defaultJob = existing?.jobsiteId ?: contextJobsiteId
        val jobIdx = jobs.indexOfFirst { it.ge360Id == defaultJob }
        if (personIdx >= 0) personSpinner.setSelection(personIdx)
        if (jobIdx >= 0) jobSpinner.setSelection(jobIdx)
        if (existing != null) {
            personSpinner.isEnabled = false
            jobSpinner.isEnabled = false
        }
        box.addView(hint("Collaboratore"))
        box.addView(personSpinner)
        box.addView(hint("Cantiere"))
        box.addView(jobSpinner)
        val hours = EditText(this).apply {
            hint = "Ore previste (es. 8 oppure 4,5)"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(if (existing == null) "8" else String.format(Locale.ITALY, "%.2f", existing.plannedMinutes / 60.0))
        }
        box.addView(hours)
        val note = EditText(this).apply {
            hint = "Lavorazione o indicazione (facoltativo)"
            minLines = 2
            setText(existing?.note.orEmpty())
        }
        box.addView(note)
        val dialog = GeSheetBuilder(this)
            .setTitle(if (existing == null) "Assegna squadra" else "Modifica ore / istruzioni")
            .setView(ScrollView(this).apply { addView(box) })
            .setNegativeButton("Annulla", null)
            .setPositiveButton("Salva", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val person = people[personSpinner.selectedItemPosition.coerceIn(0, people.lastIndex)]
                val job = jobs[jobSpinner.selectedItemPosition.coerceIn(0, jobs.lastIndex)]
                val parsedHours = hours.text.toString().replace(',', '.').toDoubleOrNull()
                if (parsedHours == null || parsedHours !in 0.25..12.0) {
                    hours.error = "Inserisci fra 0,25 e 12 ore"
                    return@setOnClickListener
                }
                val minutes = (parsedHours * 60).roundToInt()
                val plan = (existing ?: PersonnelAssignment()).copy(
                    personnelId = person.ge360Id,
                    personnelName = person.name,
                    jobsiteId = job.ge360Id,
                    jobsiteCode = job.code,
                    jobsiteTitle = job.displayTitle(),
                    workDate = date.toString(),
                    plannedMinutes = minutes,
                    hourlyRate = person.hourlyRate,
                    note = note.text.toString().trim(),
                    status = PersonnelAssignment.STATUS_PLANNED
                )
                // Read fresh data, rather than relying on a possibly stale week snapshot.
                val store = DailyStore(applicationContext)
                val currentDay: List<PersonnelAssignment>
                val duplicate: PersonnelAssignment?
                try {
                    currentDay = store.assignments(date, date)
                    duplicate = store.assignmentFor(plan.personnelId, plan.jobsiteId, plan.workDate)
                } finally { store.close() }
                if (existing == null && duplicate != null) {
                    toast("Assegnazione già presente: apri quella riga per modificarla.")
                    return@setOnClickListener
                }
                val proposed = currentDay.filter { it.ge360Id != existing?.ge360Id } + plan
                val conflict = WeeklySitePlanner.findConflicts(proposed)
                    .firstOrNull { it.personId == person.ge360Id }
                val savePlan = {
                    val writer = DailyStore(applicationContext)
                    runCatching {
                        writer.saveAssignment(plan)
                    }.onSuccess {
                        dialog.dismiss()
                        reload()
                    }.onFailure { toast(it.message ?: "Salvataggio non riuscito") }
                    writer.close()
                }
                if (conflict != null) {
                    AlertDialog.Builder(this@WeeklySitePlannerActivity)
                        .setTitle("Possibile sovrapposizione")
                        .setMessage(person.name + " risulta pianificato per " +
                            String.format(Locale.ITALY, "%.1f", conflict.plannedMinutes / 60.0) +
                            " ore su " + conflict.differentJobs +
                            " cantieri nello stesso giorno. Confermi l'assegnazione?")
                        .setNegativeButton("Rivedi", null)
                        .setPositiveButton("Conferma comunque") { _, _ -> savePlan() }
                        .show()
                } else savePlan()
            }
        }
        dialog.show()
    }

    private fun createVisit(date: LocalDate) {
        val at = date.atTime(9, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        startActivity(Intent(this, AgendaActivity::class.java).apply {
            putExtra(AgendaActivity.EXTRA_CREATE_KIND, AgendaEntry.EVENT)
            putExtra(AgendaActivity.EXTRA_INITIAL_DUE_AT, at)
            if (contextJobsiteId.isNotBlank()) putExtra(Ge360Contracts.EXTRA_JOBSITE_ID, contextJobsiteId)
        })
    }

    private fun openJobsite(job: JobsiteRecord) {
        val intent = Intent(Ge360Contracts.ACTION_OPEN_JOBSITE).apply {
            setPackage(packageName)
            putExtra(Ge360Contracts.EXTRA_JOBSITE_ID, job.ge360Id)
        }
        if (intent.resolveActivity(packageManager) != null) startActivity(intent)
        else toast("Centro Cantiere non disponibile")
    }

    private fun openTaskPlan(job: JobsiteRecord) {
        startActivity(Intent(this, JobsiteTaskPlanActivity::class.java)
            .putExtra(Ge360Contracts.EXTRA_JOBSITE_ID, job.ge360Id))
    }

    private fun openProgress(job: JobsiteRecord) {
        startActivity(Intent(this, JobsiteProgressActivity::class.java)
            .putExtra(JobsiteProgressActivity.EXTRA_JOB_ID, job.ge360Id))
    }

    private fun chooseModules(job: JobsiteRecord) {
        AlertDialog.Builder(this)
            .setTitle("Materiali · " + job.displayTitle())
            .setItems(arrayOf("Avanzamento & scenari", "Prepara materiali", "Confronta previsti / consumati")) { _, choice ->
                when (choice) {
                    0 -> openProgress(job)
                    1 -> openMaterials(job)
                    else -> openMaterialEvidence(job)
                }
            }
            .setNegativeButton("Annulla", null)
            .show()
    }

    private fun openMaterialEvidence(job: JobsiteRecord) {
        startActivity(Intent(this, MaterialEvidenceActivityV13::class.java)
            .putExtra(Ge360Contracts.EXTRA_JOBSITE_ID, job.ge360Id))
    }

    private fun openMaterials(job: JobsiteRecord) {
        startActivity(Intent(this, WorkPreparationActivity::class.java)
            .putExtra(Ge360Contracts.EXTRA_JOBSITE_ID, job.ge360Id))
    }

    private fun openSource(source: AgendaSourceDeadline) {
        val destination = if (source.sourceType == AgendaSourceDeadline.CLIENT_FACT) {
            Intent().setClassName(packageName, "it.edilmilan.ge360.clienti.ClientsActivity")
                .putExtra(Ge360Contracts.EXTRA_CLIENT_ID, source.clientGe360Id)
        } else if (source.jobsiteGe360Id.isNotBlank()) {
            Intent(Ge360Contracts.ACTION_OPEN_JOBSITE).apply {
                setPackage(packageName)
                putExtra(Ge360Contracts.EXTRA_JOBSITE_ID, source.jobsiteGe360Id)
            }
        } else {
            Intent().setClassName(packageName, "it.edilmilan.ge360.MainActivity")
        }
        if (destination.resolveActivity(packageManager) != null) startActivity(destination)
        else toast("Scheda originale non disponibile")
    }

    private fun rowCard(
        title: String, detail: String, background: Int, onOpen: () -> Unit,
        secondaryLabel: String? = null, onSecondary: (() -> Unit)? = null,
        tertiaryLabel: String? = null, onTertiary: (() -> Unit)? = null
    ): View {
        val card = MaterialCardView(this).apply {
            radius = dp(16).toFloat()
            strokeColor = Ge360Brand.Border
            strokeWidth = dp(1)
            setCardBackgroundColor(background)
            isClickable = true
            isFocusable = true
            setOnClickListener { onOpen() }
        }
        card.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), dp(12), dp(13), dp(12))
            addView(TextView(this@WeeklySitePlannerActivity).apply {
                text = title
                textSize = 14.5f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(Ge360Brand.ForestDark)
            })
            addView(TextView(this@WeeklySitePlannerActivity).apply {
                text = detail
                textSize = 12f
                setTextColor(Ge360Brand.TextSecondary)
                setPadding(0, dp(4), 0, 0)
            })
            if (secondaryLabel != null && onSecondary != null) {
                addView(MaterialButton(this@WeeklySitePlannerActivity).apply {
                    text = secondaryLabel
                    isAllCaps = false
                    textSize = 12f
                    setOnClickListener { onSecondary() }
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))
            }
            if (tertiaryLabel != null && onTertiary != null) {
                addView(MaterialButton(this@WeeklySitePlannerActivity).apply {
                    text = tertiaryLabel
                    isAllCaps = false
                    textSize = 12f
                    setOnClickListener { onTertiary() }
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))
            }
        })
        card.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) }
        return card
    }

    private fun header(text: String): View = TextView(this).apply {
        this.text = text
        textSize = 13f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(Ge360Brand.PrimaryDark)
        setPadding(0, dp(12), 0, dp(7))
    }

    private fun info(title: String, detail: String): View = TextView(this).apply {
        text = title + "\n" + detail
        textSize = 13f
        setTextColor(Ge360Brand.ForestDark)
        setPadding(dp(13), dp(12), dp(13), dp(12))
        setBackgroundColor(Ge360Brand.Surface)
    }

    private fun hint(label: String): View = TextView(this).apply {
        text = label
        textSize = 12f
        setTextColor(Ge360Brand.TextSecondary)
        setPadding(dp(10), dp(9), dp(10), dp(9))
    }

    private fun hours(minutes: Long): String =
        String.format(Locale.ITALY, "%.1f h", minutes / 60.0)

    private fun signedHours(minutes: Long): String =
        (if (minutes > 0L) "+" else "") + hours(minutes)

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    private fun dp(v: Int): Int = (resources.displayMetrics.density * v).toInt()
}
