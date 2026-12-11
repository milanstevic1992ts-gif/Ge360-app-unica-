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
import android.widget.TextView
import android.widget.EditText
import android.widget.Spinner
import android.widget.ArrayAdapter
import android.text.TextUtils
import android.graphics.Color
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
import it.edilmilan.ge360.core.common.ui.*
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.Instant
import java.util.Locale

/** Focused workflow view within Agenda. Never copies tasks to AgendaStore. */
class OperationsPlanningActivity : AppCompatActivity() {
    private data class Snapshot(val rows: List<PlanningRow>, val sites: List<Pair<String,String>>, val warnings: List<String>, val agenda: List<AgendaEntry>, val suggestions: Map<String,List<String>>)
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
        if (savedInstanceState == null && mode == OperationsPeriod.MONTH) selected=anchor
        setContentView(geScreen().apply {
            addView(buildScreenHeaderWithSubtitle(this@OperationsPlanningActivity,
                "Calendario", "Lavorazioni e appuntamenti", onBack = { finish() }))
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
        snapshot = null
        render()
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
            Snapshot(rows, sites, warnings.distinct(), agenda,suggestions)
        }) { result ->
            result.onSuccess { snapshot = it; render() }.onFailure {
                body.removeAllViews()
                body.addView(geSignatureText("Pianificazione non disponibile. Nessun dato modificato.",GeType.BODY_SM))
                body.addView(geSecondaryButton("Riprova") { reload() })
            }
        }
    }

    private fun text(value: String, bold: Boolean = false) =
        geSignatureText(value, if (bold) GeType.H3 else GeType.BODY_SM, bold)

    private fun at(day: LocalDate) = day.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private fun local(epoch: Long) = Instant.ofEpochMilli(epoch).atZone(ZoneId.systemDefault()).toLocalDate()

    private fun render() {
        body.removeAllViews()
        addButton.isEnabled = !busy && snapshot != null
        val data = snapshot ?: run { body.addView(text("Caricamento calendario…")); return }
        data.warnings.forEach { body.addView(text(it).apply { setTextColor(Ge360Brand.Warning) }) }
        val labels = mapOf(OperationsPeriod.DAY to "Giorno", OperationsPeriod.WEEK to "Settimana",
            OperationsPeriod.MONTH to "Mese", OperationsPeriod.AGENDA to "Agenda")
        body.addView(geActionBar(
            geSecondaryButton(labels.getValue(mode) + " ▾") {
                val options = OperationsPeriod.values()
                MaterialAlertDialogBuilder(this).setTitle("Vista calendario")
                    .setSingleChoiceItems(options.map { labels.getValue(it) }.toTypedArray(), options.indexOf(mode)) { dialog, index ->
                        anchor = selected ?: anchor
                        mode = options[index]
                        selected = if (mode == OperationsPeriod.MONTH) anchor else null
                        dialog.dismiss(); renderAtTop()
                    }.setNegativeButton("Annulla", null).show()
            },
            geSecondaryButton("Oggi") {
                anchor = LocalDate.now()
                selected = if (mode == OperationsPeriod.MONTH) anchor else null
                renderAtTop()
            },
            geSecondaryButton(if (site != null || owner != null) "Filtri •" else "Filtri") { filters(data) }
        ))
        val result = OperationsPlanningPolicy.select(data.rows,mode,anchor,selected,LocalDate.now(),site,owner)
        val periodRows = OperationsPlanningPolicy.select(data.rows,mode,anchor,null,LocalDate.now(),site,owner).dated
        val (from,until) = OperationsPlanningPolicy.bounds(mode,anchor)
        val timed = CalendarUxPolicy.timed(data.agenda, from, until, site, owner)
        val monthTitle = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ITALY)
        val short = DateTimeFormatter.ofPattern("d MMM", Locale.ITALY)
        val heading = when (mode) {
            OperationsPeriod.MONTH -> anchor.format(monthTitle).replaceFirstChar { it.uppercase() }
            OperationsPeriod.DAY -> anchor.format(format)
            else -> from.format(short) + " – " + until.minusDays(1).format(short)
        }
        body.addView(geActionBar(
            geSecondaryButton("‹") { navigate(-1) }.apply { contentDescription = "Periodo precedente" },
            geSecondaryButton(heading) {
                val initial = selected ?: anchor
                DatePickerDialog(this,{_,y,m,d ->
                    anchor=LocalDate.of(y,m+1,d)
                    selected=if (mode==OperationsPeriod.MONTH) anchor else null
                    renderAtTop()
                },initial.year,initial.monthValue-1,initial.dayOfMonth).show()
            },
            geSecondaryButton("›") { navigate(1) }.apply { contentDescription = "Periodo successivo" }
        ))
        val dates = CalendarUxPolicy.dayMarks(periodRows,timed,from,until)
        if (mode == OperationsPeriod.MONTH || mode == OperationsPeriod.WEEK) {
            body.addView(CalendarUxGrid.panel(this, mode, anchor, selected, dates,onDrop={ day,row -> if(!busy) save(row,day) }) { day ->
                selected = if (selected == day) null else day
                render()
            })
            if (selected != null) body.addView(geSecondaryButton("Mostra tutto il periodo") { selected=null; render() })
        }
        val visibleTimed = timed.filter { selected == null || it.day == selected }
        val dayKeys = (result.dated.flatMap { CalendarUxPolicy.workDays(it,from,until) }.filter { selected==null || it==selected } + visibleTimed.map { it.day } +
            listOfNotNull(if(mode==OperationsPeriod.DAY) anchor else selected)).distinct().sorted()
        body.addView(text("PROGRAMMATE · " + (result.dated.size+visibleTimed.size),true))
        if (dayKeys.isEmpty()) body.addView(text(if(data.warnings.isEmpty()) "Nessun impegno nel periodo" else "Nessun impegno verificato nel periodo"))
        dayKeys.forEach { day ->
            body.addView(text(day.format(format).replaceFirstChar { it.uppercase() },true))
            val tasks = result.dated.filter { it.item.occursOn(day) }.sortedWith(compareBy<PlanningRow> { it.item.details.startMinute ?: -1 }.thenBy { it.item.title })
            val events = visibleTimed.filter { it.day == day }
            if (tasks.isNotEmpty()) {
                val untimed=tasks.filter { it.item.details.startMinute==null }
                val timedWork=tasks.filter { it.item.details.startMinute!=null }
                if(untimed.isNotEmpty()) { body.addView(text("Senza orario")); sectionRows("dated:"+day,untimed) }
                if(timedWork.isNotEmpty() && mode!=OperationsPeriod.DAY && selected==null) { body.addView(text("Lavorazioni con orario")); sectionRows("work-timed:"+day,timedWork) }
            }
            if (events.isNotEmpty() || mode==OperationsPeriod.DAY || selected!=null) {
                body.addView(text("Con orario"))
                if (mode==OperationsPeriod.DAY || selected!=null) body.addView(CalendarHourGrid.panel(this,day,events,WorkflowHourPolicy.blocks(tasks.map { it.item },day),{ block ->
                    tasks.firstOrNull { it.item.taskUuid==block.item.taskUuid }?.let { row ->
                        actions(row)
                    }
                },onDrag={view,block -> tasks.firstOrNull { it.item.taskUuid==block.item.taskUuid }?.let { startDrag(view,it) } ?: false },
                    onDrop={minute,row -> proposeMove(row,day,minute,"Spostamento griglia") }) { openAgenda(it.entry.id) })
                else timedRows("timed:"+day,events,data)
            }
        }
        if (result.overdue.isNotEmpty()) {
            body.addView(text("ARRETRATE FUORI DAL PERIODO · " + result.overdue.size,true))
            sectionRows("overdue",result.overdue)
        }
        if (result.undated.isNotEmpty()) {
            body.addView(text("SENZA DATA · " + result.undated.size,true))
            sectionRows("undated",result.undated)
        }
        body.addView(geSecondaryButton("Agenda e appuntamenti") {
            startActivity(Intent(this,AgendaActivity::class.java).apply {
                putExtra(Ge360Contracts.EXTRA_JOBSITE_ID,contextSite)
                putExtra(Ge360Contracts.EXTRA_CLIENT_ID,contextClient)
            })
        })
        if(data.warnings.isNotEmpty()) body.addView(geSecondaryButton("Riprova lettura") { reload() })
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
        MaterialAlertDialogBuilder(this).setTitle("Filtra calendario").setView(form)
            .setNegativeButton("Annulla",null).setPositiveButton("Applica"){_,_->
                if(contextSite.isBlank()) site=sites[siteChoice.selectedItemPosition].first
                owner=owners[ownerChoice.selectedItemPosition]; renderAtTop()
            }.show()
    }

    private fun timedRows(key:String,rows:List<CalendarTimedRow>,data:Snapshot) {
        val all=key in expanded
        (if(all) rows else rows.take(12)).forEach { row ->
            val entry=row.entry
            val label=data.sites.firstOrNull { it.first==entry.jobsiteGe360Id }?.second
                ?: if(entry.jobsiteGe360Id.isBlank()) "Senza cantiere" else "Cantiere collegato"
            val card=LinearLayout(this).apply {
                orientation=LinearLayout.VERTICAL
                setPadding(dp(12),dp(10),dp(12),dp(10))
                background=brandRounded(Ge360Brand.Surface,CalendarUxGrid.siteColor(entry.jobsiteGe360Id),12,2)
                addView(text(CalendarHourGrid.label(row)+" · "+entry.title,true))
                addView(text(label+" · "+if(entry.kind==AgendaEntry.EVENT) "Appuntamento" else "Attività"))
                isClickable=true; isFocusable=true
                setOnClickListener { openAgenda(entry.id) }
            }
            body.addView(card,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(6) })
        }
        if(rows.size>12) body.addView(geSecondaryButton(if(all) "Mostra meno" else "Mostra altre "+(rows.size-12)) {
            if(all) expanded.remove(key) else expanded.add(key); render()
        })
    }

    private fun openAgenda(uuid:String="",kind:String="",due:Long=0L) {
        startActivity(Intent(this,AgendaActivity::class.java).apply {
            putExtra(Ge360Contracts.EXTRA_JOBSITE_ID,contextSite.ifBlank { site?.takeUnless { it==QuickCapturePolicy.GENERAL_SCOPE }.orEmpty() })
            putExtra(Ge360Contracts.EXTRA_CLIENT_ID,contextClient)
            if(uuid.isNotBlank()) putExtra(AgendaActivity.EXTRA_EDIT_ENTRY_ID,uuid)
            if(kind.isNotBlank()) putExtra(AgendaActivity.EXTRA_CREATE_KIND,kind)
            if(due>0) putExtra(AgendaActivity.EXTRA_INITIAL_DUE_AT,due)
        })
    }

    private fun create(data:Snapshot) {
        if(busy) return
        val day=selected ?: anchor
        MaterialAlertDialogBuilder(this).setTitle("Nuovo impegno")
            .setItems(arrayOf("Lavorazione (con o senza orario)","Appuntamento con orario","Attività Agenda con orario")) { _,index ->
                if(index==0) createWork(data,day) else TimePickerDialog(this,{_,hour,minute ->
                    val due=day.atTime(hour,minute).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                    openAgenda(kind=if(index==1) AgendaEntry.EVENT else AgendaEntry.TASK,due=due)
                },9,0,true).show()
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

    private fun sectionRows(key:String,rows:List<PlanningRow>) {
        val all = key in expanded
        (if(all) rows else rows.take(12)).forEach { row ->
            val item = row.item
            body.addView(LinearLayout(this).apply {
                orientation=LinearLayout.VERTICAL
                setPadding(dp(8),dp(10),dp(8),dp(10))
                addView(text(item.title,true).apply {
                    if(item.isOpen) { contentDescription=item.title+", tieni premuto per spostare";setOnLongClickListener { startDrag(it,row) } }
                    setOnClickListener { actions(row) }
                })
                background = brandRounded(Ge360Brand.Surface,CalendarUxGrid.siteColor(item.jobsiteUuid),12,2)
                val state = when(item.state) {
                    OperationsExecutionState.TODO -> "Da fare"
                    OperationsExecutionState.IN_PROGRESS -> "In corso"
                    OperationsExecutionState.BLOCKED -> "Bloccata"
                    OperationsExecutionState.COMPLETED -> "Completata"
                    OperationsExecutionState.NOT_NEEDED -> "Non necessaria"
                }
                addView(text(listOfNotNull(row.siteLabel,item.plannedDate?.let { start -> start.format(format)+(item.plannedEndDate?.let { " – "+it.format(format) } ?: "") } ?: "Senza data",
                    state,item.ownerLabel.takeIf { it.isNotBlank() },item.categoryLabel).joinToString(" · ")))
                val d=item.details
                val priority=mapOf("LOW" to "Bassa","NORMAL" to "Normale","HIGH" to "Alta","URGENT" to "Urgente").getValue(d.priority)
                addView(text(listOfNotNull(d.timeLabel(),"Priorità: "+priority,
                    "Dipendenti: "+d.personnelIds.size,"Materiali: "+d.materialIds.size,"Allegati: "+(d.documentIds.size+d.photoIds.size)).joinToString(" · ")))
                d.series?.let { addView(text("Ricorrenza "+(it.index+1)+"/"+it.count)) }
                if(d.materialAmounts.isNotEmpty()) addView(text("Quantità definite: "+d.materialAmounts.size+"/"+d.materialIds.size))
                d.reminderAt(item.plannedDate)?.let { time ->
                    if(item.isOpen) addView(text(if(time<=System.currentTimeMillis()) "Promemoria da consultare" else "Promemoria: "+java.time.Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd/MM HH:mm"))))
                }
                val move = geSecondaryButton("Sposta") { move(row) }.apply { isEnabled = item.isOpen && !busy }
                val done=geSecondaryButton(if(item.state==OperationsExecutionState.COMPLETED) "Riapri" else "✓ Fatto") { complete(row) }.apply {
                    isEnabled=!busy && item.state in setOf(OperationsExecutionState.TODO,OperationsExecutionState.IN_PROGRESS,OperationsExecutionState.COMPLETED)
                }
                addView(geActionBar(move,done,geSecondaryButton("Altro") { actions(row) }))
            })
        }
        if(rows.size>12) body.addView(geSecondaryButton(if(all) "Mostra meno" else "Mostra altre " + (rows.size-12)) {
            if(all) expanded.remove(key) else expanded.add(key); render()
        })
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
            val sites=JobsiteStore(applicationContext).use { it.list().filter { j -> j.status!=JobsiteStore.STATUS_ARCHIVED && j.status!=JobsiteStore.STATUS_COMPLETED }.map { j -> j.ge360Id }.toSet() }
            SmartSchedulingPolicy.conflicts(proposal,others.filter { it.jobsiteUuid in sites || it.jobsiteUuid==QuickCapturePolicy.GENERAL_SCOPE })
        }) { result ->
            busy=false
            result.onSuccess { conflicts ->
                fun persist() {
                    if(busy)return
                    busy=true
                    geLoad(work={verifySite(row.item);JobsiteWorkflowStore(applicationContext).use { it.reassignOperations(row.item,ids) }}) { saved ->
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
                                    it.rescheduleSeries(row.item,target,today,moves,conflicts.map { c -> c.otherId }.toSet())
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
                                        it.duplicateOperations(row.item,id,date,count,interval,conflicts.map { c -> c.otherId }.toSet())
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
            val sites=JobsiteStore(applicationContext).use { it.list().filter { j -> j.status!=JobsiteStore.STATUS_ARCHIVED && j.status!=JobsiteStore.STATUS_COMPLETED }.map { j -> j.ge360Id }.toSet() }
            SmartSchedulingPolicy.conflicts(proposal,others.filter { it.jobsiteUuid in sites || it.jobsiteUuid==QuickCapturePolicy.GENERAL_SCOPE })
        }) { result ->
            busy=false
            result.onSuccess { conflicts ->
                if(conflicts.isEmpty()) saveWithReason(row,date,reason,end,minute,emptySet())
                else MaterialAlertDialogBuilder(this).setTitle("Possibili sovrapposizioni")
                    .setMessage(conflicts.take(8).joinToString("\n") { it.title+" · "+it.sharedPeople+" persone · "+if(it.exact) "orari sovrapposti" else "orario non definito" }+
                        "\nControllo indicativo sulle lavorazioni assegnate, non sulle presenze.")
                    .setNegativeButton("Annulla",null).setPositiveButton("Sposta comunque"){_,_->saveWithReason(row,date,reason,end,minute,conflicts.map { it.otherId }.toSet())}.show()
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
}
