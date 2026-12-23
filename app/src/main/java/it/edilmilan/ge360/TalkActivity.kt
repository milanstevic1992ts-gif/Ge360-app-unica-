package it.edilmilan.ge360

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import it.edilmilan.ge360.core.common.ui.*
import it.edilmilan.ge360.home.HomeJarvisChatView
import it.edilmilan.ge360.home.HomeJarvisChatView.Choice
import it.edilmilan.ge360.home.HomeJarvisChatView.Reply
import java.time.LocalDate
import java.util.Locale

/**
 * Jarvis fa da segretaria: Milan parla con la dettatura di Android, lui segna nelle liste, prepara la checklist,
 * ricorda e chiede «hai preso?». Quello che non capisce lo passa a ULTRON, e la risposta torna qui a voce.
 * Ascolta solo dopo un tocco.
 */
class TalkActivity : BaseGeActivity() {
    private lateinit var chat: HomeJarvisChatView
    private lateinit var scroll: ScrollView
    private lateinit var checklist: LinearLayout
    private val prefs by lazy { getSharedPreferences("ge360_talk", MODE_PRIVATE) }
    private val main = Handler(Looper.getMainLooper())
    private var voice: TextToSpeech? = null
    private var voiceReady = false
    /** Da leggere appena la voce è pronta: la domanda arriva prima di lei. */
    private var waiting: String? = null
    /** Si legge ad alta voce solo la risposta a una domanda fatta a voce. */
    private var spoken = false
    /** Le cose di cui Jarvis ha appena chiesto: «sì» e «non ancora» valgono per queste. */
    @Volatile private var asked: List<Errands.Item> = emptyList()
    private var visible = false
    private var listenUntil = 0L

    private val dictation = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@registerForActivityResult
        val text = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim().orEmpty()
        if (text.isEmpty()) toast("Non ho sentito. Tocca «Parla» e riprova.")
        else chat.post { spoken = true; if (!chat.say(text)) spoken = false }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        val app = applicationContext
        chat = HomeJarvisChatView(this).apply {
            answerHere = { text -> understand(app, text) }
            assistant = { id, text -> AssistantLink.send(app, id, text).also { sent -> if (sent) main.post { follow() } } }
            onReply = { reply -> show(reply) }
        }
        checklist = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(gePageTitle("Segretaria", "Jarvis") { finish() })
            addView(checklist)
            addView(chat)
            addView(geSignatureText("Prova: «domani in via Roma portare la colla», «comprare pittura per via Giulia», «togli la scala da via Roma», «cosa devo portare in via Roma», «che scadenze ho».", GeType.BODY_SM))
        }
        scroll = ScrollView(this).apply { addView(body) }
        setContentView(geScreen().apply {
            addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(CheckBox(context).apply {
                text = "Leggi le risposte ad alta voce"
                isChecked = prefs.getBoolean(ALOUD, true)
                setOnCheckedChangeListener { _, on -> prefs.edit().putBoolean(ALOUD, on).apply(); if (!on) voice?.stop() }
            })
            addView(gePrimaryButton("Parla") { listen() }.apply { minimumHeight = dp(GeTouch.COMFORTABLE + GeSpace.LG) },
                LinearLayout.LayoutParams(-1, -2))
        })
        // Se sul telefono manca la voce italiana la risposta resta scritta.
        voice = TextToSpeech(app) { status ->
            voiceReady = status == TextToSpeech.SUCCESS &&
                (voice?.setLanguage(Locale.ITALIAN) ?: TextToSpeech.LANG_NOT_SUPPORTED) >= TextToSpeech.LANG_AVAILABLE
            waiting?.let { if (visible) speak(it) }
            waiting = null
        }
        closeOnDestroy { voice?.shutdown(); voice = null; voiceReady = false }
        if (savedInstanceState != null) return
        if (intent.getBooleanExtra(LISTEN, false)) listen()
        if (intent.getBooleanExtra(ASK, false)) ask()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(ASK, false)) ask()
    }

    override fun onResume() {
        super.onResume()
        visible = true
        refresh()
        news.run()
    }

    override fun onPause() {
        visible = false
        main.removeCallbacks(news)
        super.onPause()
    }

    override fun onStop() {
        voice?.stop()
        super.onStop()
    }

    // --- capire -------------------------------------------------------------------------------------------------------

    /** In background. Prima la risposta alla sua domanda, poi gli ordini, poi le domande; il resto è per ULTRON. */
    private fun understand(app: Context, text: String): Reply? {
        val open = asked
        if (open.isNotEmpty()) Errands.answer(text, open)?.let { return settle(app, it) }
        return Secretary.handle(app, text) ?: TalkAnswers.question(text)?.let { Reply(TalkReader.answer(app, it)) }
    }

    private fun settle(app: Context, answer: Errands.Answer): Reply {
        asked = emptyList()
        // Una voce tolta nel frattempo non ferma le altre.
        answer.done.forEach { runCatching { ErrandStore.setDone(app, it, true) } }
        val next = if (answer.left.isEmpty()) null else ErrandStore.later(app, answer.left)
        ErrandReminders.dismiss(app)
        val day = when (next) { null -> ""; LocalDate.now().plusDays(1) -> "domani"; else -> "il " + next.format(java.time.format.DateTimeFormatter.ofPattern("d MMMM", Locale.ITALIAN)) }
        return Reply(Errands.said(answer, day))
    }

    /** «Hai preso…?», aperto dall'avviso. */
    private fun ask() = geLoad(work = { ErrandStore.list(applicationContext) }) { result ->
        val today = SiteDayStore.today()
        val items = result.getOrNull().orEmpty()
        val question = Errands.question(items, today) ?: return@geLoad
        val open = Errands.open(items, today)
        asked = open
        spoken = true
        chat.incoming(Reply(question, listOf(
            Choice("Sì, tutto") { settle(applicationContext, Errands.Answer(open, emptyList())) },
            Choice("Non ancora") { settle(applicationContext, Errands.Answer(emptyList(), open)) })))
    }

    // --- checklist ----------------------------------------------------------------------------------------------------

    private fun refresh() {
        geLoad(work = { ErrandStore.list(applicationContext) }) { result ->
        checklist.removeAllViews()
        val items = result.getOrNull() ?: return@geLoad
        val today = SiteDayStore.today()
        val tomorrow = today.plusDays(1)
        listOf("Oggi" to Errands.forDay(items, today, today), "Domani" to Errands.forDay(items, tomorrow, today),
            "Più avanti" to items.filter { it.due?.isAfter(tomorrow) == true }.sortedBy { it.due }).filter { it.second.isNotEmpty() }.forEach { (title, rows) ->
            checklist.addView(geSectionLabel("$title · ${rows.count { !it.done }}"))
            rows.forEach { item ->
                val what = when (item.kind) { Errands.Kind.BUY -> "da comprare"; Errands.Kind.BRING -> "da portare"; Errands.Kind.TODO -> "da fare" }
                checklist.addView(geCheckRow(item.name, listOf(item.amount, what, item.site).filter { it.isNotEmpty() }.joinToString(" · "), item.done) {
                    geLoad(work = { ErrandStore.setDone(applicationContext, item, !item.done) }) { saved ->
                        saved.onFailure { toast(it.message ?: "Non salvato") }
                        refresh()
                    }
                })
            }
        }
        }
    }

    // --- ULTRON -------------------------------------------------------------------------------------------------------

    /** Dopo una frase per ULTRON si guarda spesso per qualche minuto; poi solo quando si riapre. */
    private fun follow() {
        listenUntil = System.currentTimeMillis() + FOLLOW_MS
        main.removeCallbacks(news)
        main.postDelayed(news, POLL_MS)
    }

    private var asking = false
    private val news: Runnable = object : Runnable {
        override fun run() {
            if (!visible) return
            if (System.currentTimeMillis() < listenUntil) main.postDelayed(this, POLL_MS)
            if (asking) return
            asking = true
            geLoad(work = { AssistantLink.news(applicationContext) }) { result ->
                asking = false
                val rows = result.getOrNull().orEmpty()
                if (rows.isEmpty()) return@geLoad
                // Se stava aspettando la risposta la sente, altrimenti la trova scritta.
                rows.forEachIndexed { i, row -> spoken = i == rows.lastIndex && System.currentTimeMillis() < listenUntil; chat.incoming(Reply(row.text)) }
            }
        }
    }

    // --- voce ---------------------------------------------------------------------------------------------------------

    private fun listen() {
        voice?.stop()
        // La finestra di dettatura è di Android: il microfono lo usa lei, l'app riceve solo il testo.
        runCatching {
            dictation.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "it-IT")
                .putExtra(RecognizerIntent.EXTRA_PROMPT, "Dimmi")
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1))
        }.onFailure { toast("Su questo telefono manca la dettatura di Google. Puoi scrivere.") }
    }

    private fun show(reply: String) {
        refresh()
        scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
        if (spoken && prefs.getBoolean(ALOUD, true)) if (voiceReady) speak(reply) else waiting = reply
        spoken = false
    }

    private fun speak(text: String) { voice?.speak(TalkAnswers.aloud(text), TextToSpeech.QUEUE_FLUSH, null, "ge360-talk") }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    companion object {
        private const val ALOUD = "aloud"
        private const val LISTEN = "it.edilmilan.ge360.LISTEN"
        private const val ASK = "it.edilmilan.ge360.ASK"
        private const val POLL_MS = 5_000L
        private const val FOLLOW_MS = 4 * 60_000L
        /** Un tocco solo: la schermata si apre e ascolta subito. */
        fun listening(context: Context): Intent = Intent(context, TalkActivity::class.java).putExtra(LISTEN, true)
        /** Dall'avviso: chiede se è stato preso tutto. */
        fun asking(context: Context): Intent = Intent(context, TalkActivity::class.java).putExtra(ASK, true)
    }
}
