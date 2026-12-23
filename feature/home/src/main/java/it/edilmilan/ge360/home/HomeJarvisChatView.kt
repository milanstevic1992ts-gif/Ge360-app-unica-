package it.edilmilan.ge360.home

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.text.InputType
import android.util.AttributeSet
import android.view.Gravity
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.centrocantiere.JobsiteWorkflowStore
import it.edilmilan.ge360.centrocantiere.WorkflowSources
import it.edilmilan.ge360.centrocantiere.WorkflowTask
import it.edilmilan.ge360.core.bridge.BridgeService
import it.edilmilan.ge360.core.bridge.JsonHttpClient
import it.edilmilan.ge360.core.bridge.SecureBridgeSettings
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import it.edilmilan.ge360.core.common.ui.applyGe360Card
import it.edilmilan.ge360.core.common.ui.brandRounded
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import it.edilmilan.ge360.jarvis.JarvisActivity
import it.edilmilan.ge360.jarvis.JarvisProtocol
import it.edilmilan.ge360.jarvis.JarvisReliabilityPolicy
import it.edilmilan.ge360.jarvis.JarvisSessionScope
import androidx.appcompat.app.AlertDialog
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.Locale
import java.util.UUID
import kotlin.concurrent.thread

/**
 * Chat Jarvis compatta per la Home.
 *
 * La conversazione viene elaborata dal GE360 Backend. Quando il backend restituisce
 * un'azione `ge360.reminder.create`, il telefono la materializza nello stesso
 * JobsiteWorkflowStore usato dal blocco Promemoria della Home.
 */
class HomeJarvisChatView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    private data class ChatLine(val role: String, val text: String, val timestamp: Long)
    private data class ReminderSaveResult(val ok: Boolean, val detail: String)

    private val settings = SecureBridgeSettings(context.applicationContext)
    private val http = JsonHttpClient()
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private var generation=0L
    private var saving=false

    /** Una risposta con i suoi pulsanti. [undo]: si puo' tornare indietro con un tocco. */
    class Reply(val text: String, val actions: List<Choice> = emptyList(), val undo: (() -> Unit)? = null)
    class Choice(val label: String, val run: () -> Reply)

    /** Quello che il telefono capisce e fa da solo. Gira in background; null e la frase va avanti. */
    var answerHere: ((String) -> Reply?)? = null
    /** L'assistente personale, se c'e': vero quando ha ricevuto la frase e rispondera' lui. In background. */
    var assistant: ((id: String, text: String) -> Boolean)? = null
    /** Il testo di ogni risposta, senza le note di servizio. */
    var onReply: ((String) -> Unit)? = null

    private lateinit var messages: LinearLayout
    private lateinit var choices: LinearLayout
    private lateinit var status: TextView
    private lateinit var input: EditText
    private lateinit var send: MaterialButton

    init {
        orientation = VERTICAL
        buildUi()
        renderHistory()
        updateConnectionLabel()
    }

    private fun buildUi() {
        addView(MaterialCardView(context).apply {
            applyGe360Card(fill = Ge360Brand.ForestSoft, stroke = Ge360Brand.Forest, radiusDp = 22)
            strokeWidth = dp(2)
            addView(LinearLayout(context).apply {
                orientation = VERTICAL
                setPadding(dp(15), dp(14), dp(15), dp(14))

                addView(LinearLayout(context).apply {
                    orientation = HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    addView(LinearLayout(context).apply {
                        orientation = VERTICAL
                        addView(TextView(context).apply {
                            text = "JARVIS CHAT"
                            textSize = 12f
                            letterSpacing = 0.08f
                            setTypeface(typeface, Typeface.BOLD)
                            setTextColor(Ge360Brand.Forest)
                        })
                        addView(TextView(context).apply {
                            text = "Parla in fretta: segno, ricordo e ti chiedo se hai preso."
                            textSize = 15.5f
                            setTypeface(typeface, Typeface.BOLD)
                            setTextColor(Ge360Brand.ForestDark)
                            setPadding(0, dp(2), 0, 0)
                        })
                    }, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    addView(MaterialButton(context).apply {
                        text = "APRI"
                        textSize = 12f
                        setOnClickListener {
                            context.startActivity(Intent(context, JarvisActivity::class.java))
                        }
                    }, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(42)))
                })

                status = TextView(context).apply {
                    textSize = 12f
                    setTextColor(Ge360Brand.TextSecondary)
                    setPadding(0, dp(6), 0, dp(4))
                }
                addView(status)

                messages = LinearLayout(context).apply {
                    orientation = VERTICAL
                }
                addView(messages, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                choices = LinearLayout(context).apply { orientation = VERTICAL }
                addView(choices, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

                addView(LinearLayout(context).apply {
                    orientation = HORIZONTAL
                    gravity = Gravity.BOTTOM
                    setPadding(0, dp(10), 0, 0)

                    input = EditText(context).apply {
                        hint = "Scrivi a Jarvis…"
                        minLines = 1
                        maxLines = 4
                        textSize = 14f
                        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                        imeOptions = EditorInfo.IME_ACTION_SEND
                        background = context.brandRounded(
                            fill = Ge360Brand.Surface,
                            stroke = Ge360Brand.BorderStrong,
                            radiusDp = 16,
                            strokeDp = 1
                        )
                        setPadding(dp(12), dp(10), dp(12), dp(10))
                        setOnEditorActionListener { _, actionId, _ ->
                            if (actionId == EditorInfo.IME_ACTION_SEND) {
                                sendMessage()
                                true
                            } else false
                        }
                    }
                    addView(input, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginEnd = dp(7)
                    })

                    send = MaterialButton(context).apply {
                        text = "INVIA"
                        textSize = 12f
                        minWidth = dp(72)
                        setOnClickListener { sendMessage() }
                    }
                    addView(send, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(50)))
                })
            })
        }, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun updateConnectionLabel() {
        val config = settings.get(BridgeService.JARVIS)
        status.text = if (config.configured) {
            "● Backend configurato · stessa sessione di Jarvis. Cronologia locale anche di sessioni precedenti."
        } else {
            "○ Backend non configurato · tocca APRI per configurarlo"
        }
    }

    override fun onDetachedFromWindow() {
        generation++
        super.onDetachedFromWindow()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!saving) setBusy(false,"● Apri Jarvis per verificare la connessione")
    }

    /** Invia una frase dettata. Falso se non e' partita: resta scritta nel campo. */
    fun say(text: String): Boolean {
        input.setText(text)
        sendMessage()
        return input.text.isEmpty()
    }

    /** Un messaggio che arriva da solo: la risposta dell'assistente, una domanda di Jarvis. */
    fun incoming(reply: Reply) {
        appendLine("assistant",reply.text)
        showActions(reply)
        onReply?.invoke(reply.text)
    }

    private fun showActions(reply: Reply) {
        choices.removeAllViews()
        val undo = reply.undo?.let { back -> listOf(Choice("Annulla") { back(); Reply("Annullato.") }) }.orEmpty()
        (reply.actions + undo).forEach { choice ->
            choices.addView(context.geSecondaryButton(choice.label) { if(send.isEnabled) work({ choice.run() }) {} },
                LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
        }
    }

    /** Esegue in background e mostra la risposta; [otherwise] quando non c'e' risposta. */
    private fun work(job: () -> Reply?, otherwise: () -> Unit) {
        val current=++generation
        setBusy(true,"Un attimo…")
        thread(name="ge360-home-answer") {
            val outcome=runCatching(job)
            main.post {
                if(!isAttachedToWindow || current!=generation) return@post
                val reply=outcome.getOrElse { Reply(it.message ?: "Dati non disponibili") }
                setBusy(false,if(outcome.isSuccess) "● Pronto" else "○ Non riuscito")
                if(reply!=null) incoming(reply) else otherwise()
            }
        }
    }

    private fun sendMessage() {
        if(!send.isEnabled || JarvisSessionScope.busy() || saving) return
        val text=input.text.toString().trim()
        if(!JarvisReliabilityPolicy.validText(text)) {
            status.text="Scrivi una richiesta entro 12.000 caratteri"; return
        }
        input.text.clear()
        choices.removeAllViews()
        appendLine("user",text)
        val here=answerHere ?: return askServer(text)
        work({ here(text) }) { askServer(text) }
    }

    private fun askServer(text: String) {
        if(JarvisSessionScope.uncertain(context)) {
            status.text="Esito precedente incerto: apri Jarvis e verifica sul server"; return
        }
        val config=settings.get(BridgeService.JARVIS)
        if(!config.configured) {
            incoming(Reply("Questa non l'ho capita. Prova così: «cantiere via Roma portare la colla». Per il resto serve il server: collegalo da APRI.")); return
        }
        val session=runCatching { JarvisSessionScope.session(context,config) }.getOrElse {
            status.text="Sessione non disponibile"; return
        }
        if(!JarvisSessionScope.acquire()) return
        val requestId=UUID.randomUUID().toString()
        val current=++generation
        val scopeRevision=JarvisSessionScope.revision()
        setBusy(true,"Jarvis sta analizzando…")
        val body=JSONObject().put("text",text).put("sessionId",session)
            .put("dryRun",true).put("clientDate",LocalDate.now().toString())
        thread(name="ge360-home-jarvis") {
            // L'assistente risponde con calma: la frase e' consegnata, la risposta arriva da sola.
            val handed=runCatching { assistant?.invoke(requestId,text) ?: false }
            if(handed.getOrDefault(true)) {
                main.post {
                    JarvisSessionScope.release()
                    if(!isAttachedToWindow || current!=generation) return@post
                    setBusy(false,if(handed.isSuccess) "● Consegnato, aspetto la risposta" else "○ Non consegnato")
                    if(handed.isFailure) incoming(Reply("Il tuo assistente adesso non risponde. Riprova tra poco."))
                }
                return@thread
            }
            val response=runCatching {
                val root=http.request(config,"/api/jarvis/text","POST",body,
                    timeoutMs=JarvisReliabilityPolicy.TIMEOUT_MS).jsonObject()
                JarvisProtocol.parse(root,session,text,true)
            }
            main.post {
                JarvisSessionScope.release()
                if(!isAttachedToWindow || current!=generation) return@post
                setBusy(false,"Risposta non confermata")
                if(settings.get(BridgeService.JARVIS)!=config ||
                    runCatching { JarvisSessionScope.session(context,config) }.getOrNull()!=session) return@post
                response.onSuccess { parsed ->
                    val reminder=parsed.reminder
                    if(reminder!=null) {
                        appendLine("assistant","Promemoria proposto: ${reminder.title}. Non ancora salvato.")
                        onReply?.invoke("Promemoria: ${reminder.title}. Controlla e premi Salva.")
                        confirmReminder(reminder,requestId,current,config,session,scopeRevision)
                    } else {
                        appendLine("assistant",parsed.reply+"\n\nRisposta del server: verifica eventuali dati aziendali negli archivi."+
                            if(parsed.memory!=null) "\nApri Jarvis per una nuova analisi e conferma della memoria." else "")
                        onReply?.invoke(parsed.reply)
                    }
                    status.text="● Risposta ricevuta · nessuna esecuzione automatica"
                }.onFailure {
                    onReply?.invoke("Jarvis non risponde. Riprova tra poco.")
                    appendLine("assistant","Analisi non disponibile o risposta non valida. Riprova manualmente.")
                    status.text="○ Risposta non confermata"
                }
            }
        }
    }

    private fun confirmReminder(action:JarvisProtocol.Reminder,requestId:String,current:Long,
                                config:it.edilmilan.ge360.core.bridge.BridgeServiceConfig,session:String,scopeRevision:Long) {
        val app=context.applicationContext
        setBusy(true,"Verifica cantiere del promemoria…")
        thread(name="ge360-reminder-preview") {
            val preview=runCatching {
                JobsiteStore(app).use { jobs ->
                    resolveJobsite(action.jobHint,jobs.list().filter { it.status!=JobsiteStore.STATUS_ARCHIVED })
                }
            }
            main.post {
                if(!isAttachedToWindow || generation!=current) return@post
                setBusy(false,"Promemoria non salvato")
                preview.onSuccess { job ->
                    val date=action.due?.toString() ?: "Senza scadenza"
                    val scope=job?.displayTitle() ?: "Generale"
                    val unresolved=if(job==null && action.jobHint.isNotBlank())
                        "\nRiferimento non associato: ${action.jobHint}" else ""
                    AlertDialog.Builder(context).setTitle("Conferma promemoria")
                        .setMessage("${action.title}\nData: $date\nCantiere: $scope$unresolved\n\nControlla i dati prima del salvataggio.")
                        .setNegativeButton("Annulla",null)
                        .setPositiveButton("Salva") { _,_ ->
                            if(!isAttachedToWindow || generation!=current || saving ||
                                JarvisSessionScope.busy() || JarvisSessionScope.uncertain(context) ||
                                JarvisSessionScope.revision()!=scopeRevision ||
                                settings.get(BridgeService.JARVIS)!=config ||
                                runCatching { JarvisSessionScope.session(context,config) }.getOrNull()!=session) {
                                status.text="Contesto cambiato: ripeti l'analisi"; return@setPositiveButton
                            }
                            saving=true
                            setBusy(true,"Salvataggio promemoria…")
                            thread(name="ge360-reminder-save") {
                                val outcome=runCatching { saveReminder(action,requestId,job?.ge360Id) }
                                main.post {
                                    saving=false
                                    if(!isAttachedToWindow || generation!=current) return@post
                                    val saved=outcome.getOrElse { ReminderSaveResult(false,"Salvataggio non confermato: verifica Promemoria prima di ripetere.") }
                                    appendLine("assistant",saved.detail)
                                    setBusy(false,if(saved.ok) "Promemoria salvato" else "Salvataggio non confermato")
                                    if(saved.ok) findTodayDashboard()?.refresh()
                                }
                            }
                        }.show()
                }.onFailure { status.text="Cantiere non verificabile: promemoria non salvato" }
            }
        }
    }

    private fun saveReminder(action:JarvisProtocol.Reminder,requestId:String,expectedJob:String?):ReminderSaveResult {
        val app=context.applicationContext
        return JobsiteStore(app).use { jobs ->
            JobsiteWorkflowStore(app).use { workflow ->
                val job=resolveJobsite(action.jobHint,jobs.list().filter { it.status!=JobsiteStore.STATUS_ARCHIVED })
                require(job?.ge360Id==expectedJob) { "Associazione cantiere cambiata" }
                val detail=buildString {
                    append("Creato da Jarvis dopo conferma")
                    if(job==null && action.jobHint.isNotBlank()) append(" · riferimento non associato: ${action.jobHint}")
                    append("\nOrigine: ${action.source}")
                }
                workflow.saveConfirmedJarvisReminder(WorkflowTask(
                    ge360Id=requestId,jobsiteId=job?.ge360Id ?: GENERAL_REMINDER_SCOPE,
                    workType=job?.workType ?: GENERAL_WORK_TYPE,templateId=reminderToken(action.due),
                    phase=if(job==null) "Promemoria generale" else "Promemoria",
                    sortOrder=REMINDER_SORT_BASE+(System.currentTimeMillis()%900_000L).toInt(),
                    title=action.title,detail=detail,source=WorkflowSources.MANUAL
                ))
                ReminderSaveResult(true,"Salvato nei Promemoria · ${job?.displayTitle() ?: "Generale"}.")
            }
        }
    }

    /** Do not infer identity from fuzzy text. An ambiguous reference stays general. */
    private fun resolveJobsite(hint:String,jobs:List<JobsiteRecord>):JobsiteRecord? {
        val needle=normalize(hint)
        if(needle.isBlank()) return null
        return jobs.filter { job ->
            listOf(job.code,job.title,job.address,job.displayTitle()).any { normalize(it)==needle }
        }.singleOrNull()
    }

    private fun normalize(value: String): String = value
        .lowercase(Locale.ITALY)
        .replace(Regex("[^a-z0-9à-ÿ]+"), " ")
        .trim()
        .replace(Regex("\\s+"), " ")

    private fun reminderToken(due: LocalDate?): String =
        REMINDER_PREFIX + (due?.toString() ?: REMINDER_PERSISTENT)

    private fun setBusy(busy: Boolean, label: String) {
        send.isEnabled = !busy
        input.isEnabled = !busy
        status.text = label
    }

    private fun appendLine(role: String, text: String) {
        val history = readHistory().toMutableList()
        history += ChatLine(role, text.take(MAX_MESSAGE_CHARS), System.currentTimeMillis())
        writeHistory(history.takeLast(MAX_HISTORY))
        renderHistory()
    }

    private fun renderHistory() {
        messages.removeAllViews()
        val history = readHistory()
        if (history.isEmpty()) {
            messages.addView(bubble(ChatLine(
                "assistant",
                "Ciao. Scrivimi cose normali tipo “domani sopralluogo in via Mulino a Vento”, “dobbiamo comprare colla” oppure fammi una domanda sul lavoro.",
                System.currentTimeMillis()
            )))
            return
        }
        history.takeLast(VISIBLE_HISTORY).forEach { messages.addView(bubble(it)) }
    }

    private fun bubble(line: ChatLine): ViewGroup {
        val user = line.role == "user"
        return LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = if (user) Gravity.END else Gravity.START
            setPadding(0, dp(4), 0, dp(4))
            addView(TextView(context).apply {
                text = line.text
                textSize = 13f
                setTextColor(if (user) Ge360Brand.OnPrimary else Ge360Brand.ForestDark)
                setPadding(dp(12), dp(9), dp(12), dp(9))
                background = context.brandRounded(
                    fill = if (user) Ge360Brand.PrimaryDark else Ge360Brand.Surface,
                    stroke = if (user) Ge360Brand.PrimaryDark else Ge360Brand.Border,
                    radiusDp = 15,
                    strokeDp = 1
                )
            }, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.88f))
        }
    }

    private fun readHistory(): List<ChatLine> = runCatching {
        val raw = prefs.getString(KEY_HISTORY, "[]").orEmpty()
        val array = JSONArray(raw.ifBlank { "[]" })
        buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val role = item.optString("role")
                val text = item.optString("text")
                if (role in setOf("user", "assistant") && text.isNotBlank()) {
                    add(ChatLine(role, text, item.optLong("timestamp", 0L)))
                }
            }
        }
    }.getOrDefault(emptyList())

    private fun writeHistory(lines: List<ChatLine>) {
        val array = JSONArray()
        lines.forEach { line ->
            array.put(JSONObject()
                .put("role", line.role)
                .put("text", line.text)
                .put("timestamp", line.timestamp))
        }
        prefs.edit().putString(KEY_HISTORY, array.toString()).apply()
    }

    private fun findTodayDashboard(): TodayDashboardView? {
        var current: android.view.View? = this
        while (current != null) {
            if (current is TodayDashboardView) return current
            current = current.parent as? android.view.View
        }
        return rootView?.findViewById(R.id.todayDashboard)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        /** Una riga arrivata mentre la chat e' chiusa: si vede alla prossima apertura. */
        fun leave(context: Context, text: String) {
            val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val array = runCatching { JSONArray(prefs.getString(KEY_HISTORY, "[]")) }.getOrDefault(JSONArray())
            array.put(JSONObject().put("role", "assistant").put("text", text.take(MAX_MESSAGE_CHARS)).put("timestamp", System.currentTimeMillis()))
            prefs.edit().putString(KEY_HISTORY, array.toString()).apply()
        }

        const val VIEW_TAG = "ge360_home_jarvis_chat"
        private const val PREFS = "ge360_home_jarvis_chat"
        private const val JARVIS_PREFS = "ge360_jarvis_ui"
        private const val KEY_HISTORY = "history_v1"
        private const val MAX_HISTORY = 24
        private const val VISIBLE_HISTORY = 8
        private const val MAX_MESSAGE_CHARS = 4_000

        private const val REMINDER_ACTION = "ge360.reminder.create"
        private const val REMINDER_PREFIX = "dashboard-reminder:"
        private const val REMINDER_PERSISTENT = "persistent"
        private const val REMINDER_SORT_BASE = 1_000_000
        private const val GENERAL_REMINDER_SCOPE = "__ge360_home_general__"
        private const val GENERAL_WORK_TYPE = "Generale"
    }
}
