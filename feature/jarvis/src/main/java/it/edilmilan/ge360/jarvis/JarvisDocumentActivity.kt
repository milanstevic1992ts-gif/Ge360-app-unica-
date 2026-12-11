package it.edilmilan.ge360.jarvis

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.core.common.Ge360Contracts
import it.edilmilan.ge360.core.common.ui.*
import it.edilmilan.ge360.core.bridge.BridgeService
import it.edilmilan.ge360.core.bridge.SecureBridgeSettings
import it.edilmilan.ge360.core.bridge.JsonHttpClient
import it.edilmilan.ge360.scanner.DocumentAssistant
import it.edilmilan.ge360.scanner.ScannerActivity
import it.edilmilan.ge360.scanner.FirActivity
import org.json.JSONObject
import java.util.UUID
import java.time.LocalDate
import kotlin.concurrent.thread

/** Separate local read-only surface. Optional bridge analysis cannot execute or train. */
class JarvisDocumentActivity : AppCompatActivity() {
    private lateinit var question: EditText
    private lateinit var output: LinearLayout
    private lateinit var scopeButton: android.widget.TextView
    private var scope=""
    private var fixedScope=false
    private val loader=GeReadLoader<DocumentAssistant.Report>()
    private val siteLoader=GeReadLoader<List<JobsiteRecord>>()
    private var active: DocumentAssistant.Report?=null
    private var revision=0L
    private var remoteBusy=false
    private fun toast(value:String)=Toast.makeText(this,value,Toast.LENGTH_LONG).show()
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        fixedScope=intent.hasExtra(EXTRA_SCOPE)
        scope=if(fixedScope) intent.getStringExtra(EXTRA_SCOPE).orEmpty() else savedInstanceState?.getString("scope").orEmpty()
        if(fixedScope && !DocumentAssistant.validUuid(scope)) { toast("Contesto cantiere non valido"); finish(); return }
        val root=geScreen()
        root.addView(buildScreenHeaderWithSubtitle(context=this,title="Jarvis · Documenti",
            subtitle="Risposte locali verificabili · sola lettura",onBack={finish()}))
        val body=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        scopeButton=geSecondaryButton(if(scope.isBlank()) "Cantiere: tutti" else "Cantiere: selezionato") { chooseScope() }
        scopeButton.isEnabled=!fixedScope
        body.addView(scopeButton)
        if(fixedScope) body.addView(geSignatureText("Contesto cantiere vincolato alla scheda di origine.",GeType.BODY_SM))
        question=EditText(this).apply {
            applyGe360Input(); hint="Es. trova cartongesso"; setText(savedInstanceState?.getString("question").orEmpty())
        }
        body.addView(question,LinearLayout.LayoutParams(-1,-2))
        body.addView(geSecondaryButton("Esempi di domande") {
            val options=listOf("Trova cartongesso","Ruderi","Fatture da saldare","Differenze DDT","Fornitore ")
            geSearchChoice("Domande supportate",options){ i -> question.setText(options[i]); question.setSelection(question.text.length) }
        })
        body.addView(gePrimaryButton("Interroga archivio") { query() })
        output=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        body.addView(output)
        question.addTextChangedListener(object:TextWatcher {
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){ invalidateAnswer() }
            override fun afterTextChanged(s:Editable?){}
        })
        root.addView(ScrollView(this).apply { addView(body) },LinearLayout.LayoutParams(-1,0,1f))
        setContentView(root)
        if(scope.isNotBlank()) {
            val app=applicationContext
            siteLoader.submit(work={ JobsiteStore(app).use { it.list() } }) { res ->
                res.onSuccess { rows -> scopeButton.text="Cantiere: "+(rows.firstOrNull{it.ge360Id==scope}?.displayTitle() ?: "non disponibile") }
            }
        }
    }
    override fun onSaveInstanceState(outState:Bundle){
        outState.putString("scope",scope); outState.putString("question",question.text.toString())
        super.onSaveInstanceState(outState)
    }
    override fun onStop(){ loader.cancel(); siteLoader.cancel(); revision++; active=null; super.onStop() }
    override fun onResume(){ super.onResume(); if(::output.isInitialized && active==null) {
        output.removeAllViews()
        output.addView(geSignatureText("Interroga l'archivio per una lettura aggiornata.",GeType.BODY_SM))
    } }
    private fun invalidateAnswer(){
        revision++; loader.cancel(); active=null
        output.removeAllViews()
        output.addView(geSignatureText("Interroga l'archivio per aggiornare i risultati.",GeType.BODY_SM))
    }
    private fun chooseScope(){
        if(fixedScope) return
        val app=applicationContext
        siteLoader.submit(work={ JobsiteStore(app).use { it.list() } }) { res ->
            res.onSuccess { rows ->
                geSearchChoice("Cantiere",listOf("Tutti i cantieri")+rows.map { it.displayTitle()+" · "+it.code }){ i ->
                    val selected=rows.getOrNull(i-1); scope=selected?.ge360Id.orEmpty()
                    scopeButton.text="Cantiere: "+(selected?.displayTitle() ?: "tutti")
                    invalidateAnswer()
                }
            }.onFailure { toast("Cantieri non disponibili") }
        }
    }
    private fun query(){
        val parsed=DocumentAssistant.parse(question.text.toString())
        invalidateAnswer()
        if(parsed==null){
            output.addView(geSignatureText("Domanda non supportata: usa Trova [testo], Fornitore [nome esatto o P.IVA], Ruderi, Fatture da saldare oppure Differenze DDT. Seleziona il cantiere separatamente.",GeType.BODY_SM))
            return
        }
        output.removeAllViews(); output.addView(geSignatureText("Lettura locale in corso…",GeType.BODY_SM))
        val requested=scope; val app=applicationContext
        loader.submit(work={ DocumentAssistant.read(app,parsed,requested) }){ res ->
            if(!isFinishing && !isDestroyed) res.onSuccess { report -> active=report; render(report) }
                .onFailure { output.removeAllViews(); output.addView(geSignatureText("Dati non disponibili. Nessuna risposta calcolata.",GeType.H3,true)) }
        }
    }
    private fun render(report:DocumentAssistant.Report){
        output.removeAllViews()
        output.addView(geSignatureText(report.title,GeType.TITLE,true))
        report.lines.forEach { output.addView(geSignatureText(it,GeType.BODY_SM)) }
        output.addView(geSignatureText("Fonti locali ("+report.sources.size+"/"+report.sourceCount+")",GeType.H3,true))
        report.sources.forEach { src ->
            output.addView(geSignatureText(src.label,GeType.BODY_SM,true))
            output.addView(geSignatureText(src.detail,GeType.BODY_SM))
            output.addView(geSecondaryButton("Apri fonte") {
                if(!DocumentAssistant.validUuid(src.uuid) || (scope.isNotBlank() && scope!=src.site)) toast("Riferimento non valido")
                else startActivity(Intent(this,if(src.fir) FirActivity::class.java else ScannerActivity::class.java).apply {
                    putExtra(if(src.fir) FirActivity.EXTRA_OPEN_FIR_ID else ScannerActivity.EXTRA_OPEN_DOCUMENT_ID,src.uuid)
                    if(src.site.isNotBlank()) putExtra(Ge360Contracts.EXTRA_JOBSITE_ID,src.site)
                })
            })
        }
        if(report.sourceCount>report.sources.size) output.addView(geSignatureText("Altre fonti nel Centro documenti; gli aggregati non sono limitati alle 50 righe mostrate.",GeType.BODY_SM))
        report.aggregate?.let { facts -> output.addView(geSecondaryButton("Chiedi controlli a Jarvis / Ultron") { preview(report,facts) }) }
    }
    private fun preview(report:DocumentAssistant.Report,facts:String){
        if(active!==report || remoteBusy) return
        if(JarvisSessionScope.uncertain(this) || JarvisSessionScope.busy()) {
            toast("Verifica la sessione Jarvis prima di inviare"); return
        }
        val config=SecureBridgeSettings(this).get(BridgeService.JARVIS)
        if(!config.configured || !config.baseUrl.startsWith("https://",true)){
            toast("Configura Jarvis con HTTPS nella schermata principale"); return
        }
        val outgoing="Sola analisi. Suggerisci esclusivamente controlli manuali per questi aggregati locali parziali. Non inventare numeri o documenti, non proporre azioni eseguibili.\n"+facts
        if(!JarvisReliabilityPolicy.validText(outgoing)) { toast("Aggregati non inviabili"); return }
        MaterialAlertDialogBuilder(this).setTitle("Inviare questi aggregati al backend Jarvis?")
            .setMessage(outgoing+"\n\nIl server può conservare il testo. Nessun PDF, OCR, nome, UUID o domanda originale viene allegato.")
            .setNegativeButton("Annulla",null).setPositiveButton("Invia analisi") { _,_ ->
                if(active!==report || remoteBusy || SecureBridgeSettings(this).get(BridgeService.JARVIS)!=config) {
                    toast("Dati o configurazione cambiati"); return@setPositiveButton
                }
                if(JarvisSessionScope.uncertain(this) || !JarvisSessionScope.acquire()) {
                    toast("Sessione Jarvis occupata o da verificare"); return@setPositiveButton
                }
                remoteBusy=true
                val ticket=revision
                val session=UUID.randomUUID().toString()
                val remote=geSignatureText("Analisi facoltativa del server in corso…",GeType.BODY_SM)
                output.addView(remote)
                thread(name="ge360-document-advice") {
                    val response=runCatching {
                        val request=JSONObject().put("text",outgoing).put("sessionId",session)
                            .put("dryRun",true).put("clientDate",LocalDate.now().toString())
                        val root=JsonHttpClient().request(config,"/api/jarvis/text","POST",request,
                            timeoutMs=JarvisReliabilityPolicy.TIMEOUT_MS).jsonObject()
                        val parsed=JarvisProtocol.parse(root,session,outgoing,true)
                        require(parsed.status=="read_only" && parsed.memory==null && parsed.reminder==null)
                        parsed.reply.take(4000)
                    }
                    JarvisSessionScope.release()
                    runOnUiThread {
                        remoteBusy=false
                        if(!isFinishing && !isDestroyed && ticket==revision && active===report) {
                            remote.text=response.fold({ "Suggerimenti del server (non verificati; i dati locali sopra restano autorevoli):\n"+it },
                                { "Analisi server non disponibile o non in sola lettura. I risultati locali restano validi." })
                        }
                    }
                }
            }.show()
    }
    companion object { const val EXTRA_SCOPE="ge360_jarvis_document_scope" }
}
