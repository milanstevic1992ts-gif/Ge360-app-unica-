package it.edilmilan.ge360.agenda

import android.app.DatePickerDialog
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
    private data class Snapshot(val rows: List<PlanningRow>, val sites: List<Pair<String,String>>, val warnings: List<String>)
    private val loader = GeReadLoader<Snapshot>()
    private lateinit var body: LinearLayout
    private var mode = OperationsPeriod.WEEK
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
        setContentView(geScreen().apply {
            addView(buildScreenHeaderWithSubtitle(this@OperationsPlanningActivity,
                "Calendario operativo", "Giornata, settimana e mese · lavorazioni", onBack = { finish() }))
            body = LinearLayout(this@OperationsPlanningActivity).apply { orientation = LinearLayout.VERTICAL }
            addView(ScrollView(this@OperationsPlanningActivity).apply { addView(body) },
                LinearLayout.LayoutParams(-1,0,1f))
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
            Snapshot(rows, sites, warnings.distinct())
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
        val data = snapshot ?: run { body.addView(text("Caricamento lavorazioni…")); return }
        data.warnings.forEach { body.addView(text(it).apply { setTextColor(Ge360Brand.Warning) }) }
        body.addView(geActionBar(*OperationsPeriod.values().map { period ->
            geSecondaryButton(when(period) {
                OperationsPeriod.DAY -> "Giorno"
                OperationsPeriod.WEEK -> "Settimana"
                OperationsPeriod.MONTH -> "Mese"
            }) { mode = period; selected = null; render() }.apply { isEnabled = !busy && period != mode }
        }.toTypedArray()))
        body.addView(geSecondaryButton("Vai a oggi") { anchor = LocalDate.now(); selected = null; render() })
        if (contextSite.isBlank()) {
            body.addView(geSecondaryButton("Cantiere: " + (data.sites.firstOrNull { it.first == site }?.second ?: if(site==null) "Tutti" else "Non disponibile")) {
                val options = listOf(null to "Tutti i cantieri") + data.sites
                MaterialAlertDialogBuilder(this).setTitle("Filtra cantieri")
                    .setItems(options.map { it.second }.toTypedArray()) { _, i -> site = options[i].first; render() }.show()
            })
        }
        val owners = data.rows.map { it.item.ownerLabel }.filter { it.isNotBlank() }.distinct().sorted()
        body.addView(geSecondaryButton("Referente: " + (owner ?: "Tutti")) {
            val options = listOf(null) + owners
            MaterialAlertDialogBuilder(this).setTitle("Referenti registrati")
                .setItems(options.map { it ?: "Tutti" }.toTypedArray()) { _, i -> owner = options[i]; render() }.show()
        })
        val filtered = data.rows.filter { (site==null || it.item.jobsiteUuid==site) &&
            (owner==null || it.item.ownerLabel==owner) && it.item.state!=OperationsExecutionState.NOT_NEEDED }
        if (mode == OperationsPeriod.DAY) {
            body.addView(geActionBar(geSecondaryButton("‹") { anchor=anchor.minusDays(1); render() },
                geSecondaryButton(anchor.format(format)) {
                    DatePickerDialog(this,{_,y,m,d -> anchor=LocalDate.of(y,m+1,d); render()},
                        anchor.year,anchor.monthValue-1,anchor.dayOfMonth).show()
                },geSecondaryButton("›") { anchor=anchor.plusDays(1); render() }))
        } else {
            body.addView(AgendaCalendar.panel(this, if (mode==OperationsPeriod.MONTH) "Mese" else "Settimana",
                at(anchor),selected?.let(::at),emptyList(),filtered.mapNotNull { it.item.plannedDate?.let(::at) },
                onMove = { step -> anchor=if(mode==OperationsPeriod.MONTH) anchor.plusMonths(step.toLong()) else anchor.plusWeeks(step.toLong()); selected=null; render() },
                onSelect = { epoch -> selected=epoch?.let(::local); render() }))
        }
        val result = OperationsPlanningPolicy.select(data.rows,mode,anchor,selected,LocalDate.now(),site,owner)
        body.addView(text("PROGRAMMATE · " + result.dated.size,true))
        if (result.dated.isEmpty()) body.addView(text(if(data.warnings.isEmpty()) "Nessuna lavorazione nel periodo" else "Nessuna lavorazione verificata nel periodo"))
        result.dated.groupBy { it.item.plannedDate }.forEach { (date,rows) ->
            body.addView(text(date?.format(format).orEmpty(),true))
            sectionRows("dated:"+date, rows)
        }
        body.addView(text("ARRETRATE FUORI DAL PERIODO · " + result.overdue.size,true))
        sectionRows("overdue",result.overdue)
        body.addView(text("SENZA DATA · " + result.undated.size,true))
        sectionRows("undated",result.undated)
        body.addView(geSecondaryButton("Agenda e appuntamenti") {
            startActivity(Intent(this,AgendaActivity::class.java).apply {
                putExtra(Ge360Contracts.EXTRA_JOBSITE_ID,contextSite)
                putExtra(Ge360Contracts.EXTRA_CLIENT_ID,contextClient)
            })
        })
        if(data.warnings.isNotEmpty()) body.addView(geSecondaryButton("Riprova lettura") { reload() })
    }

    private fun sectionRows(key:String,rows:List<PlanningRow>) {
        val all = key in expanded
        (if(all) rows else rows.take(12)).forEach { row ->
            val item = row.item
            body.addView(LinearLayout(this).apply {
                orientation=LinearLayout.VERTICAL
                setPadding(dp(8),dp(10),dp(8),dp(10))
                addView(text(item.title,true))
                val state = when(item.state) {
                    OperationsExecutionState.TODO -> "Da fare"
                    OperationsExecutionState.IN_PROGRESS -> "In corso"
                    OperationsExecutionState.BLOCKED -> "Bloccata"
                    OperationsExecutionState.COMPLETED -> "Completata"
                    OperationsExecutionState.NOT_NEEDED -> "Non necessaria"
                }
                addView(text(listOfNotNull(row.siteLabel,item.plannedDate?.format(format) ?: "Senza data",
                    state,item.ownerLabel.takeIf { it.isNotBlank() },item.categoryLabel).joinToString(" · ")))
                val move = geSecondaryButton("Sposta") { move(row) }.apply { isEnabled = item.isOpen && !busy }
                val history = geSecondaryButton("Storico") { history(row) }.apply { isEnabled = !busy }
                addView(geActionBar(move,history))
            })
        }
        if(rows.size>12) body.addView(geSecondaryButton(if(all) "Mostra meno" else "Mostra altre " + (rows.size-12)) {
            if(all) expanded.remove(key) else expanded.add(key); render()
        })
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

    private fun saveWithReason(row:PlanningRow,date:LocalDate?,reason:String) {
        if(busy) return
        val item=row.item
        val app=applicationContext
        busy=true; render()
        geLoad(work={
            if(item.jobsiteUuid!=QuickCapturePolicy.GENERAL_SCOPE) JobsiteStore(app).use { jobs ->
                val job=jobs.getByGe360Id(item.jobsiteUuid) ?: error("Cantiere non presente")
                require(job.status!=JobsiteStore.STATUS_ARCHIVED)
            }
            JobsiteWorkflowStore(app).use { it.rescheduleOperations(item,date,reason) }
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
