package it.edilmilan.ge360.agenda

import android.app.DatePickerDialog
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.EditText
import android.widget.Toast
import android.widget.ArrayAdapter
import android.widget.Spinner
import android.widget.CheckBox
import android.text.InputType
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.giornata.*
import it.edilmilan.ge360.core.common.ui.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Crew planning only; existing DailyStore owns all actual sessions and assignments. */
class CrewPlannerActivity : AppCompatActivity() {
    private data class Snapshot(val people:List<PersonnelRecord>,val jobs:List<JobsiteRecord>,
        val assignments:List<PersonnelAssignment>,val availability:List<CrewAvailability>,val crews:List<CrewPreset>,
        val warnings:List<String>)
    private val loader=GeReadLoader<Snapshot>()
    private lateinit var body:LinearLayout
    private var monday=WeeklySitePlanner.mondayOf(LocalDate.now())
    private var selected=LocalDate.now()
    private var snapshot:Snapshot?=null
    private var busy=false
    private val format=DateTimeFormatter.ofPattern("EEE d MMM",Locale.ITALY)

    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        (savedInstanceState?.getString("day") ?: intent.getStringExtra(EXTRA_DAY))?.let { raw -> runCatching { LocalDate.parse(raw) }.getOrNull() }?.let { selected=it; monday=WeeklySitePlanner.mondayOf(selected) }
        setContentView(geScreen().apply {
            addView(buildScreenHeaderWithSubtitle(this@CrewPlannerActivity,"Squadre e disponibilità","Programmazione, non presenze",onBack={finish()}))
            body=LinearLayout(this@CrewPlannerActivity).apply { orientation=LinearLayout.VERTICAL }
            addView(ScrollView(this@CrewPlannerActivity).apply { addView(body) },LinearLayout.LayoutParams(-1,0,1f))
        })
    }
    override fun onSaveInstanceState(outState:Bundle) { outState.putString("day",selected.toString()); super.onSaveInstanceState(outState) }
    override fun onResume() { super.onResume(); reload() }
    override fun onStop() { loader.cancel(); super.onStop() }

    private fun reload() {
        snapshot=null; render()
        val from=monday; val app=applicationContext
        loader.submit(work={
            val warnings=mutableListOf<String>()
            val jobs=runCatching { JobsiteStore(app).use { it.list() } }.onFailure { warnings+="Cantieri non disponibili" }
                .getOrDefault(emptyList()).filter { it.status!=JobsiteStore.STATUS_ARCHIVED && it.status!=JobsiteStore.STATUS_COMPLETED }
            DailyStore(app).use { store ->
                Snapshot(store.personnel(),jobs,store.assignments(from,from.plusDays(6),includeCancelled=true),
                    store.crewAvailability(from,from.plusDays(6)),store.crewPresets(),warnings)
            }
        }) { result ->
            result.onSuccess { snapshot=it; render() }.onFailure {
                body.removeAllViews(); body.addView(text("Programmazione non disponibile. Nessun dato modificato."))
                body.addView(geSecondaryButton("Riprova") { reload() })
            }
        }
    }
    private fun text(value:String,bold:Boolean=false)=geSignatureText(value,if(bold) GeType.H3 else GeType.BODY_SM,bold)
    private fun hours(min:Long)=String.format(Locale.ITALY,"%.2f h",min/60.0)
    private fun changeWeek(step:Long) { selected=selected.plusWeeks(step); monday=WeeklySitePlanner.mondayOf(selected); reload() }
    private fun render() {
        body.removeAllViews()
        body.addView(geActionBar(geSecondaryButton("‹") { changeWeek(-1) }.apply { isEnabled=!busy },
            geSecondaryButton("Oggi") { selected=LocalDate.now(); monday=WeeklySitePlanner.mondayOf(selected); reload() }.apply { isEnabled=!busy },
            geSecondaryButton("›") { changeWeek(1) }.apply { isEnabled=!busy }))
        body.addView(text(monday.format(format)+" – "+monday.plusDays(6).format(format),true))
        val data=snapshot ?: run { body.addView(text("Caricamento…")); return }
        data.warnings.forEach { body.addView(text(it)) }
        body.addView(geSecondaryButton("Giorno: "+selected.format(format)) {
            val days=(0..6).map { monday.plusDays(it.toLong()) }
            MaterialAlertDialogBuilder(this).setTitle("Scegli giorno")
                .setItems(days.map { it.format(format) }.toTypedArray()) { _,i -> selected=days[i]; render() }.show()
        }.apply { isEnabled=!busy })
        body.addView(gePrimaryButton("+ Assegna persone / squadra") { assignmentDialog(data) }.apply { isEnabled=!busy })
        body.addView(geSecondaryButton("+ Salva nuova squadra") { crewDialog(data) }.apply { isEnabled=!busy })
        body.addView(text("PERSONE · CARICO SETTIMANALE",true))
        if(data.people.isEmpty()) body.addView(text("Nessuna persona registrata. Usa il modulo Collaboratori."))
        data.people.forEach { person ->
            val id=person.ge360Id
            val loads=(0..6).map { offset ->
                val date=monday.plusDays(offset.toLong())
                CrewPlanningPolicy.load(id,date,data.assignments,data.availability.firstOrNull { it.personnelId==id && it.date==date })
            }
            val current=loads[(selected.toEpochDay()-monday.toEpochDay()).toInt()]
            body.addView(text(person.name + if(person.active) "" else " · Non attiva",true))
            body.addView(text("Settimana: "+hours(loads.sumOf { it.plannedMinutes })+" previste · "+
                loads.count { it.overCapacity }+" giorni oltre capacità"))
            body.addView(text("Giorno: "+hours(current.plannedMinutes)+" / "+hours(current.capacityMinutes.toLong())+
                (current.availabilityReason?.let { " · "+it } ?: " · capacità indicativa")+
                (if(current.overCapacity) " · Oltre capacità" else "")+
                (if(current.multipleSites) " · Più cantieri (orari da verificare)" else "")))
            data.assignments.filter { it.personnelId==id && it.workDate==selected.toString() &&
                it.status!=PersonnelAssignment.STATUS_CANCELLED }.forEach { a ->
                body.addView(text(a.jobsiteTitle.ifBlank { a.jobsiteCode }+" · "+hours(a.plannedMinutes.toLong())+
                    if(a.note.isBlank()) "" else " · "+a.note))
            }
            body.addView(geSecondaryButton("Disponibilità · "+person.name) { availabilityDialog(person,current) }.apply { isEnabled=!busy })
        }
        body.addView(text("SQUADRE SALVATE",true))
        data.crews.forEach { crew ->
            val names=crew.memberIds.map { id -> data.people.firstOrNull { it.ge360Id==id }?.name ?: "Persona non presente" }
            body.addView(text(crew.name+": "+names.joinToString(", ")))
        }
    }

    private fun peopleDialog(data:Snapshot,title:String,done:(List<String>)->Unit) {
        val people=data.people.filter { it.active && it.ge360Id.isNotBlank() }
        if(people.isEmpty()) { toast("Nessuna persona attiva"); return }
        val checked=BooleanArray(people.size)
        MaterialAlertDialogBuilder(this).setTitle(title).setMultiChoiceItems(people.map { it.name }.toTypedArray(),checked) { _,i,value -> checked[i]=value }
            .setNegativeButton("Annulla",null).setPositiveButton("Continua") { _,_ ->
                val ids=people.filterIndexed { index,_ -> checked[index] }.map { it.ge360Id }
                if(ids.isEmpty()) toast("Seleziona almeno una persona") else done(ids)
            }.show()
    }

    private fun crewDialog(data:Snapshot) {
        peopleDialog(data,"Componi squadra") { ids ->
            val name=EditText(this).apply { hint="Nome squadra" }
            val dialog=MaterialAlertDialogBuilder(this).setTitle("Salva squadra").setView(name)
                .setNegativeButton("Annulla",null).setPositiveButton("Salva",null).create()
            dialog.setOnShowListener { dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val value=name.text.toString().trim()
                if(value.isBlank() || value.length>100) { name.error="Nome da 1 a 100 caratteri"; return@setOnClickListener }
                dialog.dismiss()
                write { DailyStore(applicationContext).use { it.saveCrewPreset(value,ids) }; Unit }
            } }
            dialog.show()
        }
    }

    private fun assignmentDialog(data:Snapshot) {
        if(data.jobs.isEmpty()) { toast("Nessun cantiere disponibile"); return }
        val options=listOf("Scegli persone") + data.crews.map { it.name }
        MaterialAlertDialogBuilder(this).setTitle("Assegna").setItems(options.toTypedArray()) { _,i ->
            if(i==0) peopleDialog(data,"Seleziona persone") { ids -> planDialog(data,ids) }
            else planDialog(data,data.crews[i-1].memberIds)
        }.setNegativeButton("Annulla",null).show()
    }

    private fun planDialog(data:Snapshot,ids:List<String>) {
        val date=selected
        val form=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(16),dp(8),dp(16),dp(8)) }
        val jobs=Spinner(this).apply { adapter=ArrayAdapter(this@CrewPlannerActivity,android.R.layout.simple_spinner_dropdown_item,data.jobs.map { it.displayTitle() }) }
        val duration=EditText(this).apply { hint="Ore per persona (es. 4,5)"; inputType=InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL; setText("8") }
        val note=EditText(this).apply { hint="Lavorazione / istruzioni (facoltativo)" }
        val confirm=CheckBox(this).apply { text="Ho verificato eventuali più cantieri e superamenti della capacità" }
        form.addView(text(date.format(format)+" · "+ids.size+" persone",true))
        form.addView(jobs); form.addView(duration); form.addView(note); form.addView(confirm)
        val dialog=MaterialAlertDialogBuilder(this).setTitle("Pianifica squadra").setView(ScrollView(this).apply { addView(form) })
            .setNegativeButton("Annulla",null).setPositiveButton("Salva",null).create()
        dialog.setOnShowListener { dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val raw=duration.text.toString().replace(',','.').toDoubleOrNull()
            if(raw==null || !raw.isFinite() || raw !in 0.25..12.0 || raw*4!=(raw*4).toInt().toDouble()) {
                duration.error="Da 0,25 a 12 ore, a quarti d'ora"; return@setOnClickListener
            }
            val request=CrewBatchRequest(ids,date,(raw*60).toInt(),note.text.toString().trim())
            val job=data.jobs[jobs.selectedItemPosition]
            val allowed=confirm.isChecked
            val check=runCatching { CrewPlanningPolicy.checkNew(request,job.ge360Id,data.assignments,data.availability,allowed) }
            if(check.isFailure) { toast(check.exceptionOrNull()?.message ?: "Piano non valido"); return@setOnClickListener }
            dialog.dismiss()
            write {
                val current=JobsiteStore(applicationContext).use { it.getByGe360Id(job.ge360Id) }
                    ?: error("Cantiere non presente")
                require(current.status!=JobsiteStore.STATUS_ARCHIVED && current.status!=JobsiteStore.STATUS_COMPLETED)
                DailyStore(applicationContext).use { it.saveCrewBatch(current,request,allowed) }
                Unit
            }
        } }
        dialog.show()
    }

    private fun availabilityDialog(person:PersonnelRecord,current:CrewDayLoad) {
        val date=selected
        val form=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(16),dp(8),dp(16),dp(8)) }
        val choices=listOf("Disponibile (8 h)","Ferie (0 h)","Assente (0 h)","Capacità personalizzata")
        val picker=Spinner(this).apply { adapter=ArrayAdapter(this@CrewPlannerActivity,android.R.layout.simple_spinner_dropdown_item,choices) }
        val capacity=EditText(this).apply { inputType=InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            hint="Ore se personalizzata"; setText((current.capacityMinutes/60.0).toString()) }
        form.addView(text("Le assegnazioni esistenti non vengono cancellate."))
        form.addView(picker); form.addView(capacity)
        val dialog=MaterialAlertDialogBuilder(this).setTitle(person.name+" · "+date.format(format)).setView(form)
            .setNegativeButton("Annulla",null).setPositiveButton("Salva",null).create()
        dialog.setOnShowListener { dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val index=picker.selectedItemPosition
            val raw=capacity.text.toString().replace(',','.').toDoubleOrNull()
            if(index==3 && (raw==null || !raw.isFinite() || raw !in 0.0..24.0 || raw*4!=(raw*4).toInt().toDouble())) {
                capacity.error="Da 0 a 24 ore, a quarti d'ora"; return@setOnClickListener
            }
            val minutes=when(index) { 0->480; 1,2->0; else->((raw ?: 0.0)*60).toInt() }
            dialog.dismiss()
            write { DailyStore(applicationContext).use { it.setCrewAvailability(person.ge360Id,date,minutes,choices[index]) } }
        } }
        dialog.show()
    }
    private fun write(work:()->Unit) {
        if(busy) return
        busy=true; render()
        geLoad(work=work) { result ->
            busy=false; toast(if(result.isSuccess) "Pianificazione salvata" else result.exceptionOrNull()?.message ?: "Salvataggio non confermato")
            reload()
        }
    }
    private fun toast(value:String)=Toast.makeText(this,value,Toast.LENGTH_LONG).show()

    companion object { const val EXTRA_DAY = "ge360.crew.day" }
}
