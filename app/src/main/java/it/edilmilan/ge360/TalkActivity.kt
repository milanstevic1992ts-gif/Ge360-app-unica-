package it.edilmilan.ge360

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import it.edilmilan.ge360.core.common.ui.*
import it.edilmilan.ge360.home.HomeJarvisChatView
import it.edilmilan.ge360.jarvis.JarvisProtocol
import java.time.LocalDate
import java.util.Locale

/**
 * «Parla con Jarvis»: si parla con la dettatura di Android, la risposta è scritta e letta ad alta voce.
 * Ascolta solo dopo un tocco. Niente viene salvato senza la conferma di Milan.
 */
class TalkActivity : BaseGeActivity() {
    private lateinit var chat: HomeJarvisChatView
    private lateinit var scroll: ScrollView
    private val prefs by lazy { getSharedPreferences("ge360_talk", MODE_PRIVATE) }
    private var voice: TextToSpeech? = null
    private var voiceReady = false
    /** Si legge ad alta voce solo la risposta a una domanda fatta a voce. */
    private var spoken = false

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
            answerHere = { text -> TalkAnswers.question(text)?.let { question -> { TalkReader.answer(app, question) } } }
            withoutServer = { text ->
                TalkAnswers.reminder(text, LocalDate.now())?.let { JarvisProtocol.Reminder(it.title, it.due, "", text) }
            }
            onReply = { reply -> show(reply) }
        }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(gePageTitle("Assistente", "Parla con Jarvis") { finish() })
            addView(geSignatureText("Prova: «cosa devo fare domani», «che scadenze ho», «ricordami domani di comprare la colla».", GeType.BODY_SM))
            addView(chat)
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
        }
        closeOnDestroy { voice?.shutdown(); voice = null; voiceReady = false }
        if (savedInstanceState == null && intent.getBooleanExtra(LISTEN, false)) listen()
    }

    override fun onStop() {
        voice?.stop()
        super.onStop()
    }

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
        scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
        if (spoken && voiceReady && prefs.getBoolean(ALOUD, true))
            voice?.speak(TalkAnswers.aloud(reply), TextToSpeech.QUEUE_FLUSH, null, "ge360-talk")
        spoken = false
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    companion object {
        private const val ALOUD = "aloud"
        private const val LISTEN = "it.edilmilan.ge360.LISTEN"
        /** Un tocco solo: la schermata si apre e ascolta subito. */
        fun listening(context: Context): Intent = Intent(context, TalkActivity::class.java).putExtra(LISTEN, true)
    }
}
