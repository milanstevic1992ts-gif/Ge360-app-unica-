package it.edilmilan.ge360

import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import it.edilmilan.ge360.attrezzi.*
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.centrocantiere.*
import it.edilmilan.ge360.scanner.FirActivity
import it.edilmilan.ge360.scanner.ScannerActivity
import it.edilmilan.ge360.core.common.Ge360Contracts
import it.edilmilan.ge360.core.common.ui.*
import java.time.LocalDate

/** Read projections only. Changes are delegated to canonical stores/screens. */
class LogisticsActivity:AppCompatActivity() {
    private val loader=GeReadLoader<LogisticsRead>()
    private lateinit var body:LinearLayout
    private var data:LogisticsRead?=null
    private var site:String?=null
    private var horizon=1
    private var busy=false
    private var captureDialog:AlertDialog?=null
    private val expanded=mutableSetOf<String>()

    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        site=savedInstanceState?.getString("site")
        horizon=savedInstanceState?.getInt("horizon",1)?.coerceIn(0,2) ?: 1
        setContentView(geScreen().apply {
            addView(buildScreenHeaderWithSubtitle(this@LogisticsActivity,"Logistica operativa",
                "Acquisti · trasporti · attrezzi · documenti",onBack={finish()}))
            body=LinearLayout(this@LogisticsActivity).apply { orientation=LinearLayout.VERTICAL }
            addView(ScrollView(this@LogisticsActivity).apply { addView(body) },LinearLayout.LayoutParams(-1,0,1f))
        })
    }
    override fun onSaveInstanceState(outState:Bundle) { outState.putString("site",site);outState.putInt("horizon",horizon);super.onSaveInstanceState(outState) }
    override fun onResume() { super.onResume(); reload() }
    override fun onStop() { loader.cancel();super.onStop() }
    override fun onDestroy() { captureDialog?.dismiss();super.onDestroy() }
    private fun text(value:String,strong:Boolean=false)=geSignatureText(value,if(strong) GeType.H3 else GeType.BODY_SM,strong)
    private fun toast(value:String)=Toast.makeText(this,value,Toast.LENGTH_LONG).show()
    private fun reload() {
        data=null;render()
        val app=applicationContext
        loader.submit(work={LogisticsReader.read(app,LocalDate.now())}) { result ->
            result.onSuccess { data=it;render() }.onFailure {
                body.removeAllViews();body.addView(text("Logistica non leggibile. Nessun dato modificato."))
                body.addView(geSecondaryButton("Riprova"){reload()})
            }
        }
    }
    private fun label(id:String):String=if(id==QuickCapturePolicy.GENERAL_SCOPE) "Azienda / magazzino"
        else data?.jobs?.firstOrNull{it.ge360Id==id}?.displayTitle() ?: "Cantiere non disponibile"

    private fun render() {
        body.removeAllViews()
        val model=data ?: run { body.addView(text("Lettura archivi…"));return }
        model.warnings.forEach{body.addView(text(it))}
        body.addView(gePrimaryButton("+ Azione logistica"){chooseCapture(model)}.apply{isEnabled=!busy})
        body.addView(geActionBar(*listOf("Oggi","Smart domani","Tutte").mapIndexed{i,name->
            geSecondaryButton(name){horizon=i;render()}.apply{isEnabled=!busy && horizon!=i}
        }.toTypedArray()))
        body.addView(geSecondaryButton("Cantiere: "+(site?.let(::label) ?: "Tutti")){
            val options=listOf(null to "Tutti",QuickCapturePolicy.GENERAL_SCOPE to "Azienda / magazzino")+
                model.jobs.map{it.ge360Id to it.displayTitle()}
            MaterialAlertDialogBuilder(this).setTitle("Filtra cantieri").setItems(options.map{it.second}.toTypedArray()){_,i->site=options[i].first;render()}.show()
        }.apply{isEnabled=!busy})
        body.addView(text("Le giacenze e le ubicazioni sono quelle registrate, non una conferma di disponibilità."))
        val visible=LogisticsPolicy.visible(model.rows,site,horizon,LocalDate.now())
        LogisticsSection.values().forEach { section ->
            val rows=visible.filter{it.section==section}
            body.addView(text(section.label.uppercase()+" · "+rows.size,true))
            if(rows.isEmpty()) { body.addView(text(if(model.warnings.isEmpty()) "Nessun elemento" else "Nessun elemento verificato"));return@forEach }
            if(section==LogisticsSection.PURCHASES || section==LogisticsSection.STOCK) {
                rows.groupBy{it.supplier ?: "Fornitore da verificare"}.toSortedMap().forEach{(supplier,group)->
                    body.addView(text(if(supplier=="Fornitore da verificare") supplier else "Fornitore suggerito: "+supplier,true))
                    sectionRows(section.name+":"+supplier,group)
                }
            } else sectionRows(section.name,rows)
        }
        body.addView(geSecondaryButton("Apri Materiali e richieste"){startActivity(Intent(this,MaterialsActivity::class.java))})
        body.addView(geSecondaryButton("Apri Attrezzi"){startActivity(Intent(this,ToolsHubActivity::class.java))})
        body.addView(geSecondaryButton("Apri FIR"){startActivity(Intent(this,FirActivity::class.java))})
        body.addView(geSecondaryButton("Aggiorna"){reload()}.apply{isEnabled=!busy})
    }

    private fun sectionRows(key:String,rows:List<LogisticsRow>) {
        val all=key in expanded
        (if(all)rows else rows.take(8)).forEach{row->
            body.addView(LinearLayout(this).apply {
                orientation=LinearLayout.VERTICAL;setPadding(dp(6),dp(8),dp(6),dp(8))
                addView(text((if(row.urgent)"⚠ " else "")+row.title,true))
                val date=row.date?.let{day->if(day.isBefore(LocalDate.now())) "Arretrata: "+day else day.toString()}
                addView(text(listOfNotNull(label(row.site),date,row.detail).joinToString(" · ")))
                val item=data?.tasks?.get(row.sourceId)
                if(row.section==LogisticsSection.ACTIONS && item!=null) {
                    if(row.actionable) addView(geSecondaryButton("Completa azione"){
                        MaterialAlertDialogBuilder(this@LogisticsActivity).setTitle("Confermi attività eseguita?")
                            .setMessage("Completa solo l'azione operativa. Non conferma carico, consegna, smaltimento o documento.")
                            .setNegativeButton("Annulla",null).setPositiveButton("Completa"){_,_->complete(item)}.show()
                    }.apply{isEnabled=!busy})
                    else addView(text("Verifica stato / impedimenti nella lavagna"))
                } else addView(geSecondaryButton("Apri archivio originale"){open(row)}.apply{isEnabled=!busy})
            })
        }
        if(rows.size>8) body.addView(geSecondaryButton(if(all)"Mostra meno" else "Altri "+(rows.size-8)){
            if(all)expanded.remove(key) else expanded.add(key);render()
        })
    }

    private fun open(row:LogisticsRow) {
        val intent=when(row.section) {
            LogisticsSection.PURCHASES,LogisticsSection.STOCK -> Intent(this,MaterialsActivity::class.java)
            LogisticsSection.TOOLS -> Intent(this,WorkPreparationActivity::class.java)
            LogisticsSection.TEAM -> Intent(this,ToolsHubActivity::class.java)
            LogisticsSection.VAN -> Intent(this,VanModeActivity::class.java).putExtra(VanModeActivity.EXTRA_JOB_ID,row.site)
                .putExtra(VanModeActivity.EXTRA_DATE,row.date?.toString() ?: LocalDate.now().toString())
            LogisticsSection.FIR -> Intent(this,FirActivity::class.java).putExtra(FirActivity.EXTRA_OPEN_FIR_ID,row.sourceId)
            LogisticsSection.DDT -> Intent(this,ScannerActivity::class.java).putExtra(ScannerActivity.EXTRA_OPEN_DOCUMENT_ID,row.sourceId)
            else -> return
        }
        if(row.site!=QuickCapturePolicy.GENERAL_SCOPE) intent.putExtra(Ge360Contracts.EXTRA_JOBSITE_ID,row.site)
        startActivity(intent)
    }
    private fun chooseCapture(model:LogisticsRead) {
        if(busy || captureDialog?.isShowing==true)return
        val categories=LogisticsPolicy.categories.toList()
        MaterialAlertDialogBuilder(this).setTitle("Tipo di azione").setItems(categories.map{it.label}.toTypedArray()){_,i->
            captureDialog=QuickCaptureDialog(this,model.capture,site,categories[i],categories.toSet()) submit@{request,finished->
                if(busy){finished(Result.failure(IllegalStateException("Operazione in corso")));return@submit}
                busy=true;render()
                val app=applicationContext
                geLoad(work={
                    val type=if(request.siteUuid==QuickCapturePolicy.GENERAL_SCOPE)"Generale" else JobsiteStore(app).use{jobs->
                        val job=jobs.getByGe360Id(request.siteUuid) ?: error("Cantiere non presente")
                        require(job.status!=JobsiteStore.STATUS_ARCHIVED && job.status!=JobsiteStore.STATUS_COMPLETED)
                        job.workType
                    }
                    JobsiteWorkflowStore(app).use{it.saveQuickCapture(request,request.siteUuid,type)}
                    Unit
                }){result->busy=false;finished(result);reload()}
            }.show()
        }.setNegativeButton("Annulla",null).show()
    }
    private fun complete(item:OperationsWorkflowItem) {
        if(busy)return
        busy=true;render()
        val app=applicationContext
        geLoad(work={JobsiteWorkflowStore(app).use{it.setOperationsCompletion(item,true)}}){result->
            busy=false;toast(if(result.isSuccess)"Azione completata" else "Modifica non confermata: verifica e riprova");reload()
        }
    }
}
