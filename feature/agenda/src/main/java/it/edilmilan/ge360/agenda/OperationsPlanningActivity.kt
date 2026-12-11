package it.edilmilan.ge360.agenda

import android.app.DatePickerDialog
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
    private data class Snapshot(val rows: List<PlanningRow>, val sites: List<Pair<String,String>>, val warnings: List<String>, val agenda: List<AgendaEntry>)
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
            JobsiteWorkflowStore(app).use { store ->
                sites.forEach { (id,label) ->
                    runCatching {
                        store.tasks(id).forEach { task ->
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
            Snapshot(rows, sites, warnings.distinct(), agenda)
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
            body.addView(CalendarUxGrid.panel(this, mode, anchor, selected, dates) { day ->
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
            val tasks = result.dated.filter { it.item.occursOn(day) }
            val events = visibleTimed.filter { it.day == day }
            if (tasks.isNotEmpty()) {
                body.addView(text("Senza orario"))
                sectionRows("dated:"+day, tasks)
            }
            if (events.isNotEmpty() || mode==OperationsPeriod.DAY || selected!=null) {
                body.addView(text("Con orario"))
                if (mode==OperationsPeriod.DAY || selected!=null) body.addView(CalendarHourGrid.panel(this,day,events) { openAgenda(it.entry.id) })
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
            .setItems(arrayOf("Lavorazione senza orario","Appuntamento con orario","Attività con orario")) { _,index ->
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
        val form=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(18),dp(8),dp(18),dp(12)) }
        val title=EditText(this).apply {
            hint="Es. portare il materiale"; isSingleLine=true
            filters=arrayOf(android.text.InputFilter.LengthFilter(180)); applyGe360Input()
        }
        val picker=Spinner(this).apply {
            adapter=ArrayAdapter(this@OperationsPlanningActivity,android.R.layout.simple_spinner_dropdown_item,
                listOf("Scegli cantiere")+data.sites.map { it.second })
            setSelection((data.sites.indexOfFirst { it.first==site }+1).coerceAtLeast(0))
            if(data.sites.size==1) setSelection(1)
        }
        var date=day
        var end:LocalDate?=null
        val endButton=geSecondaryButton("Fine: stesso giorno") {}
        endButton.setOnClickListener {
            MaterialAlertDialogBuilder(this).setTitle("Durata lavorazione")
                .setItems(arrayOf("Un giorno","2 giorni","3 giorni","5 giorni","Scegli fine")) { _,i ->
                    if(i==4) DatePickerDialog(this,{_,y,m,d ->
                        val chosen=LocalDate.of(y,m+1,d)
                        if(chosen<date || chosen>date.plusDays(365)) Toast.makeText(this,"Data finale non valida",Toast.LENGTH_SHORT).show()
                        else { end=chosen; endButton.text="Fine: "+chosen.format(format) }
                    },date.year,date.monthValue-1,date.dayOfMonth).show()
                    else { end=listOf(null,date.plusDays(1),date.plusDays(2),date.plusDays(4))[i]; endButton.text="Fine: "+(end?.format(format) ?: "stesso giorno") }
                }.show()
        }
        val dateButton=geSecondaryButton(day.format(format)) {}
        dateButton.setOnClickListener {
            DatePickerDialog(this,{_,y,m,d -> val next=LocalDate.of(y,m+1,d); end=end?.let { next.plusDays(java.time.temporal.ChronoUnit.DAYS.between(date,it)) }; date=next; dateButton.text=date.format(format); endButton.text="Fine: "+(end?.format(format) ?: "stesso giorno")},
                date.year,date.monthValue-1,date.dayOfMonth).show()
        }
        form.addView(text("Cosa devi fare?")); form.addView(title)
        form.addView(text("Cantiere")); form.addView(picker); form.addView(text("Quando?")); form.addView(dateButton); form.addView(endButton)
        val dialog=MaterialAlertDialogBuilder(this).setTitle("Nuova lavorazione").setView(form)
            .setNegativeButton("Annulla",null).setPositiveButton("Salva",null).create()
        val requestId=UUID.randomUUID().toString()
        dialog.setOnShowListener {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if(busy) return@setOnClickListener
                val scope=data.sites.getOrNull(picker.selectedItemPosition-1)?.first
                if(title.text.isBlank()) { title.error="Inserisci la lavorazione"; return@setOnClickListener }
                if(scope==null) { Toast.makeText(this,"Scegli il cantiere",Toast.LENGTH_SHORT).show(); return@setOnClickListener }
                val request=QuickCaptureRequest(requestId,scope,title.text.toString(),date,endDate=end)
                val app=applicationContext
                busy=true
                dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).isEnabled=false
                dialog.setCancelable(false)
                dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEGATIVE).isEnabled=false
                geLoad(work={
                    val workType=if(scope==QuickCapturePolicy.GENERAL_SCOPE) {
                        require(contextSite.isBlank() && contextClient.isBlank()); ""
                    } else JobsiteStore(app).use { jobs ->
                        val job=jobs.getByGe360Id(scope) ?: error("Cantiere non disponibile")
                        require(job.status!=JobsiteStore.STATUS_ARCHIVED &&
                            (contextSite.isBlank() || job.ge360Id==contextSite) &&
                            (contextClient.isBlank() || job.clientGe360Id==contextClient))
                        job.workType
                    }
                    JobsiteWorkflowStore(app).use { it.saveQuickCapture(request,scope,workType) }
                }) { result ->
                    busy=false
                    if(result.isSuccess) {
                        dialog.dismiss()
                        anchor=date
                        selected=if(mode==OperationsPeriod.MONTH) date else null
                        reload()
                    } else {
                        dialog.setCancelable(true)
                        dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).isEnabled=true
                        dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEGATIVE).isEnabled=true
                        Toast.makeText(this,"Salvataggio non confermato. Riprova senza cambiare i dati.",Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
        dialog.show()
    }

    private fun sectionRows(key:String,rows:List<PlanningRow>) {
        val all = key in expanded
        (if(all) rows else rows.take(12)).forEach { row ->
            val item = row.item
            body.addView(LinearLayout(this).apply {
                orientation=LinearLayout.VERTICAL
                setPadding(dp(8),dp(10),dp(8),dp(10))
                addView(text(item.title,true))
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
                val move = geSecondaryButton("Sposta") { move(row) }.apply { isEnabled = item.isOpen && !busy }
                val duration = geSecondaryButton("Durata") { changeDuration(row) }.apply { isEnabled = item.isOpen && item.plannedDate!=null && !busy }
                val history = geSecondaryButton("Storico") { history(row) }.apply { isEnabled = !busy }
                addView(geActionBar(move,duration,history))
            })
        }
        if(rows.size>12) body.addView(geSecondaryButton(if(all) "Mostra meno" else "Mostra altre " + (rows.size-12)) {
            if(all) expanded.remove(key) else expanded.add(key); render()
        })
    }

    private fun changeDuration(row:PlanningRow) {
        val start=row.item.plannedDate ?: return
        val initial=row.item.plannedEndDate ?: start
        DatePickerDialog(this,{_,y,m,d ->
            val end=LocalDate.of(y,m+1,d)
            if(end<start || end>start.plusDays(365)) {
                Toast.makeText(this,"Data finale non valida",Toast.LENGTH_SHORT).show()
            } else saveWithReason(row,start,"Modifica durata",if(end==start) null else end)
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
        val reason=android.widget.EditText(this).apply{hint="Motivo del rinvio (facoltativo)";filters=arrayOf(android.text.InputFilter.LengthFilter(500))}
        MaterialAlertDialogBuilder(this).setTitle("Conferma nuova data").setView(reason)
            .setNegativeButton("Annulla",null).setPositiveButton("Conferma"){_,_->saveWithReason(row,date,reason.text.toString())}.show()
    }

    private fun saveWithReason(row:PlanningRow,date:LocalDate?,reason:String,
                               end:LocalDate?=it.edilmilan.ge360.centrocantiere.OperationsSchedulePolicy.shiftedEnd(row.item,date)) {
        if(busy) return
        val item=row.item
        val app=applicationContext
        busy=true; render()
        geLoad(work={
            if(item.jobsiteUuid!=QuickCapturePolicy.GENERAL_SCOPE) JobsiteStore(app).use { jobs ->
                val job=jobs.getByGe360Id(item.jobsiteUuid) ?: error("Cantiere non presente")
                require(job.status!=JobsiteStore.STATUS_ARCHIVED)
            }
            JobsiteWorkflowStore(app).use { it.rescheduleOperations(item,date,reason,end) }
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
