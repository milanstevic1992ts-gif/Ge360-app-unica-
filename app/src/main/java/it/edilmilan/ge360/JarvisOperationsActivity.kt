package it.edilmilan.ge360

import it.edilmilan.ge360.core.common.JarvisOperationalCommand
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import it.edilmilan.ge360.agenda.CrewPlannerActivity
import it.edilmilan.ge360.agenda.OperationsPlanningActivity
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.centrocantiere.*
import it.edilmilan.ge360.preventivi.EstimatesActivity
import it.edilmilan.ge360.jarvis.JarvisActivity
import it.edilmilan.ge360.core.common.ui.*
import java.time.LocalDate

/** Offline-first operational briefing. Only confirmed QuickCapture writes business data. */
class JarvisOperationsActivity:AppCompatActivity() {
    private lateinit var body:LinearLayout
    private val loader=GeReadLoader<JarvisOperationsRead>()
    private var data:JarvisOperationsRead?=null
    private var busy=false
    private var dialog:AlertDialog?=null
    private var pendingTranscript:String?=null
    private val localSpeech by lazy { LocalCommandSpeech(this) }
    private var commandEntry: AlertDialog? = null
    private var permissionTarget: android.widget.EditText? = null
    private val microphone = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val field = permissionTarget
        permissionTarget = null
        if (field != null && commandEntry?.isShowing == true) {
            if (granted) localSpeech.listen(field) else field.error = "Puoi scrivere il comando senza microfono."
        }
    }
    private fun dictateCommand(field: android.widget.EditText) {
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED)
            localSpeech.listen(field)
        else {
            permissionTarget = field
            microphone.launch(android.Manifest.permission.RECORD_AUDIO)
        }
    }
    private val sections = mutableMapOf<String, List<String>>()
    private val expanded=mutableSetOf<String>()
    private val speech=registerForActivityResult(ActivityResultContracts.StartActivityForResult()){result->
        if(result.resultCode==Activity.RESULT_OK) {
            val text=result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim().orEmpty()
            if(text.isBlank())toast("Nessuna trascrizione disponibile")
            else if(text.length>180)toast("Trascrizione troppo lunga: ripeti una sola attività per volta")
            else {
                pendingTranscript=text
                if(data!=null) offerTranscript()
            }
        }
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        if (savedInstanceState?.getBoolean("command_was_open") == true) toast("Comando interrotto. Riapri il campo per ricominciare.")
        pendingTranscript=savedInstanceState?.getString("transcript")?.takeIf{it.length in 1..180}
        setContentView(geScreen().apply{
            addView(buildScreenHeaderWithSubtitle(this@JarvisOperationsActivity,"Jarvis Operations","Briefing locale · suggerimenti da verificare",onBack={finish()}))
            body=LinearLayout(this@JarvisOperationsActivity).apply{orientation=LinearLayout.VERTICAL}
            addView(ScrollView(this@JarvisOperationsActivity).apply{addView(body)},LinearLayout.LayoutParams(-1,0,1f))
        })
    }
    override fun onResume(){super.onResume();if(!busy && dialog?.isShowing!=true)reload()}
    override fun onSaveInstanceState(outState:Bundle){outState.putBoolean("command_was_open",commandEntry?.isShowing == true);outState.putString("transcript",pendingTranscript);super.onSaveInstanceState(outState)}
    override fun onStop(){localSpeech.stop();loader.cancel();super.onStop()}
    override fun onDestroy(){commandEntry?.dismiss();dialog?.dismiss();super.onDestroy()}
    private fun text(v:String,strong:Boolean=false)=geSignatureText(v,if(strong)GeType.H3 else GeType.BODY_SM,strong)
    private fun toast(v:String)=Toast.makeText(this,v,Toast.LENGTH_LONG).show()
    private fun reload(){
        data=null;render()
        val app=applicationContext
        loader.submit(work={JarvisOperationsReader.read(app,LocalDate.now())}){result->
            result.onSuccess{data=it;render();offerTranscript()}.onFailure{
                body.removeAllViews();body.addView(text("Dati operativi non verificabili. Nessuna modifica effettuata."))
                body.addView(geSecondaryButton("Riprova"){reload()})
            }
        }
    }
    private fun render(){
        body.removeAllViews()
        val read=data ?: run{body.addView(text("Lettura dati locali…"));return}
        val s=read.summary
        body.addView(text("BRIEFING · "+s.today,true))
        if(read.warnings.isNotEmpty())body.addView(text("Dati parziali: "+read.warnings.joinToString(" · ")))
        body.addView(text("Entro oggi: "+s.due.size+" attività aperte · "+s.blocked+" impedimenti registrati · "+s.undated.size+" senza data"))
        body.addView(text("Nessuna attività è dichiarata pronta automaticamente: verifica materiali, attrezzi, personale e condizioni reali."))
        body.addView(gePrimaryButton("Comando operativo locale"){commandDialog()})
        body.addView(geSecondaryButton("Detta una nuova attività"){
            MaterialAlertDialogBuilder(this).setTitle("Riconoscimento vocale")
                .setMessage("Android può usare un servizio di riconoscimento esterno. La trascrizione sarà solo una bozza da controllare.")
                .setNegativeButton("Annulla",null).setPositiveButton("Detta"){_,_->
                    runCatching{speech.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply{
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE,"it-IT")
                        putExtra(RecognizerIntent.EXTRA_PROMPT,"Descrivi una lavorazione")
                        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,true)
                    })}.onFailure{toast("Riconoscimento vocale non disponibile. Usa il testo.")}
                }.show()
        }.apply{isEnabled=!busy})
        body.addView(geSecondaryButton("+ Scrivi attività"){openCapture("")}.apply{isEnabled=!busy})
        body.addView(geSecondaryButton("Prepara trasporto materiali"){openCapture("", OperationsCategory.TRANSPORT)})
        body.addView(geSecondaryButton("Prepara preventivo a corpo"){
            startActivity(Intent(this, EstimatesActivity::class.java)
                .putExtra(EstimatesActivity.EXTRA_LUMP_DRAFT, true))
        })
        group("ASSEGNAZIONI DI OGGI", read.assignmentsToday ?: listOf("Fonte non verificabile"))
        group("ATTIVITÀ ARRETRATE",s.overdue.map{row->row.site.label+" · "+row.task.title+" · "+row.task.plannedDate+
            " · "+JarvisOperationsPolicy.readiness(row).label+(row.impediment?.let{" · "+it} ?: "")})
        group("ATTIVITÀ DI OGGI",s.due.filter { it.task.occursOn(s.today) }.map { it.site.label+" · "+it.task.title })
        group("PIANO PROPOSTO PER DOMANI",s.tomorrow.map{row->row.site.label+" · "+row.task.title+" · "+JarvisOperationsPolicy.readiness(row).label+
            (row.impediment?.let{" · "+it} ?: "")})
        group("SETTIMANA · PROSSIMI 7 GIORNI",s.week.entries.map{it.key.toString()+" · "+it.value+" attività aperte"})
        group("SENZA DATA · da pianificare manualmente",s.undated.map{it.site.label+" · "+it.task.title})
        body.addView(text("SMART SCHEDULING · suggerimenti indicativi"))
        body.addView(text("Nessuna sovrapposizione registrata non significa personale disponibile. Verifica prima di spostare."))
        group("PROPOSTE DI RINVIO E RIPIANIFICAZIONE",if(read.warnings.isNotEmpty()) listOf("Dati parziali: suggerimenti sospesi") else s.schedulingHints)
        group("LOGISTICA · entro domani e senza data",read.logistics?.map{it.title+" · "+it.detail} ?: listOf("Fonte non verificabile"))
        group("SQUADRE · segnalazioni prossimi 7 giorni",read.crew?.map{it.day.toString()+" · "+it.name+" · "+it.description} ?: listOf("Fonte non verificabile"))
        body.addView(text("Rapportini chiusi oggi: "+(read.reportCount?.toString() ?: "non verificabile")))
        body.addView(geSecondaryButton("Apri calendario operativo"){startActivity(Intent(this,OperationsPlanningActivity::class.java))})
        body.addView(geSecondaryButton("Apri squadre"){startActivity(Intent(this,CrewPlannerActivity::class.java))})
        body.addView(geSecondaryButton("Apri logistica e furgone"){startActivity(Intent(this,LogisticsActivity::class.java))})
        body.addView(geSecondaryButton("Apri rapportino"){startActivity(Intent(this,DailyReportEngineActivity::class.java))})
        body.addView(geSecondaryButton("Analisi con Jarvis / ULTRON"){
            val prompt=JarvisOperationsPolicy.serverPrompt(s,read.logistics?.size,read.crew?.size)
            MaterialAlertDialogBuilder(this).setTitle("Anteprima dati per Jarvis").setMessage(prompt+
                "\n\nSolo aggregati. Nessun invio automatico: nella schermata Jarvis dovrai premere Analizza. HTTPS obbligatorio.")
                .setNegativeButton("Annulla",null).setPositiveButton("Apri analisi"){_,_->
                    startActivity(Intent(this,JarvisActivity::class.java).putExtra(JarvisActivity.EXTRA_OPERATIONS_PROMPT,prompt))
                }.show()
        }.apply{isEnabled=!busy})
        body.addView(geSecondaryButton("Aggiorna dati locali"){reload()}.apply{isEnabled=!busy})
    }
    private fun commandDialog() {
        commandEntry = showJarvisCommandEntry(if (localSpeech.available()) ::dictateCommand else null) { command ->
        when (command) {
            is JarvisOperationalCommand.Show -> {
                val heading = command.section.heading
                val values = sections[heading].orEmpty()
                val warnings = data?.warnings.orEmpty()
                MaterialAlertDialogBuilder(this).setTitle(heading)
                    .setMessage((warnings + values.ifEmpty { listOf("Nessun elemento nelle fonti lette.") }).joinToString("\n"))
                    .setPositiveButton("Chiudi", null).show()
            }
            JarvisOperationalCommand.Transport -> openCapture("", OperationsCategory.TRANSPORT)
            is JarvisOperationalCommand.Estimate -> startActivity(EstimatesActivity.lumpDraftIntent(this, command))
            is JarvisOperationalCommand.Clarify -> Unit
        }
        }.also { entry -> entry.setOnDismissListener {
            localSpeech.stop()
            permissionTarget = null
            commandEntry = null
        } }
    }
    private fun group(label:String,values:List<String>){
        sections[label] = values
        body.addView(text(label+" · "+values.size,true))
        if(values.isEmpty())body.addView(text("Nessun elemento registrato nelle fonti lette."))
        (if(label in expanded)values else values.take(8)).forEach{body.addView(text("• "+it))}
        if(values.size>8)body.addView(geSecondaryButton(if(label in expanded)"Mostra meno" else "Mostra altri "+(values.size-8)){
            if(label in expanded)expanded.remove(label) else expanded.add(label);render()
        })
    }
    private fun offerTranscript(){
        val transcript=pendingTranscript ?: return
        if(data==null || busy || dialog?.isShowing==true)return
        pendingTranscript=null
        openCapture(transcript)
    }
    private fun openCapture(initial:String, category:OperationsCategory = OperationsCategory.GENERAL){
        val read=data ?: run{toast("Riapri il briefing e riprova");return}
        if(busy || dialog?.isShowing==true)return
        dialog=QuickCaptureDialog(this,read.capture,null,defaultCategory=category,initialTitle=initial) submit@{request,finished->
            if(busy){finished(Result.failure(IllegalStateException("Salvataggio in corso")));return@submit}
            busy=true
            val app=applicationContext
            geLoad(work={
                val workType=if(request.siteUuid==QuickCapturePolicy.GENERAL_SCOPE)"Generale" else JobsiteStore(app).use{store->
                    val job=store.getByGe360Id(request.siteUuid) ?: error("Cantiere non presente")
                    require(job.status!=JobsiteStore.STATUS_ARCHIVED && job.status!=JobsiteStore.STATUS_COMPLETED)
                    job.workType
                }
                JobsiteWorkflowStore(app).use{it.saveQuickCapture(request,request.siteUuid,workType)}
                Unit
            }){result->busy=false;finished(result);if(dialog?.isShowing!=true)reload()}
        }.show()
        dialog?.setOnDismissListener{if(!busy)reload()}
    }
}
