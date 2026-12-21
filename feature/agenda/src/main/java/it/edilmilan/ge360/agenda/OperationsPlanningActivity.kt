package it.edilmilan.ge360.agenda

import android.app.DatePickerDialog
import android.content.ClipData
import com.google.android.material.snackbar.Snackbar
import it.edilmilan.ge360.centrocantiere.SmartSchedulingPolicy
import it.edilmilan.ge360.centrocantiere.QuickTaskReferences
import it.edilmilan.ge360.centrocantiere.OperationsSchedulePolicy
import it.edilmilan.ge360.centrocantiere.OperationsWorkflowItem
import android.app.TimePickerDialog
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.Spinner
import android.widget.ArrayAdapter
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton
import it.edilmilan.ge360.centrocantiere.QuickCaptureRequest
import it.edilmilan.ge360.centrocantiere.OperationsQuickTaskDialog
import java.util.UUID
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.centrocantiere.JobsiteWorkflowStore
import it.edilmilan.ge360.centrocantiere.OperationsWorkflowPolicy
import it.edilmilan.ge360.centrocantiere.OperationsExecutionState
import it.edilmilan.ge360.centrocantiere.QuickCapturePolicy
import it.edilmilan.ge360.core.common.Ge360Contracts
import it.edilmilan.ge360.core.common.WorkCalendar
import it.edilmilan.ge360.core.common.ui.*
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.Instant
import java.time.LocalTime
import it.edilmilan.ge360.giornata.DailyStore
import it.edilmilan.ge360.giornata.PersonnelAssignment
import java.util.Locale

/** The calendar of the app: appointments, work, deadlines and crew on one screen.
 * Every record stays in the archive that owns it; nothing is copied here. */
class OperationsPlanningActivity : AppCompatActivity() {
    private data class Snapshot(val rows: List<PlanningRow>, val sites: List<Pair<String,String>>, val warnings: List<String>, val agenda: List<AgendaEntry>, val suggestions: Map<String,List<String>>,
        val deadlines: List<AgendaSourceDeadline>, val assignments: List<PersonnelAssignment>, val contacts: ContactBook)
    private val loader = GeReadLoader<Snapshot>()
    private lateinit var body: LinearLayout
    private lateinit var addButton: ExtendedFloatingActionButton
    private lateinit var scroll: ScrollView
    private var mode = OperationsPeriod.MONTH
    private var anchor = LocalDate.now()
    private var selected: LocalDate? = null
    private var site: String? = null
    private var owner: String? = null
    private var snapshot: Snapshot? = null
    private var busy = false
    private var expanded = mutableSetOf<String>()
    private var allHours = false
    private var focusTask = ""
    private val layers = mutableSetOf<CalendarLayer>()
    private val uiPrefs by lazy { getSharedPreferences("ge360_calendar_ui", MODE_PRIVATE) }
    private val format = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.ITALY)
    private val contextSite by lazy { intent.getStringExtra(Ge360Contracts.EXTRA_JOBSITE_ID).orEmpty() }
    private val contextClient by lazy { intent.getStringExtra(Ge360Contracts.EXTRA_CLIENT_ID).orEmpty() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        site = savedInstanceState?.getString("site") ?: contextSite.ifBlank { null }
        owner = savedInstanceState?.getString("owner")
        mode = savedInstanceState?.getString("mode")?.let { runCatching { OperationsPeriod.valueOf(it) }.getOrNull() } ?: mode
        anchor = savedInstanceState?.getString("anchor")?.let { LocalDate.parse(it) } ?: anchor
        selected = savedInstanceState?.getString("selected")?.let { LocalDate.parse(it) }
        if (savedInstanceState == null) {
            intent.getStringExtra(EXTRA_DAY)?.let { raw -> runCatching { LocalDate.parse(raw) }.getOrNull() }?.let { anchor = it }
            focusTask = intent.getStringExtra(EXTRA_TASK_ID).orEmpty()
            if (mode == OperationsPeriod.MONTH) selected = anchor
        }
        val hidden = uiPrefs.getStringSet("hidden_layers", emptySet()).orEmpty()
        layers += CalendarLayer.values().filter { it.name !in hidden }
        setContentView(geScreen().apply {
            addView(buildScreenHeaderWithSubtitle(this@OperationsPlanningActivity,
                "Calendario", "Appuntamenti, lavori, scadenze e squadra", onBack = { finish() }))
            body = LinearLayout(this@OperationsPlanningActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, 0, 0, dp(88))
            }
            scroll = ScrollView(this@OperationsPlanningActivity).apply { addView(body) }
            addButton = ExtendedFloatingActionButton(this@OperationsPlanningActivity).apply {
                text = "+"
                contentDescription = "Aggiungi lavorazione o appuntamento"
                setOnClickListener { snapshot?.let { create(it) } }
                isEnabled = false
            }
            addView(FrameLayout(this@OperationsPlanningActivity).apply {
                addView(scroll, FrameLayout.LayoutParams(-1,-1))
                addView(addButton, FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM or Gravity.END).apply {
                    marginEnd = dp(8); bottomMargin = dp(12)
                })
            }, LinearLayout.LayoutParams(-1,0,1f))
        })
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("site",site); outState.putString("owner",owner)
        outState.putString("mode",mode.name); outState.putString("anchor",anchor.toString())
        outState.putString("selected",selected?.toString())
        super.onSaveInstanceState(outState)
    }
    override fun onResume() { super.onResume(); reload() }
    override fun onStop() { loader.cancel(); super.onStop() }

    private fun reload() {
        // Keep the current day on screen while reading again, so the position is not lost.
        if (snapshot == null) render()
        val app = applicationContext
        val onlySite = contextSite
        val onlyClient = contextClient
        loader.submit(work = {
            val warnings = mutableListOf<String>()
            val jobs = runCatching { JobsiteStore(app).use { it.list() } }
                .onFailure { warnings += "Cantieri non disponibili" }.getOrDefault(emptyList())
                .filter { it.status != JobsiteStore.STATUS_ARCHIVED &&
                    (onlySite.isBlank() || it.ge360Id == onlySite) &&
                    (onlyClient.isBlank() || it.clientGe360Id == onlyClient) }
            val sites = jobs.filter { it.ge360Id.isNotBlank() && it.ge360Id != QuickCapturePolicy.GENERAL_SCOPE }
                .distinctBy { it.ge360Id }.map { it.ge360Id to it.displayTitle() } +
                (if (onlySite.isBlank() && onlyClient.isBlank()) listOf(QuickCapturePolicy.GENERAL_SCOPE to "Attività aziendali") else emptyList())
            val rows = mutableListOf<PlanningRow>()
            val suggestions = mutableMapOf<String,List<String>>()
            JobsiteWorkflowStore(app).use { store ->
                sites.forEach { (id,label) ->
                    runCatching {
                        val tasks=store.tasks(id)
                        suggestions[id]=QuickCapturePolicy.suggestions(tasks,id)
                        tasks.forEach { task ->
                            runCatching { OperationsWorkflowPolicy.project(task) }
                                .onSuccess { rows += PlanningRow(label,it) }
                                .onFailure { warnings += "Attività non leggibile · " + label }
                        }
                    }.onFailure { warnings += "Lavorazioni non disponibili · " + label }
                }
            }
            val agenda = runCatching { AgendaStore(app).list() }
                .onFailure { warnings += "Appuntamenti locali non disponibili" }
                .getOrDefault(emptyList()).filter { entry ->
                    (onlySite.isBlank() || entry.jobsiteGe360Id == onlySite) &&
                    (onlyClient.isBlank() || entry.clientGe360Id == onlyClient)
                }
            val sources = AgendaSourceProjection.read(app, onlyClient, onlySite)
            warnings += sources.warnings
            val assignments = runCatching { DailyStore(app).use { it.assignments() } }
                .onFailure { warnings += "Squadra non disponibile" }.getOrDefault(emptyList())
            val contacts = runCatching { ContactBook.read(app) }
                .onFailure { warnings += "Nomi e telefoni dei clienti non disponibili" }.getOrDefault(ContactBook.EMPTY)
            Snapshot(rows, sites, warnings.distinct(), agenda, suggestions, sources.deadlines, assignments, contacts)
        }) { result ->
            result.onSuccess { loaded ->
                snapshot = loaded
                // A reminder opens the day of its own task.
                if (focusTask.isNotBlank()) {
                    loaded.rows.firstOrNull { it.item.taskUuid == focusTask }?.item?.plannedDate?.let {
                        anchor = it; mode = OperationsPeriod.DAY; selected = null
                    }
                    focusTask = ""
                }
                render()
            }.onFailure {
                snapshot = null
                addButton.isEnabled = false
                body.removeAllViews()
                body.addView(geSignatureText("Pianificazione non disponibile. Nessun dato modificato.",GeType.BODY_SM))
                body.addView(geSecondaryButton("Riprova") { reload() })
            }
        }
    }

    private fun text(value: String, bold: Boolean = false) =
        geSignatureText(value, if (bold) GeType.H3 else GeType.BODY_SM, bold)

    private fun local(epoch: Long) = Instant.ofEpochMilli(epoch).atZone(ZoneId.systemDefault()).toLocalDate()

    private fun render() {
        body.removeAllViews()
        addButton.isEnabled = !busy && snapshot != null
        val data = snapshot
        periodControls(data)
        if (data == null) { body.addView(text("Caricamento calendario…")); return }
        data.warnings.forEach { body.addView(text(it).apply { setTextColor(Ge360Brand.Warning) }) }
        val today = LocalDate.now()
        val (from,until) = OperationsPlanningPolicy.bounds(mode,anchor)
        val workRows = if (CalendarLayer.WORK in layers) data.rows else emptyList()
        val result = OperationsPlanningPolicy.select(workRows,mode,anchor,selected,today,site,owner)
        val periodRows = OperationsPlanningPolicy.select(workRows,mode,anchor,null,today,site,owner).dated
        val timed = if (CalendarLayer.APPOINTMENT in layers)
            CalendarUxPolicy.timed(data.agenda,from,until,site,owner) else emptyList()
        val allDeadlines = if (CalendarLayer.DEADLINE in layers)
            CalendarUxPolicy.deadlines(data.deadlines,site,owner) else emptyList()
        val deadlines = allDeadlines.filter { it.day >= from && it.day < until }
        val siteIds = data.sites.map { it.first }.toSet()
        val inContext = data.assignments.filter { (contextSite.isBlank() && contextClient.isBlank()) || it.jobsiteId in siteIds }
        val crew = if (CalendarLayer.CREW in layers)
            CalendarUxPolicy.crew(inContext,from,until,site,owner) else emptyMap()
        if (mode == OperationsPeriod.MONTH || mode == OperationsPeriod.WEEK) {
            val marks = CalendarUxPolicy.dayLayers(periodRows,timed,deadlines,crew,from,until)
            body.addView(CalendarUxGrid.panel(this,mode,anchor,selected,marks,
                onDrop = { day,row -> if(!busy) save(row,day) }) { day ->
                selected = if (selected == day) null else day
                render()
            })
        }
        val overlaps = CalendarUxPolicy.overlapping(timed)
        val shownDay = if (mode == OperationsPeriod.DAY) anchor else selected
        val days = if (shownDay != null) listOf(shownDay) else
            (periodRows.flatMap { CalendarUxPolicy.workDays(it,from,until) } + timed.map { it.day } +
                deadlines.map { it.day } + crew.keys).distinct().sorted()
        if (days.isEmpty()) body.addView(geEmptyState("Periodo libero",
            if (data.warnings.isEmpty()) "Nessun impegno con i filtri scelti. Tocca + per aggiungerne uno."
            else "Alcuni archivi non sono leggibili: verifica prima di considerarlo libero."))
        days.forEach { day ->
            daySection(data,day,periodRows.filter { it.item.occursOn(day) },timed.filter { it.day == day },
                deadlines.filter { it.day == day },crew[day].orEmpty(),overlaps)
        }
        val late = CalendarUxPolicy.lateDeadlines(allDeadlines,today,from,until)
        foldedSection("overdue","Da recuperare",result.overdue.size + late.size) {
            late.forEach { deadlineCard(it) }
            sectionRows("overdue",result.overdue)
        }
        foldedSection("undated","Lavori senza data",result.undated.size) { sectionRows("undated",result.undated) }
        body.addView(CalendarCards.row(this,listOf(
            CalendarCards.button(this,"Note e attività") { openAgenda() },
            CalendarCards.button(this,"Settimana cantieri") {
                startActivity(Intent(this,WeeklySitePlannerActivity::class.java).apply {
                    if (contextSite.isNotBlank()) putExtra(Ge360Contracts.EXTRA_JOBSITE_ID,contextSite)
                })
            })))
        if(data.warnings.isNotEmpty()) body.addView(geSecondaryButton("Riprova lettura") { reload() })
    }

    private fun periodControls(data:Snapshot?) {
        val labels = mapOf(OperationsPeriod.DAY to "Giorno", OperationsPeriod.WEEK to "Settimana",
            OperationsPeriod.MONTH to "Mese", OperationsPeriod.AGENDA to "Elenco")
        body.addView(CalendarCards.row(this,labels.map { (period,label) ->
            CalendarCards.button(this,label,period == mode) { changeMode(period) }
        }))
        val (from,until) = OperationsPlanningPolicy.bounds(mode,anchor)
        val short = DateTimeFormatter.ofPattern("d MMM", Locale.ITALY)
        val heading = when (mode) {
            OperationsPeriod.MONTH -> anchor.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ITALY))
            OperationsPeriod.DAY -> anchor.format(format)
            else -> from.format(short) + " – " + until.minusDays(1).format(short)
        }.replaceFirstChar { it.uppercase() }
        body.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0,dp(GeSpace.SM),0,0)
            val side = LinearLayout.LayoutParams(dp(GeTouch.MINIMUM),-2)
            addView(CalendarCards.button(this@OperationsPlanningActivity,"‹") { navigate(-1) }
                .apply { contentDescription = "Periodo precedente" },side)
            addView(geSignatureText(heading,GeType.H2,true).apply {
                gravity = Gravity.CENTER
                minimumHeight = dp(GeTouch.MINIMUM)
                isClickable = true; isFocusable = true
                contentDescription = heading + ", tocca per scegliere una data"
                setOnClickListener { pickDate() }
            },LinearLayout.LayoutParams(0,-2,1f))
            addView(CalendarCards.button(this@OperationsPlanningActivity,"›") { navigate(1) }
                .apply { contentDescription = "Periodo successivo" },LinearLayout.LayoutParams(dp(GeTouch.MINIMUM),-2))
        })
        val filtered = site != null || owner != null
        body.addView(CalendarCards.row(this,listOf(
            CalendarCards.button(this,"Oggi") {
                anchor = LocalDate.now()
                selected = if (mode == OperationsPeriod.MONTH) anchor else null
                renderAtTop()
            },
            CalendarCards.button(this,if (filtered) "Filtri attivi" else "Filtri",filtered) { data?.let { filters(it) } }
                .apply { isEnabled = data != null },
            CalendarCards.button(this,"Ferie") { openClosures() })))
        body.addView(CalendarCards.layerChips(this,layers) { layer ->
            if (layer in layers) layers.remove(layer) else layers.add(layer)
            uiPrefs.edit().putStringSet("hidden_layers",CalendarLayer.values().filter { it !in layers }.map { it.name }.toSet()).apply()
            render()
        })
    }

    private fun openClosures() {
        runCatching { startActivity(Intent().setClassName(packageName,"it.edilmilan.ge360.ClosuresActivity")) }
            .onFailure { Toast.makeText(this,"Programma ferie non disponibile",Toast.LENGTH_LONG).show() }
    }

    private fun changeMode(period:OperationsPeriod) {
        anchor = selected ?: anchor
        mode = period
        selected = if (mode == OperationsPeriod.MONTH) anchor else null
        renderAtTop()
    }

    private fun pickDate() {
        val initial = selected ?: anchor
        DatePickerDialog(this,{_,y,m,d ->
            anchor = LocalDate.of(y,m+1,d)
            selected = if (mode == OperationsPeriod.MONTH) anchor else null
            renderAtTop()
        },initial.year,initial.monthValue-1,initial.dayOfMonth).show()
    }

    private fun daySection(data:Snapshot,day:LocalDate,tasks:List<PlanningRow>,events:List<CalendarTimedRow>,
                           deadlines:List<CalendarDeadlineRow>,crew:List<CalendarCrewSite>,overlaps:Set<String>) {
        val today = LocalDate.now()
        val name = when (day) {
            today -> "Oggi"
            today.plusDays(1) -> "Domani"
            else -> day.format(format).replaceFirstChar { it.uppercase() }
        }
        val total = tasks.size + events.size + deadlines.size
        body.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0,dp(GeSpace.LG),0,dp(GeSpace.SM))
            addView(geSignatureText(name + if (total > 0) " · $total" else "",GeType.H2,true).apply {
                if (day == today) setTextColor(Ge360Brand.PrimaryDark)
            },LinearLayout.LayoutParams(0,-2,1f))
            if (mode != OperationsPeriod.DAY) addView(CalendarCards.button(this@OperationsPlanningActivity,"Vedi ore") {
                anchor = day; mode = OperationsPeriod.DAY; selected = null; renderAtTop()
            }.apply { setPadding(dp(GeSpace.MD),0,dp(GeSpace.MD),0) },LinearLayout.LayoutParams(-2,-2))
        })
        WorkCalendar.closureAt(day)?.let { free ->
            body.addView(geStatusRow("Non si lavora: ${free.label}","Programma ferie","›",GeTone.INFO) { openClosures() })
        }
        deadlines.forEach { deadlineCard(it) }
        val untimed = tasks.filter { it.item.details.startMinute == null }.sortedBy { it.item.title }
        val timedWork = tasks.filter { it.item.details.startMinute != null }
        sectionRows("untimed:$day",untimed)
        if (mode == OperationsPeriod.DAY) {
            val (full,slots) = events.partition { CalendarUxPolicy.isFullDay(it) }
            full.forEach { appointmentCard(it,data,it.entry.id in overlaps) }
            crewCard(data,day,crew)
            body.addView(CalendarHourGrid.panel(this,day,slots,WorkflowHourPolicy.blocks(timedWork.map { it.item },day),overlaps,
                nowHour = if (day == today) LocalTime.now().hour else null, allHours = allHours,
                onToggleHours = { allHours = !allHours; render() },
                onSlot = { minute -> create(data,minute) },
                detail = { contact(data,it.entry).summary },
                workDetail = { block -> timedWork.firstOrNull { it.item.taskUuid == block.item.taskUuid }?.siteLabel.orEmpty() },
                onWork = { block -> timedWork.firstOrNull { it.item.taskUuid == block.item.taskUuid }?.let { actions(it) } },
                onDrag = { view,block -> timedWork.firstOrNull { it.item.taskUuid == block.item.taskUuid }?.let { startDrag(view,it) } ?: false },
                onDrop = { minute,row -> proposeMove(row,day,minute,"Spostamento griglia") },
                onOpen = { appointmentActions(it.entry,contact(data,it.entry)) }))
            return
        }
        // Appointments and timed work share one chronological list.
        val zone = ZoneId.systemDefault()
        val merged = events.map { row -> Instant.ofEpochMilli(row.at).atZone(zone).let { it.hour*60 + it.minute } to
                { appointmentCard(row,data,row.entry.id in overlaps) } } +
            timedWork.map { row -> (row.item.details.startMinute ?: 0) to { workCard(row) } }
        capped("timed:$day",merged.sortedBy { it.first }.map { it.second })
        crewCard(data,day,crew)
        if (total == 0 && crew.isEmpty()) body.addView(text("Giornata libera. Tocca + per aggiungere un impegno."))
    }

    private fun contact(data:Snapshot,entry:AgendaEntry) = data.contacts.of(entry.clientGe360Id,entry.jobsiteGe360Id)

    private fun addCard(card:View) =
        body.addView(card,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin = dp(GeSpace.SM) })

    private fun appointmentCard(row:CalendarTimedRow,data:Snapshot,overlap:Boolean) {
        val entry = row.entry
        val linked = contact(data,entry)
        addCard(CalendarCards.card(this,CalendarCards.color(CalendarLayer.APPOINTMENT),CalendarUxPolicy.timeColumn(row),
            onClick = { appointmentActions(entry,linked) }) { box ->
            box.addView(CalendarCards.title(this,entry.title))
            if (linked.summary.isNotBlank()) box.addView(CalendarCards.site(this,linked.summary,entry.jobsiteGe360Id))
            if (linked.address.isNotBlank()) box.addView(CalendarCards.detail(this,linked.address))
            val info = listOfNotNull(
                if (entry.kind == AgendaEntry.TASK) "Attività" else null,
                if (entry.priority == AgendaEntry.HIGH) "Priorità alta" else null,
                if (entry.repeat != AgendaEntry.REPEAT_NONE) "Si ripete" else null,
                if (entry.scope == AgendaEntry.PRIVATE) "Privato" else null,
                if (entry.reminderEnabled) "Avviso attivo" else null)
            if (info.isNotEmpty()) box.addView(CalendarCards.detail(this,info.joinToString(" · ")))
            if (overlap) box.addView(CalendarCards.warning(this,"Si sovrappone a un altro impegno"))
            val quick = mutableListOf<View>()
            if (linked.phone.isNotBlank()) quick += CalendarCards.button(this,"Chiama") { ContactActions.dial(this,linked.phone) }
            if (linked.address.isNotBlank()) quick += CalendarCards.button(this,"Naviga") { ContactActions.navigate(this,linked.address) }
            if (quick.isNotEmpty()) box.addView(CalendarCards.row(this,quick))
        })
    }

    private fun deadlineCard(row:CalendarDeadlineRow) {
        val late = row.day < LocalDate.now() && row.source.sourceType != AgendaSourceDeadline.CLIENT_FACT
        addCard(CalendarCards.card(this,CalendarCards.color(CalendarLayer.DEADLINE),
            onClick = { openAgendaSource(row.source) }) { box ->
            box.addView(CalendarCards.title(this,row.source.title))
            box.addView(CalendarCards.detail(this,row.source.subtitle.removeSuffix(" · data senza ora")))
            if (late) box.addView(CalendarCards.warning(this,"Scaduta il " + row.day.format(format)))
        })
    }

    private fun crewCard(data:Snapshot,day:LocalDate,sites:List<CalendarCrewSite>) {
        if (sites.isEmpty()) return
        // Conflicts look at every site, even when the calendar is filtered on one.
        val today = data.assignments.filter { it.workDate == day.toString() }
        val conflicts = WeeklySitePlanner.findConflicts(today)
        addCard(CalendarCards.card(this,CalendarCards.color(CalendarLayer.CREW),onClick = {
            startActivity(Intent(this,CrewPlannerActivity::class.java).putExtra(CrewPlannerActivity.EXTRA_DAY,day.toString()))
        }) { box ->
            box.addView(CalendarCards.title(this,"Squadra"))
            sites.forEach { box.addView(CalendarCards.site(this,it.label + ": " + it.people.joinToString(", "),it.jobsiteUuid)) }
            conflicts.forEach { conflict ->
                val name = today.firstOrNull { it.personnelId == conflict.personId }?.personnelName.orEmpty().ifBlank { "Una persona" }
                box.addView(CalendarCards.warning(this,name + ": " + CalendarUxPolicy.hoursLabel(conflict.plannedMinutes) +
                    if (conflict.differentJobs > 1) " su ${conflict.differentJobs} cantieri" else " previste"))
            }
        })
    }

    private fun foldedSection(key:String,label:String,count:Int,content:() -> Unit) {
        if (count == 0) return
        val fold = "fold:$key"
        val open = fold in expanded
        body.addView(CalendarCards.button(this,label + " · " + count + if (open) "  ▴" else "  ▾") {
            if (open) expanded.remove(fold) else expanded.add(fold)
            render()
        },LinearLayout.LayoutParams(-1,-2).apply { topMargin = dp(GeSpace.SM); bottomMargin = dp(GeSpace.SM) })
        if (open) content()
    }

    /** Long days stay readable: the first rows, then an explicit "show more" with the real count. */
    private fun capped(key:String,cards:List<() -> Unit>) {
        val all = key in expanded
        (if (all) cards else cards.take(MAX_ROWS)).forEach { it() }
        if (cards.size > MAX_ROWS) body.addView(geSecondaryButton(
            if (all) "Mostra meno" else "Mostra altri " + (cards.size - MAX_ROWS)) {
            if (all) expanded.remove(key) else expanded.add(key)
            render()
        })
    }

    private fun appointmentActions(entry:AgendaEntry,linked:LinkedContact) {
        if (busy) return
        val repeats = entry.repeat != AgendaEntry.REPEAT_NONE
        val choices = mutableListOf<Pair<String,() -> Unit>>()
        choices.add("Apri e modifica" to { openAgenda(entry.id) })
        choices.add((if (repeats) "Sposta tutta la ripetizione" else "Sposta ad altra data") to { moveAppointment(entry) })
        choices.add((if (repeats) "Completa la prossima occorrenza" else "Segna come fatto") to {
            agendaWrite("Impegno completato") { it.setCompleted(entry.id,true) }
        })
        if (linked.phone.isNotBlank()) {
            choices.add("Chiama " + linked.clientName.ifBlank { linked.phone } to { ContactActions.dial(this,linked.phone) })
            choices.add("Scrivi su WhatsApp" to { ContactActions.whatsapp(this,linked.phone) })
        }
        if (linked.address.isNotBlank()) choices.add("Naviga: " + linked.address to { ContactActions.navigate(this,linked.address) })
        choices.add("Elimina" to { confirmDelete(entry) })
        MaterialAlertDialogBuilder(this).setTitle(entry.title)
            .setItems(choices.map { it.first }.toTypedArray()) { _,i -> choices[i].second() }.show()
    }

    private fun confirmDelete(entry:AgendaEntry) {
        val repeats = entry.repeat != AgendaEntry.REPEAT_NONE
        MaterialAlertDialogBuilder(this).setTitle("Eliminare l'impegno?")
            .setMessage(entry.title + "\n\n" + (if (repeats) "Verranno eliminate tutte le ripetizioni. " else "") +
                "L'operazione non si può annullare.")
            .setNegativeButton("Annulla",null)
            .setPositiveButton("Elimina") { _,_ -> agendaWrite("Impegno eliminato") { it.delete(entry.id) } }.show()
    }

    private fun agendaWrite(done:String,action:(AgendaStore) -> Unit) {
        if (busy) return
        busy = true
        val app = applicationContext
        geLoad(work = { action(AgendaStore(app)) }) { result ->
            busy = false
            Toast.makeText(this,if (result.isSuccess) done else "Modifica non salvata: verifica e riprova",Toast.LENGTH_SHORT).show()
            reload()
        }
    }

    private fun moveAppointment(entry:AgendaEntry) {
        val start = Instant.ofEpochMilli(entry.dueAt).atZone(ZoneId.systemDefault())
        DatePickerDialog(this,{_,y,m,d ->
            val due = LocalDate.of(y,m+1,d).atTime(start.toLocalTime()).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            if (due != entry.dueAt && !busy) {
                val moved = entry.copy(dueAt = due)
                val app = applicationContext
                busy = true
                geLoad(work = { AgendaConflictPolicy.clashes(moved,AgendaStore(app).list()) }) { result ->
                    busy = false
                    fun persist() = agendaWrite("Impegno spostato") { store ->
                        val current = store.list().firstOrNull { it.id == entry.id } ?: error("Impegno non trovato")
                        check(current.updatedAt == entry.updatedAt) { "Impegno cambiato nel frattempo" }
                        store.save(current.copy(dueAt = due))
                    }
                    result.onSuccess { clashes ->
                        if (clashes.isEmpty()) persist()
                        else MaterialAlertDialogBuilder(this).setTitle("Orario già occupato")
                            .setMessage(AgendaConflictPolicy.describe(clashes))
                            .setNegativeButton("Annulla",null)
                            .setPositiveButton("Sposta comunque") { _,_ -> persist() }.show()
                    }.onFailure { Toast.makeText(this,"Agenda non leggibile: nessuna modifica",Toast.LENGTH_LONG).show() }
                }
            }
        },start.year,start.monthValue-1,start.dayOfMonth).show()
    }

    private fun renderAtTop() {
        expanded.clear()
        render()
        scroll.scrollTo(0,0)
    }

    private fun navigate(step:Int) {
        anchor=CalendarUxPolicy.move(mode,anchor,step)
        selected=if (mode==OperationsPeriod.MONTH) anchor else null
        renderAtTop()
    }

    private fun filters(data:Snapshot) {
        val sites=listOf(null to "Tutti i cantieri")+data.sites
        val owners=listOf<String?>(null)+data.rows.map { it.item.ownerLabel }.filter { it.isNotBlank() }.distinct().sorted()
        val form=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(18),dp(8),dp(18),dp(12)) }
        val siteChoice=Spinner(this).apply {
            adapter=ArrayAdapter(this@OperationsPlanningActivity,android.R.layout.simple_spinner_dropdown_item,sites.map { it.second })
            setSelection(sites.indexOfFirst { it.first==site }.coerceAtLeast(0))
        }
        val ownerChoice=Spinner(this).apply {
            adapter=ArrayAdapter(this@OperationsPlanningActivity,android.R.layout.simple_spinner_dropdown_item,owners.map { it ?: "Tutti" })
            setSelection(owners.indexOf(owner).coerceAtLeast(0))
        }
        if(contextSite.isBlank()) { form.addView(text("Cantiere")); form.addView(siteChoice) }
        form.addView(text("Referente")); form.addView(ownerChoice)
        form.addView(text("Con un referente selezionato, gli appuntamenti senza referente non vengono mostrati."))
        GeSheetBuilder(this).setTitle("Filtra calendario").setView(form)
            .setNegativeButton("Annulla",null).setPositiveButton("Applica"){_,_->
                if(contextSite.isBlank()) site=sites[siteChoice.selectedItemPosition].first
                owner=owners[ownerChoice.selectedItemPosition]; renderAtTop()
            }.show()
    }

    private fun openAgenda(uuid:String="",kind:String="",due:Long=0L) {
        startActivity(Intent(this,AgendaActivity::class.java).apply {
            putExtra(Ge360Contracts.EXTRA_JOBSITE_ID,contextSite.ifBlank { site?.takeUnless { it==QuickCapturePolicy.GENERAL_SCOPE }.orEmpty() })
            putExtra(Ge360Contracts.EXTRA_CLIENT_ID,contextClient)
            if(uuid.isNotBlank()) putExtra(AgendaActivity.EXTRA_EDIT_ENTRY_ID,uuid)
            if(kind.isNotBlank()) putExtra(AgendaActivity.EXTRA_CREATE_KIND,kind)
            if(due>0) putExtra(AgendaActivity.EXTRA_INITIAL_DUE_AT,due)
            if(uuid.isNotBlank() || kind.isNotBlank()) putExtra(AgendaActivity.EXTRA_RETURN_AFTER_EDIT,true)
        })
    }

    /** [minute] comes from a tapped hour; otherwise the time is asked. */
    private fun create(data:Snapshot,minute:Int?=null) {
        if(busy) return
        val day=selected ?: anchor
        fun timed(kind:String,at:LocalTime)=
            openAgenda(kind=kind,due=day.atTime(at).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
        val title=if(minute==null) "Nuovo impegno" else "Nuovo alle %02d:%02d".format(Locale.ROOT,minute/60,minute%60)
        MaterialAlertDialogBuilder(this).setTitle(title+" · "+day.format(format))
            .setItems(arrayOf("Appuntamento","Attività con orario","Lavorazione di cantiere")) { _,index ->
                val kind=if(index==0) AgendaEntry.EVENT else AgendaEntry.TASK
                when {
                    index==2 -> createWork(data,day)
                    minute!=null -> timed(kind,LocalTime.of(minute/60,minute%60))
                    else -> TimePickerDialog(this,{_,hour,min -> timed(kind,LocalTime.of(hour,min)) },9,0,true).show()
                }
            }.setNegativeButton("Annulla",null).show()
    }

    private fun createWork(data:Snapshot,day:LocalDate) {
        if(data.sites.isEmpty()) {
            Toast.makeText(this,"Nessun cantiere disponibile",Toast.LENGTH_SHORT).show(); return
        }
        OperationsQuickTaskDialog(this,data.sites,data.suggestions,site,initialDate=day) { request,finished ->
            if(busy) { finished(Result.failure(IllegalStateException("Salvataggio in corso"))); return@OperationsQuickTaskDialog }
            val scope=request.siteUuid
            val app=applicationContext
            busy=true
            geLoad(work={
                val workType=if(scope==QuickCapturePolicy.GENERAL_SCOPE) {
                    require(contextSite.isBlank() && contextClient.isBlank()); "Generale"
                } else JobsiteStore(app).use { jobs ->
                    val job=jobs.getByGe360Id(scope) ?: error("Cantiere non disponibile")
                    require(job.status!=JobsiteStore.STATUS_ARCHIVED && job.status!=JobsiteStore.STATUS_COMPLETED &&
                        (contextSite.isBlank() || job.ge360Id==contextSite) &&
                        (contextClient.isBlank() || job.clientGe360Id==contextClient))
                    job.workType
                }
                JobsiteWorkflowStore(app).use { it.saveQuickCapture(request,scope,workType) }
                Unit
            }) { result ->
                busy=false
                if(result.isSuccess) {
                    request.date?.let { anchor=it; selected=if(mode==OperationsPeriod.MONTH) it else null }
                    reload()
                }
                finished(result)
            }
        }.show()
    }

    private fun sectionRows(key:String,rows:List<PlanningRow>) = capped(key,rows.map { row -> { workCard(row) } })

    private fun workCard(row:PlanningRow) {
        val item=row.item
        val d=item.details
        val time=d.timeLabel()?.split(" – ")?.let { it.first() to it.getOrElse(1) { "" } }
        val card=CalendarCards.card(this,CalendarCards.color(CalendarLayer.WORK),time,onClick={ actions(row) }) { box ->
            box.addView(CalendarCards.title(this,item.title))
            box.addView(CalendarCards.site(this,row.siteLabel,item.jobsiteUuid))
            val state=when(item.state) {
                OperationsExecutionState.TODO -> null
                OperationsExecutionState.IN_PROGRESS -> "In corso"
                OperationsExecutionState.BLOCKED -> "Bloccata"
                OperationsExecutionState.COMPLETED -> "Completata"
                OperationsExecutionState.NOT_NEEDED -> "Non necessaria"
            }
            val start=item.plannedDate
            val end=item.plannedEndDate
            val period=when {
                start==null -> null
                end!=null -> start.format(format)+" – "+end.format(format)
                start<LocalDate.now() && item.isOpen -> "Prevista "+start.format(format)
                else -> null
            }
            val priority=mapOf("LOW" to "Priorità bassa","HIGH" to "Priorità alta","URGENT" to "Urgente")[d.priority]
            val info=listOfNotNull(state,priority,period,item.ownerLabel.takeIf { it.isNotBlank() },item.categoryLabel,
                d.personnelIds.size.takeIf { it>0 }?.let { if(it==1) "1 persona" else "$it persone" },
                d.materialIds.size.takeIf { it>0 }?.let { "Materiali: $it (quantità per ${d.materialAmounts.size})" },
                (d.documentIds.size+d.photoIds.size).takeIf { it>0 }?.let { "Allegati: $it" },
                d.series?.let { "Ricorrenza "+(it.index+1)+"/"+it.count })
            if(info.isNotEmpty()) box.addView(CalendarCards.detail(this,info.joinToString(" · ")))
            if(item.isOpen) d.reminderAt(item.plannedDate)?.let { at ->
                box.addView(CalendarCards.detail(this,if(at<=System.currentTimeMillis()) "Promemoria da consultare" else
                    "Promemoria: "+Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM HH:mm",Locale.ITALY))))
            }
            box.addView(CalendarCards.row(this,listOf(
                CalendarCards.button(this,if(item.state==OperationsExecutionState.COMPLETED) "Riapri" else "✓ Fatto") { complete(row) }.apply {
                    isEnabled=!busy && item.state in setOf(OperationsExecutionState.TODO,OperationsExecutionState.IN_PROGRESS,OperationsExecutionState.COMPLETED)
                },
                CalendarCards.button(this,"Sposta") { move(row) }.apply { isEnabled=item.isOpen && !busy })))
        }
        if(item.isOpen) {
            card.contentDescription=item.title+", tieni premuto per spostare"
            card.setOnLongClickListener { startDrag(it,row) }
        }
        addCard(card)
    }

    private fun startDrag(view:View,row:PlanningRow):Boolean {
        if(busy || !row.item.isOpen) return false
        return view.startDragAndDrop(ClipData.newPlainText("GE360",""),View.DragShadowBuilder(view),row,0)
    }

    private fun actions(row:PlanningRow) {
        if(busy) return
        val item=row.item
        val choices=mutableListOf<Pair<String,()->Unit>>()
        if(item.isOpen) {
            choices.add("Sposta" to { move(row) })
            if(item.details.series!=null && item.plannedDate!=null) choices.add("Sposta questa e successive aperte" to { moveSeries(row) })
            choices.add("Assegna dipendenti" to { choosePeople(row) })
            if(item.plannedDate!=null) {
                choices.add("Cambia orario" to { chooseTime(row) })
                choices.add("Durata giorni" to { changeDuration(row) })
            }
        }
        if(item.state in setOf(OperationsExecutionState.TODO,OperationsExecutionState.IN_PROGRESS,OperationsExecutionState.COMPLETED))
            choices.add((if(item.state==OperationsExecutionState.COMPLETED) "Riapri" else "Completa") to { complete(row) })
        if(item.categoryLabel!=null) {
            choices.add("Duplica" to { duplicate(row,false) })
            choices.add("Ripeti attività" to { duplicate(row,true) })
        }
        choices.add("Storico" to { history(row) })
        MaterialAlertDialogBuilder(this).setTitle(item.title).setItems(choices.map { it.first }.toTypedArray()){_,i->choices[i].second()}.show()
    }

    private fun choosePeople(row:PlanningRow) {
        if(busy) return
        busy=true
        geLoad(work={verifySite(row.item);QuickTaskReferences.people(applicationContext)}) { result ->
            busy=false
            result.onSuccess { people ->
                val options=people.distinctBy { it.first }.sortedBy { it.second }
                if(options.isEmpty()) { Toast.makeText(this,"Nessun dipendente attivo",Toast.LENGTH_SHORT).show();return@onSuccess }
                val checks=BooleanArray(options.size){options[it].first in row.item.details.personnelIds}
                val missing=row.item.details.personnelIds.count { id -> options.none { it.first==id } }
                MaterialAlertDialogBuilder(this).setTitle(if(missing>0) "Dipendenti · $missing non più attivi" else "Assegna dipendenti")
                    .setMultiChoiceItems(options.map { it.second }.toTypedArray(),checks){_,i,b->checks[i]=b}
                    .setNegativeButton("Annulla",null).setPositiveButton("Applica"){_,_->
                        val ids=options.filterIndexed { i,_ -> checks[i] }.map { it.first }
                        if(ids.size>50) Toast.makeText(this,"Massimo 50 dipendenti",Toast.LENGTH_SHORT).show()
                        else confirmAssignment(row,ids,missing)
                    }.show()
            }.onFailure { Toast.makeText(this,"Personale non verificabile",Toast.LENGTH_SHORT).show() }
        }
    }

    private fun confirmAssignment(row:PlanningRow,ids:List<String>,missing:Int) {
        if(busy) return
        val proposal=runCatching { SmartSchedulingPolicy.reassigned(row.item,ids) }.getOrElse { return }
        busy=true
        geLoad(work={
            verifySite(row.item)
            val others=JobsiteWorkflowStore(applicationContext).use { it.schedulingItems() }
            SmartSchedulingPolicy.conflicts(proposal,others)
        }) { result ->
            busy=false
            result.onSuccess { conflicts ->
                fun persist() {
                    if(busy)return
                    busy=true
                    geLoad(work={verifySite(row.item);JobsiteWorkflowStore(applicationContext).use { it.reassignOperations(row.item,ids,conflicts.map { c -> c.confirmationKey }.toSet()) }}) { saved ->
                        busy=false;reload()
                        Toast.makeText(this,if(saved.isSuccess) "Assegnazioni aggiornate" else "Modifica non confermata",Toast.LENGTH_SHORT).show()
                    }
                }
                if(conflicts.isEmpty() && missing==0) persist()
                else MaterialAlertDialogBuilder(this).setTitle("Verifica assegnazioni")
                    .setMessage(listOfNotNull(if(missing>0) "$missing riferimenti non attivi saranno rimossi." else null,
                        if(conflicts.isNotEmpty()) "Possibili conflitti: "+conflicts.take(8).joinToString(", "){it.title} else null).joinToString("\n"))
                    .setNegativeButton("Annulla",null).setPositiveButton("Conferma"){_,_->persist()}.show()
            }.onFailure { Toast.makeText(this,"Conflitti non verificabili: nessuna modifica",Toast.LENGTH_LONG).show();reload() }
        }
    }

    private fun chooseTime(row:PlanningRow) {
        val day=row.item.plannedDate ?: return
        val minute=row.item.details.startMinute ?: 480
        TimePickerDialog(this,{_,h,m -> proposeMove(row,day,h*60+m,"Modifica orario") },minute/60,minute%60,true).show()
    }

    private fun verifySite(item:OperationsWorkflowItem) {
        if(item.jobsiteUuid==QuickCapturePolicy.GENERAL_SCOPE) {
            require(contextSite.isBlank() && contextClient.isBlank())
        } else JobsiteStore(applicationContext).use { jobs ->
            val job=jobs.getByGe360Id(item.jobsiteUuid) ?: error("Cantiere non presente")
            require(job.status!=JobsiteStore.STATUS_ARCHIVED && job.status!=JobsiteStore.STATUS_COMPLETED &&
                (contextSite.isBlank() || job.ge360Id==contextSite) &&
                (contextClient.isBlank() || job.clientGe360Id==contextClient))
        }
    }

    private fun complete(row:PlanningRow) {
        if(busy) return
        val item=row.item
        val done=item.state!=OperationsExecutionState.COMPLETED
        busy=true
        geLoad(work={
            verifySite(item)
            JobsiteWorkflowStore(applicationContext).use { it.setOperationsCompletion(item,done) }
        }) { result ->
            busy=false; reload()
            result.onSuccess { completed ->
                if(done) Snackbar.make(body,"Attività completata",Snackbar.LENGTH_LONG).setAction("Annulla") {
                    if(!busy) {
                        busy=true
                        geLoad(work={verifySite(item);JobsiteWorkflowStore(applicationContext).use { it.undoOperationsCompletion(completed,item) }}) { undo ->
                            busy=false;reload()
                            Toast.makeText(this,if(undo.isSuccess) "Completamento annullato" else "Attività cambiata: annullamento non eseguito",Toast.LENGTH_SHORT).show()
                        }
                    }
                }.show()
            }.onFailure { Toast.makeText(this,"Modifica non confermata",Toast.LENGTH_SHORT).show() }
        }
    }

    private fun moveSeries(row:PlanningRow) {
        if(busy) return
        val initial=row.item.plannedDate ?: return
        val today=LocalDate.now()
        DatePickerDialog(this,{_,y,m,d ->
            val target=LocalDate.of(y,m+1,d)
            busy=true
            geLoad(work={
                verifySite(row.item)
                val all=JobsiteWorkflowStore(applicationContext).use { it.schedulingItems() }
                val moves=SmartSchedulingPolicy.seriesMoves(row.item,all,target,today)
                moves to SmartSchedulingPolicy.batchConflicts(moves.map { it.after },all)
            }) { result ->
                busy=false
                result.onSuccess { (moves,conflicts) ->
                    val message=moves.joinToString("\n") { it.before.plannedDate.toString()+" → "+it.after.plannedDate }+
                        "\nCompletate, passate e senza data non incluse (salvo la selezionata aperta)."+
                        if(conflicts.isEmpty()) "\nNessun conflitto registrato." else "\nPossibili conflitti: "+conflicts.take(8).joinToString(", "){it.title}
                    MaterialAlertDialogBuilder(this).setTitle("Sposta "+moves.size+" attività").setMessage(message)
                        .setNegativeButton("Annulla",null).setPositiveButton("Conferma"){_,_->
                            if(!busy) {
                                busy=true
                                geLoad(work={verifySite(row.item);JobsiteWorkflowStore(applicationContext).use {
                                    it.rescheduleSeries(row.item,target,today,moves,conflicts.map { c -> c.confirmationKey }.toSet())
                                }}) { saved ->
                                    busy=false;reload()
                                    Toast.makeText(this,if(saved.isSuccess) "Serie aggiornata" else "Serie non modificata: verifica e riprova",Toast.LENGTH_LONG).show()
                                }
                            }
                        }.show()
                }.onFailure { Toast.makeText(this,"Serie non verificabile",Toast.LENGTH_LONG).show();reload() }
            }
        },initial.year,initial.monthValue-1,initial.dayOfMonth).show()
    }

    private fun duplicate(row:PlanningRow,repeat:Boolean) {
        if(busy) return
        val initial=(row.item.plannedDate ?: LocalDate.now()).plusDays(1)
        DatePickerDialog(this,{_,y,m,d ->
            val date=LocalDate.of(y,m+1,d)
            fun run(count:Int,interval:Int) {
                val id=UUID.randomUUID().toString()
                if(busy)return
                busy=true
                geLoad(work={
                    verifySite(row.item)
                    JobsiteWorkflowStore(applicationContext).use { store ->
                        val proposed=store.previewDuplicate(row.item,id,date,count,interval)
                        SmartSchedulingPolicy.batchConflicts(proposed,store.schedulingItems())
                    }
                }) { preview ->
                    busy=false
                    preview.onSuccess { conflicts ->
                        MaterialAlertDialogBuilder(this).setTitle(if(count==1) "Duplica attività" else "Crea "+count+" attività")
                            .setMessage("Stesso cantiere, assegnazioni e materiali. Nessuna copia di foto, documenti o avanzamento."+
                                if(conflicts.isEmpty()) "\nNessun conflitto registrato." else "\nPossibili conflitti: "+conflicts.take(8).joinToString(", "){it.title})
                            .setNegativeButton("Annulla",null).setPositiveButton("Conferma"){_,_->
                                if(!busy) {
                                    busy=true
                                    geLoad(work={verifySite(row.item);JobsiteWorkflowStore(applicationContext).use {
                                        it.duplicateOperations(row.item,id,date,count,interval,conflicts.map { c -> c.confirmationKey }.toSet())
                                    }}) { result ->
                                        busy=false;reload()
                                        Toast.makeText(this,if(result.isSuccess) "Attività create" else "Salvataggio non confermato: verifica prima di riprovare",Toast.LENGTH_LONG).show()
                                    }
                                }
                            }.show()
                    }.onFailure { Toast.makeText(this,"Ripetizione non verificabile",Toast.LENGTH_LONG).show();reload() }
                }
            }
            if(!repeat) run(1,7) else MaterialAlertDialogBuilder(this).setTitle("Ripetizione programmata")
                .setItems(arrayOf("7 giorni consecutivi","4 settimane","8 settimane","6 volte ogni 14 giorni")){_,i->
                    val (count,interval)=listOf(7 to 1,4 to 7,8 to 7,6 to 14)[i];run(count,interval)
                }.show()
        },initial.year,initial.monthValue-1,initial.dayOfMonth).show()
    }

    private fun proposeMove(row:PlanningRow,date:LocalDate?,minute:Int?,reason:String,
                            end:LocalDate?=OperationsSchedulePolicy.shiftedEnd(row.item,date)) {
        if(busy) return
        val proposal=runCatching { SmartSchedulingPolicy.proposed(row.item,date,minute,end) }.getOrElse {
            Toast.makeText(this,"Orario o durata non validi",Toast.LENGTH_SHORT).show();return
        }
        busy=true
        geLoad(work={
            verifySite(row.item)
            val others=JobsiteWorkflowStore(applicationContext).use { it.schedulingItems() }
            SmartSchedulingPolicy.conflicts(proposal,others)
        }) { result ->
            busy=false
            result.onSuccess { conflicts ->
                if(conflicts.isEmpty()) saveWithReason(row,date,reason,end,minute,emptySet())
                else MaterialAlertDialogBuilder(this).setTitle("Possibili sovrapposizioni")
                    .setMessage(conflicts.take(8).joinToString("\n") { it.title+" · "+it.sharedPeople+" persone · "+if(it.exact) "orari sovrapposti" else "orario non definito" }+
                        "\nControllo indicativo sulle lavorazioni aperte registrate, anche in cantieri non attivi; non sulle presenze.")
                    .setNegativeButton("Annulla",null).setPositiveButton("Sposta comunque"){_,_->saveWithReason(row,date,reason,end,minute,conflicts.map { it.confirmationKey }.toSet())}.show()
            }.onFailure { Toast.makeText(this,"Conflitti non verificabili: nessuna modifica",Toast.LENGTH_LONG).show();reload() }
        }
    }

    private fun changeDuration(row:PlanningRow) {
        val start=row.item.plannedDate ?: return
        val initial=row.item.plannedEndDate ?: start
        DatePickerDialog(this,{_,y,m,d ->
            val end=LocalDate.of(y,m+1,d)
            if(end<start || end>start.plusDays(365)) {
                Toast.makeText(this,"Data finale non valida",Toast.LENGTH_SHORT).show()
            } else proposeMove(row,start,row.item.details.startMinute,"Modifica durata",if(end==start) null else end)
        },initial.year,initial.monthValue-1,initial.dayOfMonth).show()
    }

    private fun move(row: PlanningRow) {
        if(busy) return
        val item=row.item
        MaterialAlertDialogBuilder(this).setTitle("Sposta · " + item.title)
            .setItems(arrayOf("Oggi","Domani","Scegli data","Senza data")) { _, i ->
                when(i) {
                    0 -> save(row,LocalDate.now())
                    1 -> save(row,LocalDate.now().plusDays(1))
                    2 -> {
                        val initial=item.plannedDate ?: anchor
                        DatePickerDialog(this,{_,y,m,d -> save(row,LocalDate.of(y,m+1,d))},
                            initial.year,initial.monthValue-1,initial.dayOfMonth).show()
                    }
                    3 -> save(row,null)
                }
            }.setNegativeButton("Annulla",null).show()
    }

    private fun save(row:PlanningRow,date:LocalDate?) {
        if(busy || row.item.plannedDate==date) return
        proposeMove(row,date,row.item.details.startMinute,"Spostamento rapido")
    }

    private fun saveWithReason(row:PlanningRow,date:LocalDate?,reason:String,
                               end:LocalDate?=OperationsSchedulePolicy.shiftedEnd(row.item,date),minute:Int?=row.item.details.startMinute,allowedConflicts:Set<String>?=null) {
        if(busy) return
        val item=row.item
        val app=applicationContext
        busy=true; render()
        geLoad(work={
            verifySite(item)
            JobsiteWorkflowStore(app).use { it.rescheduleOperations(item,date,reason,end,minute,allowedConflicts) }
        }) { result ->
            busy=false
            Toast.makeText(this,if(result.isSuccess) "Pianificazione aggiornata" else "Modifica non confermata: verifica e riprova",Toast.LENGTH_SHORT).show()
            reload()
        }
    }

    private fun history(row:PlanningRow) {
        val app=applicationContext
        val item=row.item
        geLoad(work={JobsiteWorkflowStore(app).use { it.operationsPlanningHistory(item.jobsiteUuid,item.taskUuid) }}) { result ->
            result.onSuccess { events ->
                val message = "Data originaria: " + (item.originalPlannedDate?.format(format) ?: "Senza data") +
                    "\nData attuale: " + (item.plannedDate?.format(format) ?: "Senza data") +
                    "\n\n" + if(events.isEmpty()) "Nessun evento di pianificazione registrato." else events.joinToString("\n\n") {
                        local(it.createdAt).format(format) + " · " + it.detail
                    }
                MaterialAlertDialogBuilder(this).setTitle(item.title).setMessage(message)
                    .setPositiveButton("Chiudi",null).show()
            }.onFailure { Toast.makeText(this,"Storico non disponibile",Toast.LENGTH_SHORT).show() }
        }
    }

    companion object {
        const val EXTRA_DAY = "ge360.calendar.day"
        const val EXTRA_TASK_ID = "ge360.calendar.task_id"
        private const val MAX_ROWS = 12
    }
}
