package it.edilmilan.ge360

import android.app.DatePickerDialog
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.EditText
import android.widget.CheckBox
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.giornata.DailyReport
import it.edilmilan.ge360.giornata.DailyStore
import it.edilmilan.ge360.core.common.ui.*
import java.time.LocalDate

class DailyReportEngineActivity:AppCompatActivity() {
    private lateinit var body:LinearLayout
    private val loader=GeReadLoader<DailyReportRead>()
    private var jobs:List<JobsiteRecord> = emptyList()
    private var job:JobsiteRecord?=null
    private var date=LocalDate.now()
    private var model:DailyReportRead?=null
    private var busy=false
    private var pendingPdf:DailyReport?=null
    private var editor:List<EditText> = emptyList()
    private var closed:CheckBox?=null
    private val savePdf=registerForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")){uri->
        val report=pendingPdf;pendingPdf=null
        if(uri!=null && report!=null) {
            busy=true
            geLoad(work={
                contentResolver.openOutputStream(uri,"wt")?.use{DailyReportPdf.write(report,it)}
                    ?: error("Destinazione PDF non disponibile")
            }){result->busy=false;toast(if(result.isSuccess)"PDF salvato" else "PDF non confermato; verifica il file")}
        } else if(uri!=null) toast("Rapportino non disponibile: ripeti l'esportazione")
    }
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        savedInstanceState?.getString("day")?.let{date=LocalDate.parse(it)}
        setContentView(geScreen().apply{
            addView(buildScreenHeaderWithSubtitle(this@DailyReportEngineActivity,"Rapportino intelligente","Riepilogo per cantiere e giornata",onBack={finish()}))
            body=LinearLayout(this@DailyReportEngineActivity).apply{orientation=LinearLayout.VERTICAL}
            addView(ScrollView(this@DailyReportEngineActivity).apply{addView(body)},LinearLayout.LayoutParams(-1,0,1f))
        })
        render()
        geLoad(work={JobsiteStore(applicationContext).use{it.list()}}){result->
            result.onSuccess{rows->
                jobs=rows.filter{it.ge360Id.isNotBlank()}.distinctBy{it.ge360Id}
                val id=savedInstanceState?.getString("site")
                job=jobs.firstOrNull{it.ge360Id==id}
                if(job!=null)reload() else render()
            }.onFailure{toast("Cantieri non leggibili")}
        }
    }
    override fun onSaveInstanceState(outState:Bundle){outState.putString("day",date.toString());outState.putString("site",job?.ge360Id);super.onSaveInstanceState(outState)}
    override fun onDestroy(){loader.cancel();super.onDestroy()}
    private fun text(value:String,strong:Boolean=false)=geSignatureText(value,if(strong)GeType.H3 else GeType.BODY_SM,strong)
    private fun toast(value:String)=Toast.makeText(this,value,Toast.LENGTH_LONG).show()
    private fun reload(){
        model=null;render()
        val selected=job ?: return
        val day=date;val app=applicationContext
        loader.submit(work={DailyReportReader.read(app,selected,day)}){result->
            result.onSuccess{model=it;render()}.onFailure{
                body.addView(text("Rapportino non leggibile. Nessun dato modificato."))
                body.addView(geSecondaryButton("Riprova"){reload()})
            }
        }
    }
    private fun navigate(action:()->Unit){
        if(busy)return
        val current=model
        val draft=if(current!=null && editor.size==5) edited() else null
        val baseline=current?.existing ?: current?.proposed
        if(draft!=null && baseline!=null && draft!=baseline)
            MaterialAlertDialogBuilder(this).setTitle("Modifiche non salvate").setMessage("Cambiare cantiere o data senza salvare?")
                .setNegativeButton("Resta",null).setPositiveButton("Cambia"){_,_->action()}.show()
        else action()
    }
    private fun render(){
        body.removeAllViews();editor=emptyList();closed=null
        body.addView(geSecondaryButton("Cantiere: "+(job?.displayTitle() ?: "Scegli")){
            if(jobs.isEmpty()){toast("Nessun cantiere disponibile");return@geSecondaryButton}
            navigate{MaterialAlertDialogBuilder(this).setTitle("Seleziona cantiere")
                .setItems(jobs.map{it.displayTitle()}.toTypedArray()){_,i->job=jobs[i];reload()}.show()}
        }.apply{isEnabled=!busy})
        body.addView(geSecondaryButton("Data: "+date){
            navigate{DatePickerDialog(this,{_,y,m,d->date=LocalDate.of(y,m+1,d);reload()},date.year,date.monthValue-1,date.dayOfMonth).show()}
        }.apply{isEnabled=!busy})
        val read=model ?: run{body.addView(text(if(job==null)"Scegli un cantiere e una data." else "Lettura registrazioni…"));return}
        body.addView(text(if(read.existing==null)"Proposta da verificare" else "Rapportino salvato · revisione manuale",true))
        read.warnings.forEach{body.addView(text("⚠ "+it))}
        if(read.running>0)body.addView(text("⚠ "+read.running+" sessioni ancora aperte; chiudi i timer prima del consuntivo."))
        val initial=read.existing ?: read.proposed
        val labels=listOf("Lavorazioni","Prossimi passi / rinvii","Problemi e motivi","Materiali e attrezzi","Note, personale e riferimenti")
        val values=listOf(initial.doneToday,initial.nextSteps,initial.issues,initial.materialsNeeded,initial.notes)
        editor=labels.mapIndexed{i,label->
            body.addView(text(label,true))
            EditText(this).apply{setText(values[i]);minLines=3;setSingleLine(false);isEnabled=!busy;body.addView(this)}
        }
        closed=CheckBox(this).apply{text="Rapportino verificato e chiuso";isChecked=initial.closed;isEnabled=!busy;body.addView(this)}
        if(read.existing!=null)body.addView(geSecondaryButton("Consulta proposta aggiornata"){
            MaterialAlertDialogBuilder(this).setTitle("Dati disponibili oggi")
                .setMessage(listOf(read.proposed.doneToday,read.proposed.nextSteps,read.proposed.issues,
                    read.proposed.materialsNeeded,read.proposed.notes).joinToString("\n\n"))
                .setNegativeButton("Chiudi",null)
                .setPositiveButton("Sostituisci campi con proposta"){_,_->
                    MaterialAlertDialogBuilder(this).setTitle("Sostituire il testo in modifica?")
                        .setMessage("Il rapportino salvato resta invariato finché non confermi il salvataggio.")
                        .setNegativeButton("Annulla",null).setPositiveButton("Sostituisci"){_,_->
                            val p=read.proposed
                            listOf(p.doneToday,p.nextSteps,p.issues,p.materialsNeeded,p.notes).forEachIndexed{i,v->editor[i].setText(v)}
                            closed?.isChecked=false
                        }.show()
                }.show()
        }.apply{isEnabled=!busy})
        body.addView(gePrimaryButton("Conferma e salva rapportino"){save()}.apply{isEnabled=!busy})
        body.addView(geSecondaryButton("Esporta PDF del rapportino salvato"){
            if(busy || pendingPdf!=null)return@geSecondaryButton
            val saved=read.existing ?: return@geSecondaryButton
            pendingPdf=saved.copy()
            savePdf.launch("GE360-rapportino-"+saved.workDate+".pdf")
        }.apply{isEnabled=!busy && read.existing!=null})
    }
    private fun edited():DailyReport{
        val read=model ?: error("Rapportino non disponibile")
        return (read.existing ?: read.proposed).copy(doneToday=editor[0].text.toString(),nextSteps=editor[1].text.toString(),
            issues=editor[2].text.toString(),materialsNeeded=editor[3].text.toString(),notes=editor[4].text.toString(),closed=closed?.isChecked==true)
    }
    private fun save(){
        if(busy)return
        val read=model ?: return
        val candidate=edited()
        if(candidate.closed && (read.warnings.isNotEmpty() || read.running>0)){
            toast("Verifica le fonti e le sessioni aperte prima di chiudere");return
        }
        MaterialAlertDialogBuilder(this).setTitle("Salvare il rapportino?")
            .setMessage("Conferma i contenuti. Non verranno modificati lavorazioni, ore, compensi o documenti.")
            .setNegativeButton("Annulla",null).setPositiveButton("Conferma"){_,_->
                if(busy)return@setPositiveButton
                busy=true;editor.forEach{it.isEnabled=false};closed?.isEnabled=false
                geLoad(work={DailyStore(applicationContext).use{it.saveReviewedReport(candidate,read.existing)}}){result->
                    busy=false
                    result.onSuccess{toast("Rapportino salvato");reload()}.onFailure{
                        editor.forEach{it.isEnabled=true};closed?.isEnabled=true;toast(it.message ?: "Salvataggio non confermato")
                    }
                }
            }.show()
    }
}
