package it.edilmilan.ge360.jarvis

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.speech.RecognizerIntent
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.core.common.JarvisContextLink
import it.edilmilan.ge360.core.common.ui.GeReadLoader
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.geSignatureText
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import it.edilmilan.ge360.core.common.ui.applyGe360Card
import it.edilmilan.ge360.clienti.ClientStore
import it.edilmilan.ge360.core.bridge.BridgeService
import it.edilmilan.ge360.core.bridge.BridgeServiceConfig
import it.edilmilan.ge360.core.bridge.JsonHttpClient
import it.edilmilan.ge360.core.bridge.SecureBridgeSettings
import it.edilmilan.ge360.preventivi.EstimateStore
import it.edilmilan.ge360.spese.FinanceScope
import it.edilmilan.ge360.spese.FinanceStore
import it.edilmilan.ge360.spese.FinanceType
import org.json.JSONObject
import java.text.NumberFormat
import java.time.LocalDate
import java.util.Locale
import java.util.UUID
import kotlin.concurrent.thread

class JarvisActivity : AppCompatActivity() {
    companion object { const val EXTRA_OPERATIONS_PROMPT = "ge360_operations_readonly_prompt" }
    private var operationsMode = false
    private lateinit var settings: SecureBridgeSettings
    private val http = JsonHttpClient()
    private lateinit var url: EditText
    private lateinit var token: EditText
    private lateinit var allowHttp: CheckBox
    private lateinit var includeContext: CheckBox
    private lateinit var prompt: EditText
    private lateinit var status: TextView
    private lateinit var result: TextView
    private lateinit var execute: MaterialButton
    private lateinit var correctTraining: MaterialButton
    private var lastUserText: String = ""
    private var lastAssistantText: String = ""
    private var lastModelName: String = ""
    private val consent = JarvisExecutionConsent()
    private var inFlight = false
    private var lastMemory: JarvisProtocol.Memory? = null
    private var lastScopeRevision = -1L
    private var lastConfig: BridgeServiceConfig? = null
    private var lastSession = ""
    private var healthBusy = false
    private var contextRequested = false
    private var contextRef: JarvisContextLink.Ref? = null
    private var contextFacts: JarvisContextFacts? = null
    private var contextSession = UUID.randomUUID().toString()
    private val contextLoader = GeReadLoader<JarvisContextFacts>()
    private lateinit var shareContext: CheckBox
    private lateinit var contextPreview: TextView
    private lateinit var connectionCard: MaterialCardView
    private var uncertainExecution: Boolean
        get() = prefs.getBoolean("execution_unconfirmed_v1",false)
        set(value) {
            val editor=prefs.edit().putBoolean("execution_unconfirmed_v1",value)
            if(!value) editor.remove("execution_proposal_id").remove("execution_session_id").remove("execution_started_at")
            check(editor.commit()) {
                "Stato di esecuzione non salvabile"
            }
        }
    private val prefs by lazy { getSharedPreferences("ge360_jarvis_ui", MODE_PRIVATE) }

    private val voiceTrainerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { outcome ->
        if (outcome.resultCode != Activity.RESULT_OK) return@registerForActivityResult
        val transcript = outcome.data
            ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            ?.firstOrNull()
            .orEmpty()
            .trim()
        if (transcript.isBlank()) {
            toast("Non ho ricevuto una trascrizione vocale")
        } else {
            voiceTrainer().handleTranscript(transcript, currentConversation())
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        settings = SecureBridgeSettings(this)
        operationsMode = intent.hasExtra(EXTRA_OPERATIONS_PROMPT)
        contextRequested = operationsMode || intent.hasExtra(JarvisContextLink.EXTRA_KIND) || intent.hasExtra(JarvisContextLink.EXTRA_UUID)
        contextRef = JarvisContextLink.parse(intent.getStringExtra(JarvisContextLink.EXTRA_KIND),
            intent.getStringExtra(JarvisContextLink.EXTRA_UUID))
        setContentView(buildScreen())
        loadConfig()
    }

    override fun onResume() {
        super.onResume()
        if (contextRequested && !operationsMode && contextFacts == null) refreshContext()
    }

    override fun onStop() {
        contextLoader.cancel()
        super.onStop()
    }

    override fun onDestroy() {
        contextLoader.cancel()
        consent.invalidate()
        super.onDestroy()
    }

    private fun refreshContext() {
        if (!::contextPreview.isInitialized) return
        contextFacts = null
        shareContext.isChecked = false
        shareContext.isEnabled = false
        val ref = contextRef
        if (ref == null) {
            contextPreview.text = "Riferimento non valido. Riapri la scheda originale."
            return
        }
        contextPreview.text = "Lettura del record salvato…"
        val app = applicationContext
        contextLoader.submit(work = { JarvisContextReader.read(app, ref) }) { result ->
            if (isFinishing || isDestroyed) return@submit
            result.onSuccess {
                contextFacts = it
                contextPreview.text = it.text()
                shareContext.isEnabled = true
            }.onFailure {
                contextPreview.text = "Dati non disponibili. Nessun contesto verrà inviato."
            }
        }
    }

    private fun contextPanel(): View = card().apply {
        addView(LinearLayout(this@JarvisActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            addView(title("Contesto · " + (contextRef?.kind?.label ?: "non valido")))
            addView(geSignatureText("Solo dati salvati; le modifiche in corso non sono incluse.", GeType.BODY_SM))
            contextPreview = geSignatureText("Lettura in corso…", GeType.BODY)
            addView(contextPreview)
            shareContext = CheckBox(this@JarvisActivity).apply {
                text = "Allega questi dati alla prossima domanda (invio al backend)"
                isChecked = false
                isEnabled = false
                isSaveEnabled = false
            }
            addView(shareContext)
            addView(geSignatureText("Senza spunta viene inviata solo la domanda. Il backend può conservare il testo ricevuto. Per allegare dati serve HTTPS. Nessuna azione contestuale è eseguibile.", GeType.BODY_SM))
            addView(geSecondaryButton("Aggiorna dati") { refreshContext() })
        })
    }

    private fun buildScreen(): View {
        val scroll = ScrollView(this)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(12), dp(14), dp(24)) }
        scroll.addView(root)
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(MaterialButton(this@JarvisActivity).apply { text = "←"; setOnClickListener { finish() } }, LinearLayout.LayoutParams(dp(54), dp(48)))
            addView(LinearLayout(this@JarvisActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(this@JarvisActivity).apply { text = "Jarvis / IA"; textSize = 24f; setTypeface(typeface, Typeface.BOLD) })
                addView(TextView(this@JarvisActivity).apply { text = if (contextRequested) "Analisi contestuale · sola lettura" else "Analizza → proponi → conferma → esegui"; textSize = 13f })
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        })

        connectionCard = card().apply {
            visibility = View.GONE
            addView(LinearLayout(this@JarvisActivity).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(12), dp(14), dp(12))
                addView(title("Connessione Jarvis"))
                url = field("URL backend, es. https://jarvis.miodominio.it")
                token = field("Token Bridge (HTTPS)").apply {
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                    isSaveEnabled = false
                    importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
                    imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                }
                allowHttp = CheckBox(this@JarvisActivity).apply { text = "Consenti HTTP locale non cifrato" }
                addView(url, lp52()); addView(token, lp52()); addView(allowHttp)
                addView(LinearLayout(this@JarvisActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    addView(button("Salva") { saveConfig() }, LinearLayout.LayoutParams(0, dp(50), 1f).apply { marginEnd = dp(4) })
                    addView(button("Stato sistema") { health() }, LinearLayout.LayoutParams(0, dp(50), 1f).apply { marginStart = dp(4) })
                })
                addView(button("Dispositivo Trainer") {
                    TrainerPairingDialog(this@JarvisActivity, settings, http).show()
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(50)).apply { topMargin = dp(7) })
                addView(TextView(this@JarvisActivity).apply {
                    text = "Il token, se usato, resta cifrato nel Keystore del telefono e non entra nei backup. La credenziale Trainer usa un archivio separato."
                    textSize = 11f; setPadding(0, dp(8), 0, 0)
                })
            })
        }

        status = TextView(this).apply { textSize = 13f; setPadding(dp(2), dp(8), dp(2), dp(6)) }
        root.addView(status)
        if (contextRequested) {
            if (operationsMode) {
                // Keep the existing context-mode guards and isolated session, but no record context.
                shareContext = CheckBox(this).apply { isChecked=false;isEnabled=false }
                root.addView(geSignatureText("Operations · sola lettura · HTTPS obbligatorio. Verifica gli aggregati prima di inviarli.", GeType.BODY_SM))
            } else root.addView(contextPanel())
        }
        if (!contextRequested || contextRef?.kind == JarvisContextLink.Kind.JOBSITE) {
            root.addView(geSecondaryButton("Jarvis · Interroga documenti") {
                val target=Intent(this,JarvisDocumentActivity::class.java)
                contextRef?.takeIf { it.kind==JarvisContextLink.Kind.JOBSITE }?.let {
                    target.putExtra(JarvisDocumentActivity.EXTRA_SCOPE,it.uuid)
                }
                startActivity(target)
            })
        }
        includeContext = CheckBox(this).apply {
            text = "Mostra aggregati GE360 locali accanto alla risposta (non inviati)"
            isChecked = false
        }
        if (!contextRequested) root.addView(includeContext)
        prompt = EditText(this).apply {
            hint = "Scrivi cosa vuoi chiedere a Jarvis…"
            minLines = 4; gravity = Gravity.TOP; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }
        root.addView(prompt, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(130)))
        if (operationsMode) {
            prompt.isSaveEnabled = false
            val initial=intent.getStringExtra(EXTRA_OPERATIONS_PROMPT).orEmpty()
            if (JarvisReliabilityPolicy.validText(initial)) prompt.setText(initial)
        }
        if (contextRequested && !operationsMode) {
            val suggestion = when (contextRef?.kind) {
                JarvisContextLink.Kind.JOBSITE -> "Quali aspetti del cantiere dovrei controllare con questi dati?"
                JarvisContextLink.Kind.ESTIMATE -> "Quali controlli fare prima di inviare questo preventivo?"
                JarvisContextLink.Kind.SURVEY -> "Quali superfici posso usare e quali misure devo ancora verificare?"
                null -> "Come posso verificare i dati?"
            }
            root.addView(geSecondaryButton("Suggerisci domanda") { prompt.setText(suggestion) })
        }
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(button("Analizza senza eseguire") { analyze() }, LinearLayout.LayoutParams(0, dp(54), 1f).apply { marginEnd = dp(4) })
            addView(button("Nuova sessione") { newSession() }, LinearLayout.LayoutParams(0, dp(54), 1f).apply { marginStart = dp(4) })
        })
        execute = button("Esegui azione proposta") { confirmExecute() }.apply { isEnabled = false }
        if (!contextRequested) root.addView(execute, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(54)).apply { topMargin = dp(8) })
        root.addView(card().apply {
            result = TextView(this@JarvisActivity).apply {
                text = "Jarvis non ha ancora ricevuto richieste."; textSize = 14f; setPadding(dp(14), dp(12), dp(14), dp(12)); setTextIsSelectable(true)
            }
            addView(result)
        })

        val trainerCard = card().apply {
            visibility = View.GONE
            addView(LinearLayout(this@JarvisActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
                addView(title("Addestra Jarvis"))
                addView(TextView(this@JarvisActivity).apply {
                    text = "Insegna regole nuove, correggi una risposta reale e approva solo gli esempi che vuoi rendere verificati. Nulla viene appreso automaticamente."
                    textSize = 12f
                    setPadding(0, 0, 0, dp(7))
                })
                addView(LinearLayout(this@JarvisActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    addView(button("Insegna") {
                        learning().showTeach()
                    }, LinearLayout.LayoutParams(0, dp(50), 1f).apply { marginEnd = dp(4) })
                    correctTraining = button("Correggi") {
                        learning().showCorrection(currentConversation())
                    }.apply { isEnabled = false }
                    addView(correctTraining, LinearLayout.LayoutParams(0, dp(50), 1f).apply { marginStart = dp(4) })
                })
                addView(button("🎤 Insegna / correggi a voce") {
                    startVoiceTrainer()
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)).apply { topMargin = dp(7) })
                addView(button("Approva esempi in coda") {
                    learning().showInbox()
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(50)).apply { topMargin = dp(7) })
                addView(LinearLayout(this@JarvisActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    addView(button("👍 Risposta buona") {
                        learning().rate(currentConversation(), positive = true)
                    }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(4); topMargin = dp(7) })
                    addView(button("👎 Da migliorare") {
                        learning().rate(currentConversation(), positive = false)
                    }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(4); topMargin = dp(7) })
                })
                addView(TextView(this@JarvisActivity).apply {
                    text = "Voice Trainer: la trascrizione viene prima interpretata dal Training Bridge e poi mostrata per conferma. Solo dopo scegli l'ambito; il record nasce PENDING e richiede ancora la tua approvazione."
                    textSize = 11f
                    setPadding(0, dp(8), 0, 0)
                })
            })
        }
        root.addView(geSecondaryButton("Impostazioni connessione") {
            connectionCard.visibility = if (connectionCard.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        })
        root.addView(connectionCard)
        if (!contextRequested) {
            root.addView(geSecondaryButton("Addestramento e Trainer") {
                trainerCard.visibility = if (trainerCard.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            })
            root.addView(trainerCard)
        }

        root.addView(TextView(this).apply {
            text = "L'app non esegue comandi in background: ogni esecuzione parte da una conferma esplicita. Per impostazione predefinita Jarvis riceve dryRun=true."
            textSize = 11f; setPadding(dp(2), dp(12), dp(2), 0)
        })
        return scroll
    }

    private fun startVoiceTrainer() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "it-IT")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Parla a Jarvis Trainer")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        }
        try {
            voiceTrainerLauncher.launch(intent)
        } catch (_: ActivityNotFoundException) {
            AlertDialog.Builder(this)
                .setTitle("Riconoscimento vocale non disponibile")
                .setMessage("Su questo telefono non è installato un servizio di riconoscimento vocale compatibile. Il Trainer testuale continua a funzionare normalmente.")
                .setPositiveButton("OK", null)
                .show()
        }
    }

    private fun loadConfig() {
        val c = settings.get(BridgeService.JARVIS)
        url.setText(c.baseUrl); token.setText(c.token); allowHttp.isChecked = c.allowInsecureHttp
        if (!c.configured || c.credentialUnavailable) connectionCard.visibility = View.VISIBLE
        status.text = when {
            c.credentialUnavailable -> "Credenziale non leggibile: reinserisci il token"
            uncertainExecution -> "Esito esecuzione incerto · apri Nuova sessione per verifica"
            c.configured -> "Jarvis configurato · sessione ${runCatching { sessionId().take(8) }.getOrDefault("non disponibile")}"
            else -> "Backend Jarvis non configurato"
        }
    }

    private fun saveConfig(): BridgeServiceConfig? = runCatching {
        require(!JarvisSessionScope.busy()) { "Richiesta in corso: configurazione non modificabile" }
        val previous = settings.get(BridgeService.JARVIS)
        settings.save(BridgeService.JARVIS, url.text.toString(), token.text.toString(), allowHttp.isChecked)
        if (settings.get(BridgeService.JARVIS) != previous) {
            consent.invalidate()
            execute.isEnabled = false
            lastMemory=null; lastUserText=""; lastAssistantText=""; lastModelName=""
            correctTraining.isEnabled=false
        }
        settings.get(BridgeService.JARVIS)
    }.onSuccess { toast("Configurazione Jarvis salvata") }.onFailure { toast(it.message ?: "Configurazione non valida") }.getOrNull()

    private fun config() = settings.get(BridgeService.JARVIS)

    private fun health() {
        if(healthBusy || JarvisSessionScope.busy()) return toast("Richiesta già in corso")
        val c = saveConfig() ?: return
        if (!c.configured) return toast("Configura prima Jarvis")
        healthBusy=true
        status.text = "Verifica Jarvis…"
        thread(name = "ge360-jarvis-health") {
            val response = runCatching {
                val health = http.request(c, "/health").jsonObject()
                val capabilities = runCatching { http.request(c, "/api/v1/capabilities").jsonObject() }.getOrNull()
                Triple(health, capabilities, verifyBackendAuthentication(c))
            }
            runOnUiThread {
                healthBusy=false
                if(isFinishing || isDestroyed || config()!=c || JarvisSessionScope.busy()) return@runOnUiThread
                response.onSuccess { (h, caps, auth) ->
                    status.text = "Jarvis ${h.optString("status", "?")} · PostgreSQL ${h.optString("postgres", "?")} · Redis ${h.optString("redis", "?")}"
                    val details = buildString {
                        appendLine("Servizio: ${h.optString("service", "GE360 Jarvis")}")
                        appendLine("Versione: ${h.optString("version", "?")}")
                        appendLine("PostgreSQL: ${h.optString("postgres", "?")}")
                        appendLine("Redis: ${h.optString("redis", "?")}")
                        appendLine()
                        appendLine("Autenticazione API: $auth")
                        caps?.let {
                            appendLine(); appendLine("Protocollo: ${it.optString("protocolVersion", "?")}")
                            appendLine("API: ${it.optString("apiVersion", "?")}")
                            val features = it.optJSONArray("features")
                            if (features != null) appendLine("Funzioni: ${join(features)}")
                        }
                    }
                    AlertDialog.Builder(this).setTitle("Stato Jarvis").setMessage(details.trim()).setPositiveButton("OK", null).show()
                }.onFailure { status.text = "Jarvis non raggiungibile: ${it.message}" }
            }
        }
    }

    /** Explicit operator diagnostic, read-only, no response payload displayed.
     * A successful public health probe alone proves nothing about authorization. */
    private fun verifyBackendAuthentication(c: BridgeServiceConfig): String {
        if (!c.baseUrl.startsWith("https://",true) || c.token.isBlank())
            return "non verificata: configura HTTPS e token"
        val invalid = c.copy(token="ge360-diagnostic-invalid-${UUID.randomUUID()}")
        val rejected = runCatching { http.request(invalid,"/api/v1/sync/state") }
        if (rejected.isSuccess) return "ATTENZIONE: endpoint riservato accessibile con token di prova"
        val code = (rejected.exceptionOrNull() as? it.edilmilan.ge360.core.bridge.BridgeHttpException)?.code
        if (code !in listOf(401,403)) return "non verificabile: risposta inattesa al token di prova"
        val actual = runCatching { http.request(c,"/api/v1/sync/state") }
        return if (actual.isSuccess) "verificata su /api/v1/sync/state: prova rifiutata, token configurato accettato"
        else "token configurato non confermato"
    }

    private fun analyze() {
        if (inFlight || JarvisSessionScope.busy()) return toast("Richiesta già in corso")
        if (uncertainExecution) return toast("Esito esecuzione incerto: verifica la memoria sul server prima di una nuova sessione")
        val text = prompt.text.toString().trim()
        if (!JarvisReliabilityPolicy.validText(text)) return toast("Richiesta vuota o superiore a 12.000 caratteri")
        val c = saveConfig() ?: return
        if (!c.configured) return toast("Configura prima Jarvis")
        if (operationsMode && !c.baseUrl.startsWith("https://",ignoreCase=true)) return toast("Operations richiede HTTPS")
        lastUserText = ""
        lastMemory=null
        lastAssistantText = ""
        lastModelName = ""
        correctTraining.isEnabled = false
        execute.isEnabled = false
        status.text = "Jarvis sta analizzando senza eseguire…"
        val share = contextRequested && shareContext.isChecked
        if (share && !c.baseUrl.startsWith("https://", ignoreCase = true))
            return toast("Per allegare dati del cantiere, configura una connessione HTTPS.")
        val outgoing = runCatching { JarvisContextRequest.compose(text, contextFacts, share) }
            .getOrElse { toast(it.message ?: "Contesto non disponibile"); return }
        if (!JarvisReliabilityPolicy.validText(outgoing)) return toast("Domanda e contesto superano il limite di 12.000 caratteri")
        if (contextRequested) {
            contextSession = UUID.randomUUID().toString()
            shareContext.isChecked = false
        }
        val generation = consent.invalidate()
        val session = runCatching { sessionId() }.getOrElse { toast("Sessione non disponibile"); return }
        send(c,outgoing,session,generation,dryRun=true,showContext=!contextRequested && includeContext.isChecked)
    }

    private fun send(c:BridgeServiceConfig,outgoing:String,session:String,generation:Long,
                     dryRun:Boolean,showContext:Boolean=false,expected:JarvisProtocol.Memory?=null) {
        if (operationsMode && (!dryRun || !c.baseUrl.startsWith("https://",ignoreCase=true))) return toast("Operations: sola lettura su HTTPS")
        if (!JarvisContextRequest.canExecute(contextRequested, dryRun)) return toast("Contesto in sola lettura")
        if(inFlight || !JarvisSessionScope.acquire()) return toast("Richiesta già in corso")
        if(!dryRun) {
            try {
                require(expected!=null && !uncertainExecution)
                check(prefs.edit().putBoolean("execution_unconfirmed_v1",true)
                    .putString("execution_proposal_id",expected.id).putString("execution_session_id",session)
                    .putLong("execution_started_at",System.currentTimeMillis()).commit())
            }
            catch(_:Exception) { JarvisSessionScope.release(); toast("Invio bloccato: stato non salvabile"); return }
        }
        val scopeRevision=JarvisSessionScope.revision()
        inFlight=true
        execute.isEnabled=false
        val body=JSONObject().put("text",outgoing).put("sessionId",session).put("dryRun",dryRun)
            .put("clientDate",LocalDate.now().toString())
        thread(name="ge360-jarvis-request") {
            val response=runCatching {
                val root=http.request(c,"/api/jarvis/text","POST",body,
                    timeoutMs=JarvisReliabilityPolicy.TIMEOUT_MS).jsonObject()
                root to JarvisProtocol.parse(root,session,outgoing,dryRun,expected)
            }
            val local=if(showContext) runCatching { aggregateContext() }.getOrElse { "Aggregati non disponibili" } else ""
            runOnUiThread {
                inFlight=false
                JarvisSessionScope.release()
                if(isFinishing || isDestroyed || !consent.current(generation) || config()!=c ||
                    runCatching { sessionId() }.getOrNull()!=session) return@runOnUiThread
                response.onSuccess { (root,parsed) ->
                    lastMemory=parsed.memory; lastUserText=outgoing
                    lastScopeRevision=scopeRevision; lastConfig=c; lastSession=session
                    lastAssistantText=parsed.reply
                    lastModelName=root.optString("modelName",root.optString("model","")).trim().take(128)
                    result.text=render(root,parsed,dryRun)+"\n\nTesto del server: verifica i dati negli archivi; la confidenza non è una prova."+
                        (if(local.isNotBlank()) "\n\n[AGGREGATI LOCALI · non inviati · letture non atomiche]\n$local" else "")
                    if(!contextRequested && dryRun && parsed.memory!=null) {
                        execute.isEnabled=consent.offer(JarvisExecutionConsent.Proposal(generation,session,outgoing,c.baseUrl,
                            JarvisExecutionConsent.fingerprint(c.token),android.os.SystemClock.elapsedRealtime(),parsed.memory.id))
                    }
                    correctTraining.isEnabled=!contextRequested && dryRun && parsed.status=="read_only"
                    status.text=when {
                        parsed.executed -> "Ricevuta memoria verificata"
                        !dryRun -> "Esito non correlato: verifica sul server, non ripetere"
                        contextRequested -> "Analisi contestuale ricevuta · nessuna azione eseguita"
                        parsed.reminder!=null -> "Promemoria non salvato: per crearlo usa la chat Home"
                        else -> "Risposta ricevuta · nessuna esecuzione confermata"
                    }
                    if(!dryRun && parsed.executed) runCatching { uncertainExecution=false }.onFailure {
                        status.text="Ricevuta verificata, ma stato di sicurezza da riconciliare"
                    }
                }.onFailure {
                    status.text=if(dryRun) "Analisi non disponibile o risposta non valida. Riprova manualmente."
                        else "Esito esecuzione incerto: verifica sul server, non ripetere"
                    result.text=status.text
                }
            }
        }
    }

    private fun render(root: JSONObject, parsed:JarvisProtocol.Analysis, dryRun: Boolean): String = buildString {
        appendLine(if (dryRun) "MODALITÀ ANALISI · dryRun=true" else if(parsed.executed)
            "RICEVUTA ESECUZIONE VERIFICATA" else "ESITO ESECUZIONE NON CONFERMATO")
        appendLine("Intent: ${root.optString("intent", "n/d")}")
        if (root.has("confidence")) appendLine("Confidenza dichiarata dal server (non verifica): ${String.format(Locale.ITALY, "%.0f%%", root.optDouble("confidence", 0.0) * 100)}")
        appendLine("Richiede approvazione: ${if (root.optBoolean("needsApproval", false)) "sì" else "no"}")
        appendLine("Stato azione: ${root.optString("actionStatus", "n/d")}")
        parsed.memory?.let { appendLine("Memoria proposta: ${it.content}") }
        parsed.reminder?.let { appendLine("Promemoria proposto: ${it.title} · ${it.due ?: "senza scadenza"}") }
        if(parsed.status=="proposed" && (parsed.memory==null || contextRequested)) appendLine("Proposta non eseguibile da questa schermata")
        appendLine(); append(root.optString("reply", root.optString("message", "Nessuna risposta testuale")))
    }

    private fun confirmExecute() {
        if (contextRequested || inFlight || JarvisSessionScope.busy() || uncertainExecution || !execute.isEnabled) return
        val pending = consent.peek() ?: return
        val expected = lastMemory?.takeIf { it.id==pending.proposalId && it.session==pending.session } ?: return
        val detail = "Memoria proposta: ${expected.content}\nRiferimento: ${expected.id}"
        if(lastScopeRevision!=JarvisSessionScope.revision()) {
            consent.invalidate(); execute.isEnabled=false; toast("Nuova richiesta intervenuta: ripeti l'analisi"); return
        }
        AlertDialog.Builder(this)
            .setTitle("Conferma esecuzione Jarvis")
            .setMessage("$detail\n\nConfermi il testo già analizzato nella stessa sessione? La conferma è monouso.")
            .setPositiveButton("Esegui") { _, _ ->
                val current = runCatching { config() }.getOrNull()
                val approved = if(lastScopeRevision==JarvisSessionScope.revision()) runCatching {
                    current?.let { consent.consume(pending,sessionId(),it.baseUrl,
                        JarvisExecutionConsent.fingerprint(it.token),android.os.SystemClock.elapsedRealtime()) }
                }.getOrNull() else null
                execute.isEnabled = false
                if (approved == null || current == null || inFlight || JarvisSessionScope.busy() || uncertainExecution) {
                    toast("Conferma scaduta o configurazione cambiata: ripeti l'analisi")
                } else {
                    status.text = "Invio comando confermato…"
                    send(current,approved.outgoing,approved.session,approved.generation,dryRun=false,expected=expected)
                }
            }
            .setNegativeButton("Annulla", null).show()
    }

    private fun learning() = TrainerLearningDialog(this, settings, http, ::sessionId)
    private fun voiceTrainer() = VoiceTrainerFlow(this, settings, http, ::sessionId)

    private fun currentConversation():TrainerConversation {
        val valid=lastScopeRevision==JarvisSessionScope.revision() && !JarvisSessionScope.busy() &&
            !uncertainExecution && lastConfig==config() &&
            runCatching { sessionId() }.getOrNull()==lastSession && correctTraining.isEnabled
        return if(valid) TrainerConversation(lastUserText,lastAssistantText,lastModelName)
            else TrainerConversation("","","")
    }

    private fun aggregateContext(): String {
        val app=applicationContext
        return ClientStore(app).use { clients -> JobsiteStore(app).use { jobs ->
            FinanceStore(app).use { finances -> EstimateStore(app).use { estimates ->
            val year = LocalDate.now().year.toString()
            val business = finances.all().filter { it.scope == FinanceScope.BUSINESS && it.date.startsWith(year) }
            val income = business.filter { it.type == FinanceType.INCOME }.sumOf { it.amount }
            val expenses = business.filter { it.type == FinanceType.EXPENSE }.sumOf { it.amount }
            val jobRows = jobs.list()
            buildString {
                appendLine("Anno: $year")
                appendLine("Clienti totali: ${clients.search().size}")
                appendLine("Cantieri totali: ${jobRows.size}")
                appendLine("Cantieri in corso: ${jobRows.count { it.status == JobsiteStore.STATUS_ACTIVE }}")
                appendLine("Preventivi totali: ${estimates.list().size}")
                appendLine("Entrate azienda registrate anno: ${money(income)}")
                appendLine("Uscite azienda registrate anno: ${money(expenses)}")
                appendLine("Saldo azienda registrato anno: ${money(income - expenses)}")
                append("Nessun nome, telefono, email, indirizzo o testo documento incluso automaticamente.")
            }
        } } } }
    }

    private fun sessionId(): String = if (contextRequested) contextSession
        else JarvisSessionScope.session(applicationContext,config())

    private fun newSession() {
        if (inFlight || JarvisSessionScope.busy()) return toast("Richiesta già in corso")
        if (uncertainExecution) {
            if (contextRequested) return toast("Verifica la precedente esecuzione da Jarvis generale.")
            AlertDialog.Builder(this).setTitle("Verifica esecuzione precedente")
                .setMessage("Apri il server e verifica se la memoria è stata salvata. Non ripetere il comando senza controllo.\n\n" +
                    "Proposta: ${prefs.getString("execution_proposal_id","non disponibile")}\n" +
                    "Sessione: ${prefs.getString("execution_session_id","non disponibile")}")
                .setNegativeButton("Annulla",null).setPositiveButton("Ho verificato") { _,_ ->
                    if(JarvisSessionScope.busy()) return@setPositiveButton
                    runCatching { uncertainExecution=false }.onSuccess { newSession() }
                        .onFailure { toast("Impossibile salvare la verifica") }
                }.show()
            return
        }
        consent.invalidate()
        if (contextRequested) {
            contextSession = UUID.randomUUID().toString()
            shareContext.isChecked = false
        } else if (runCatching { JarvisSessionScope.reset(applicationContext,config()) }.isFailure) {
            toast("Sessione non salvata"); return
        }
        lastUserText = ""; lastAssistantText = ""; lastModelName = ""; lastMemory=null
        execute.isEnabled = false; correctTraining.isEnabled = false
        result.text = "Nuova sessione Jarvis creata."; status.text = "Sessione ${sessionId().take(8)}"
    }

    private fun join(array: org.json.JSONArray): String = buildList {
        for (i in 0 until array.length()) add(array.optString(i))
    }.joinToString(", ")
    private fun field(hintText: String) = EditText(this).apply { hint = hintText; isSingleLine = true }
    private fun title(text: String) = TextView(this).apply { this.text = text; textSize = 17f; setTypeface(typeface, Typeface.BOLD); setPadding(0, 0, 0, dp(6)) }
    private fun button(text: String, action: () -> Unit) = MaterialButton(this).apply { this.text = text; setOnClickListener { action() } }
    private fun card() = MaterialCardView(this).apply { applyGe360Card(); layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(9); bottomMargin = dp(7) } }
    private fun lp52() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52))
    private fun money(v: Double) = NumberFormat.getCurrencyInstance(Locale.ITALY).format(v)
    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
