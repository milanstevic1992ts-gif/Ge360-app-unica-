package it.edilmilan.ge360.centrocantiere

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.os.Handler
import android.os.Looper
import kotlin.concurrent.thread
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import it.edilmilan.ge360.attrezzi.MaterialInventoryStore
import it.edilmilan.ge360.attrezzi.MaterialStockItem
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import it.edilmilan.ge360.core.common.ui.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

/** One offline composer for Home, Jarvis and Calendar. The host verifies scope and
 * commits the canonical workflow record. No financial or personnel assignment writes. */
class OperationsQuickTaskDialog(
    private val context: Context,
    private val sites: List<Pair<String,String>>,
    private val suggestions: Map<String,List<String>>,
    private val preferredScope: String?,
    private val initialDate: LocalDate? = LocalDate.now(),
    private val defaultCategory: OperationsCategory = OperationsCategory.GENERAL,
    private val allowedCategories: Set<OperationsCategory> = OperationsCategory.values().toSet(),
    private val initialTitle: String = "",
    private val submit: (QuickCaptureRequest,(Result<Unit>)->Unit)->Unit
) {
    fun show():AlertDialog {
        val scopes=listOf("" to "Scegli cantiere")+sites.filter { it.first.isNotBlank() }.distinctBy { it.first }
        val categories=(listOf(defaultCategory)+OperationsCategory.values().filter { it!=defaultCategory }).filter { it in allowedCategories }
        require(categories.isNotEmpty())
        val body=LinearLayout(context).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(context.dp(20),context.dp(8),context.dp(20),context.dp(12))
        }
        fun label(value:String)=TextView(context).apply { text=value; textSize=13f; setTextColor(Ge360Brand.Text) }
        fun spinner(values:List<String>)=Spinner(context).apply {
            adapter=ArrayAdapter(context,android.R.layout.simple_spinner_dropdown_item,values)
            minimumHeight=context.dp(48)
        }
        val title=EditText(context).apply {
            applyGe360Input(); hint="Es. portare il laser"; isSingleLine=true
            filters=arrayOf(android.text.InputFilter.LengthFilter(180)); setText(initialTitle)
        }
        val site=spinner(scopes.map { it.second })
        site.setSelection(scopes.indexOfFirst { it.first==preferredScope }.coerceAtLeast(0))
        if(scopes.size==2 && defaultCategory != OperationsCategory.TRANSPORT) site.setSelection(1)
        body.addView(label("Cosa devi fare?")); body.addView(title)
        body.addView(label("Dove?")); body.addView(site)
        val reuse=context.geSecondaryButton("Riusa una lavorazione precedente") {
            val values=suggestions[scopes.getOrNull(site.selectedItemPosition)?.first].orEmpty().take(5)
            if(values.isNotEmpty()) MaterialAlertDialogBuilder(context).setTitle("Attività precedenti")
                .setItems(values.toTypedArray()) { _,i -> title.setText(values[i]); title.setSelection(title.text.length) }.show()
        }
        body.addView(reuse)
        fun updateReuse() { reuse.visibility=if(suggestions[scopes.getOrNull(site.selectedItemPosition)?.first].isNullOrEmpty()) View.GONE else View.VISIBLE }
        var extra=QuickTaskDetails()
        var lastScope=scopes.getOrNull(site.selectedItemPosition)?.first.orEmpty()
        var refreshExtra:()->Unit={}
        var choosing=false
        site.onItemSelectedListener=object:AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent:AdapterView<*>?,view:View?,position:Int,id:Long) {
                val next=scopes.getOrNull(position)?.first.orEmpty()
                if(next!=lastScope) { extra=extra.copy(documentIds=emptyList(),photoIds=emptyList()); lastScope=next; refreshExtra() }
                updateReuse()
            }
            override fun onNothingSelected(parent:AdapterView<*>?)=updateReuse()
        }
        updateReuse()
        var date:LocalDate?=initialDate
        var days=1
        val format=DateTimeFormatter.ofPattern("EEE d MMM yyyy",Locale.ITALY)
        fun dateLabel()=when(date) {
            null -> "Senza data"
            LocalDate.now() -> "Oggi · "+date!!.format(format)
            LocalDate.now().plusDays(1) -> "Domani · "+date!!.format(format)
            else -> date!!.format(format)
        }
        val dateButton=context.geSecondaryButton(dateLabel()+" ▾") {}
        val durationButton=context.geSecondaryButton("Durata: 1 giorno") {}
        fun redrawDate() {
            dateButton.text=dateLabel()+" ▾"
            durationButton.text="Durata: "+days+if(days==1) " giorno" else " giorni"
            durationButton.isEnabled=date!=null
        }
        dateButton.setOnClickListener {
            MaterialAlertDialogBuilder(context).setTitle("Quando?")
                .setItems(arrayOf("Oggi","Domani","Scegli data","Senza data")) { _,i ->
                    when(i) {
                        0 -> { date=LocalDate.now(); redrawDate() }
                        1 -> { date=LocalDate.now().plusDays(1); redrawDate() }
                        2 -> {
                            val d=date ?: initialDate ?: LocalDate.now()
                            DatePickerDialog(context,{_,y,m,day -> date=LocalDate.of(y,m+1,day); redrawDate()},d.year,d.monthValue-1,d.dayOfMonth).show()
                        }
                        3 -> { date=null; days=1; extra=extra.withoutTime(); refreshExtra(); redrawDate() }
                    }
                }.show()
        }
        durationButton.setOnClickListener {
            val start=date ?: return@setOnClickListener
            MaterialAlertDialogBuilder(context).setTitle("Durata della lavorazione")
                .setItems(arrayOf("1 giorno","2 giorni","3 giorni","5 giorni","Scegli data finale")) { _,i ->
                    if(i==4) {
                        val end=start.plusDays(days.toLong()-1)
                        DatePickerDialog(context,{_,y,m,d ->
                            val chosen=LocalDate.of(y,m+1,d)
                            if(chosen<start || chosen>start.plusDays(365)) Toast.makeText(context,"Data finale non valida",Toast.LENGTH_SHORT).show()
                            else { days=java.time.temporal.ChronoUnit.DAYS.between(start,chosen).toInt()+1; redrawDate() }
                        },end.year,end.monthValue-1,end.dayOfMonth).show()
                    } else { days=listOf(1,2,3,5)[i]; redrawDate() }
                }.show()
        }
        body.addView(label("Quando?")); body.addView(dateButton)
        val details=LinearLayout(context).apply { orientation=LinearLayout.VERTICAL; visibility=View.GONE }
        val category=spinner(categories.map { it.label })
        val note=EditText(context).apply {
            applyGe360Input(); hint="Nota, materiali da portare, dettagli…"; minLines=2
            filters=arrayOf(android.text.InputFilter.LengthFilter(2000))
        }
        val owner=EditText(context).apply {
            applyGe360Input(); hint="Referente (facoltativo)"; isSingleLine=true
            filters=arrayOf(android.text.InputFilter.LengthFilter(120))
        }
        details.addView(durationButton); details.addView(label("Categoria")); details.addView(category)
        val peopleButton=context.geSecondaryButton("Dipendenti") {}
        val priority=spinner(listOf("Normale","Bassa","Alta","Urgente"))
        val timeButton=context.geSecondaryButton("Orario: non impostato") {}
        val timeDuration=context.geSecondaryButton("Durata oraria") {}
        val reminder=context.geSecondaryButton("Promemoria: nessuno") {}
        val materials=context.geSecondaryButton("Materiali") {}
        val amountsButton=context.geSecondaryButton("Quantità materiali") {}
        val documents=context.geSecondaryButton("Documenti") {}
        val photos=context.geSecondaryButton("Foto") {}
        refreshExtra={
            peopleButton.text="Dipendenti · "+extra.personnelIds.size
            materials.text="Materiali · "+extra.materialIds.size
            amountsButton.text="Quantità materiali · "+extra.materialAmounts.size+"/"+extra.materialIds.size
            documents.text="Documenti · "+extra.documentIds.size
            photos.text="Foto · "+extra.photoIds.size
            timeButton.text="Orario: "+(extra.timeLabel() ?: "non impostato")
            timeDuration.text="Durata oraria: "+extra.durationMinutes+" min"
            reminder.text="Promemoria: "+(extra.reminderLead?.let { "$it min prima" } ?: "nessuno")
        }
        fun pick(caption:String,selected:List<String>,loader:()->List<Pair<String,String>>,apply:(List<String>)->Unit) {
            if(choosing) return
            choosing=true
            val scopeAtOpen=lastScope
            thread(name="ge360-task-reference-picker",isDaemon=true) {
                val result=runCatching { loader().distinctBy { it.first }.sortedBy { it.second } }
                Handler(Looper.getMainLooper()).post {
                    choosing=false
                    if(!body.isAttachedToWindow || scopeAtOpen!=lastScope) return@post
                    result.onSuccess { options ->
                        if(options.isEmpty()) { Toast.makeText(context,"Nessun elemento disponibile",Toast.LENGTH_SHORT).show(); return@onSuccess }
                        val checked=BooleanArray(options.size){options[it].first in selected}
                        MaterialAlertDialogBuilder(context).setTitle(caption)
                            .setMultiChoiceItems(options.map { it.second }.toTypedArray(),checked){_,i,b -> checked[i]=b}
                            .setNegativeButton("Annulla",null).setPositiveButton("Applica"){_,_->
                                val chosen=options.filterIndexed { i,_ -> checked[i] }.map { it.first }
                                if(chosen.size>50) Toast.makeText(context,"Massimo 50 riferimenti",Toast.LENGTH_SHORT).show()
                                else { apply(chosen); refreshExtra() }
                            }.show()
                    }.onFailure { Toast.makeText(context,"Archivio non disponibile",Toast.LENGTH_SHORT).show() }
                }
            }
        }
        peopleButton.setOnClickListener { pick("Dipendenti",extra.personnelIds,{QuickTaskReferences.people(context.applicationContext)}) { extra=extra.copy(personnelIds=it) } }
        materials.setOnClickListener { pick("Materiali necessari",extra.materialIds,{QuickTaskReferences.materials(context.applicationContext)}) { ids -> extra=extra.copy(materialIds=ids,materialAmounts=extra.materialAmounts.filterKeys { it in ids }) } }
        amountsButton.setOnClickListener {
            if(choosing) return@setOnClickListener
            val ids=extra.materialIds.toList()
            if(ids.isEmpty()) { Toast.makeText(context,"Scegli prima i materiali",Toast.LENGTH_SHORT).show(); return@setOnClickListener }
            choosing=true
            thread(name="ge360-material-amounts",isDaemon=true) {
                val loaded:Result<List<MaterialStockItem>> = runCatching { MaterialInventoryStore(context.applicationContext).use { store ->
                    ids.map { id -> requireNotNull(store.findByGe360(id)).also { require(it.active) } }
                } }
                Handler(Looper.getMainLooper()).post {
                    choosing=false
                    if(!body.isAttachedToWindow || ids!=extra.materialIds) return@post
                    loaded.onSuccess { rows ->
                        val fields=LinearLayout(context).apply { orientation=LinearLayout.VERTICAL; setPadding(context.dp(20),context.dp(8),context.dp(20),context.dp(12)) }
                        val editors:Map<String,Pair<EditText,String>> = rows.associate { m ->
                            fields.addView(label(m.name+" · "+m.unit))
                            val input=EditText(context).apply {
                                applyGe360Input(); hint="Quantità (facoltativa)"
                                inputType=android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
                                setText(extra.materialAmounts[m.ge360Id]?.quantity.orEmpty())
                            }
                            fields.addView(input); m.ge360Id to (input to m.unit)
                        }
                        val d=MaterialAlertDialogBuilder(context).setTitle("Fabbisogno totale attività").setView(ScrollView(context).apply { addView(fields) })
                            .setNegativeButton("Annulla",null).setPositiveButton("Applica",null).create()
                        d.setOnShowListener { d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener applyAmounts@{
                            val amounts=mutableMapOf<String,PlannedMaterialAmount>()
                            for((id,pair) in editors) {
                                val raw=pair.first.text.toString()
                                if(raw.isNotBlank()) {
                                    val parsed=runCatching { PlannedMaterialAmount.parse(raw,pair.second) }.getOrNull()
                                    if(parsed==null) { pair.first.error="Quantità positiva non valida"; return@applyAmounts }
                                    amounts[id]=parsed
                                }
                            }
                            extra=extra.copy(materialAmounts=amounts.toMap()); refreshExtra(); d.dismiss()
                        } }
                        d.show()
                    }.onFailure { Toast.makeText(context,"Materiali non disponibili",Toast.LENGTH_SHORT).show() }
                }
            }
        }
        documents.setOnClickListener { val scope=lastScope; pick("Documenti del cantiere",extra.documentIds,{QuickTaskReferences.documents(context.applicationContext,scope)}) { extra=extra.copy(documentIds=it) } }
        photos.setOnClickListener { val scope=lastScope; pick("Foto del cantiere",extra.photoIds,{QuickTaskReferences.photos(context.applicationContext,scope)}) { extra=extra.copy(photoIds=it) } }
        timeButton.setOnClickListener {
            if(date==null) { Toast.makeText(context,"Scegli una data",Toast.LENGTH_SHORT).show(); return@setOnClickListener }
            MaterialAlertDialogBuilder(context).setTitle("Orario lavorazione").setItems(arrayOf("Imposta ora","Senza orario")){_,i->
                if(i==1){extra=extra.withoutTime();refreshExtra()}
                else {val m=extra.startMinute ?: 480; TimePickerDialog(context,{_,h,n->
                    extra=extra.copy(startMinute=h*60+n,durationMinutes=0);refreshExtra()
                },m/60,m%60,true).show()}
            }.show()
        }
        timeDuration.setOnClickListener {
            val m=extra.startMinute
            if(m==null) {Toast.makeText(context,"Imposta prima l'orario",Toast.LENGTH_SHORT).show();return@setOnClickListener}
            val choices=listOf(0,15,30,60,90,120,180,240,480).filter { m+it<=1440 }
            MaterialAlertDialogBuilder(context).setTitle("Durata oraria").setItems(choices.map { "$it min" }.toTypedArray()){_,i->
                extra=extra.copy(durationMinutes=choices[i]);refreshExtra()
            }.show()
        }
        reminder.setOnClickListener {
            if(extra.startMinute==null) {Toast.makeText(context,"Imposta prima l'orario",Toast.LENGTH_SHORT).show();return@setOnClickListener}
            val values=listOf<Int?>(null,0,15,30,60,1440)
            MaterialAlertDialogBuilder(context).setTitle("Promemoria nel calendario").setItems(values.map { it?.let { n -> "$n min prima" } ?: "Nessuno" }.toTypedArray()){_,i->
                extra=extra.copy(reminderLead=values[i]);refreshExtra()
            }.show()
        }
        details.addView(owner); details.addView(peopleButton); details.addView(label("Priorità"));details.addView(priority)
        details.addView(timeButton);details.addView(timeDuration);details.addView(reminder)
        details.addView(materials);details.addView(amountsButton);details.addView(documents);details.addView(photos);details.addView(note)
        refreshExtra()
        val toggle=context.geSecondaryButton("+ Dettagli facoltativi") {}
        toggle.setOnClickListener {
            details.visibility=if(details.visibility==View.VISIBLE) View.GONE else View.VISIBLE
            toggle.text=if(details.visibility==View.VISIBLE) "− Dettagli facoltativi" else "+ Dettagli facoltativi"
        }
        body.addView(toggle); body.addView(details)
        val error=label("").apply { visibility=View.GONE; setTextColor(Ge360Brand.Danger) }
        body.addView(error)
        val dialog=MaterialAlertDialogBuilder(context).setTitle("Nuova attività")
            .setView(ScrollView(context).apply { addView(body) })
            .setPositiveButton("Salva",null).setNeutralButton("Salva e altra",null).setNegativeButton("Annulla",null).create()
        var session=QuickTaskSubmission()
        var busy=false
        fun enableTree(v:View,enabled:Boolean) {
            v.isEnabled=enabled
            if(v is ViewGroup) for(i in 0 until v.childCount) enableTree(v.getChildAt(i),enabled)
        }
        fun buttons(enabled:Boolean) {
            listOf(AlertDialog.BUTTON_POSITIVE,AlertDialog.BUTTON_NEUTRAL,AlertDialog.BUTTON_NEGATIVE).forEach { dialog.getButton(it).isEnabled=enabled }
        }
        dialog.setOnShowListener {
            fun save(another:Boolean) {
                if(busy || choosing) return
                val scope=scopes.getOrNull(site.selectedItemPosition)?.first.orEmpty()
                if(scope.isBlank()) { error.text="Scegli un cantiere o attività aziendale"; error.visibility=View.VISIBLE; return }
                if(title.text.isBlank()) { title.error="Scrivi cosa devi fare"; return }
                val request=runCatching { session.freeze(scope,title.text.toString(),date,days,
                    categories[category.selectedItemPosition.coerceIn(0,categories.lastIndex)],note.text.toString(),owner.text.toString(),
                    extra.copy(priority=listOf("NORMAL","LOW","HIGH","URGENT")[priority.selectedItemPosition.coerceIn(0,3)])) }.getOrElse {
                    error.text="Controlla titolo, note, assegnazioni e orari (titolo massimo 180 caratteri, note 2000)."
                    error.visibility=View.VISIBLE
                    return
                }
                busy=true; dialog.setCancelable(false); enableTree(body,false); buttons(false)
                error.text="Salvataggio…"; error.visibility=View.VISIBLE
                submit(request) { result ->
                    busy=false
                    if(dialog.isShowing) {
                        dialog.setCancelable(true); buttons(true)
                        result.onSuccess {
                            if(request.details.reminderLead!=null && android.os.Build.VERSION.SDK_INT>=33 && context is android.app.Activity && context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED) {
                                val activity=context as? ComponentActivity
                                if(activity!=null) {
                                    runCatching {
                                        lateinit var launcher:ActivityResultLauncher<String>
                                        launcher=activity.activityResultRegistry.register("ge360-reminder-"+UUID.randomUUID(),ActivityResultContracts.RequestPermission()) { granted:Boolean ->
                                            if(granted) context.applicationContext.sendBroadcast(android.content.Intent("it.edilmilan.ge360.agenda.WORKFLOW_CHANGED").setPackage(context.packageName))
                                            launcher.unregister()
                                        }
                                        launcher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                                    }.onFailure { Toast.makeText(context,"Abilita le notifiche dalle impostazioni Android",Toast.LENGTH_LONG).show() }
                                } else context.requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),7313)
                            }
                            if(!another) dialog.dismiss()
                            else {
                                session=QuickTaskSubmission()
                                enableTree(body,true)
                                title.setText(""); note.setText(""); owner.setText("")
                                category.setSelection(0); priority.setSelection(0); extra=QuickTaskDetails(); refreshExtra(); days=1; redrawDate()
                                details.visibility=View.GONE; toggle.text="+ Dettagli facoltativi"
                                error.visibility=View.GONE; title.requestFocus()
                            }
                        }.onFailure {
                            error.text="Salvataggio non confermato. Riprova con gli stessi dati o annulla e verifica il calendario."
                            error.visibility=View.VISIBLE
                            // Keep frozen payload and disabled inputs; cancel remains explicit.
                        }
                    }
                }
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { save(false) }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { save(true) }
            title.requestFocus()
            dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        dialog.show()
        return dialog
    }
}
