package it.edilmilan.ge360

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import it.edilmilan.ge360.core.bridge.*
import java.util.UUID
import java.util.concurrent.Executors

/** Explicit text-only submission. No automatic document upload or business mutations. */
class UltronConnectActivity : AppCompatActivity() {
    private val secure by lazy { SecureBridgeSettings(applicationContext) }
    private val pending by lazy { getSharedPreferences("ge360_ultron_pending_v1", MODE_PRIVATE) }
    private val main = Handler(Looper.getMainLooper())
    private var busy = false
    private var visible = false
    private lateinit var url: EditText
    private lateinit var token: EditText
    private lateinit var prompt: EditText
    private lateinit var result: TextView
    private lateinit var save: Button
    private lateinit var check: Button
    private lateinit var send: Button
    private lateinit var refresh: Button
    private lateinit var clear: Button
    private fun key() = pending.getString("key", "").orEmpty()
    private fun id() = pending.getString("id", "").orEmpty()
    private val poll = object : Runnable {
        override fun run() {
            if (!visible || isDestroyed) return
            if (!busy && id().isNotBlank()) refreshStatus()
            main.postDelayed(this, 10000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = (16 * resources.displayMetrics.density).toInt()
            setPadding(p, p, p, p)
        }
        fun label(value: String) = TextView(this).apply { text = value; textSize = 16f; box.addView(this) }
        fun field(hintText: String, type: Int) = EditText(this).apply {
            hint = hintText; inputType = type; isSaveEnabled = false; box.addView(this)
        }
        fun button(title: String, action: () -> Unit) = Button(this).apply {
            text = title; isAllCaps = false; setOnClickListener { action() }; box.addView(this)
        }
        box.addView(it.edilmilan.ge360.core.common.ui.buildScreenHeaderWithSubtitle(
            this, "Ultron Connect", "Dot di ChatGPT", { finish() }))
        label("Invia incarichi testuali al tuo Dots Bridge. Nessun dato aziendale viene allegato automaticamente.")
        val config = secure.get(BridgeService.ULTRON)
        url = field("https://indirizzo-del-tuo-bridge", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        url.setText(config.baseUrl)
        token = field("Chiave API locale Dots Bridge", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        save = button("Salva configurazione") { saveConfig() }
        check = button("Verifica connessione") {
            runIo({ client().checkConnection() }) { result.text = "API autenticata. La consegna a Ultron richiede una sottoscrizione attiva sul canale ge360-ultron." }
        }
        label("Incarico")
        prompt = field("Scrivi a Ultron…", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE).apply {
            minLines = 4
        }
        send = button("Invia incarico") { submit() }
        refresh = button("Aggiorna risposta") { refreshStatus() }
        clear = button("Nuovo incarico / archivia vista") {
            AlertDialog.Builder(this).setTitle("Archivia vista locale?")
                .setMessage("La richiesta sul server non viene annullata. Se la risposta è ancora in corso, annota l'identificativo prima di proseguire.")
                .setNegativeButton("Annulla", null).setPositiveButton("Archivia") { _, _ ->
                    if (pending.edit().clear().commit()) { result.text = "Nessun incarico aperto"; prompt.setText("") }
                    updateControls()
                }.show()
        }
        result = label(if (id().isNotBlank()) "Incarico: " + id()
            else if (key().isNotBlank()) "Invio non confermato. Reinserisci esattamente lo stesso testo per riprovare con la stessa chiave."
            else "Non ancora collegato.")
        result.setTextIsSelectable(true)
        setContentView(ScrollView(this).apply { addView(box) })
        updateControls()
    }

    override fun onStart() { super.onStart(); visible = true; main.post(poll) }
    override fun onStop() { visible = false; main.removeCallbacks(poll); super.onStop() }

    private fun client() = UltronBridgeClient(secure.get(BridgeService.ULTRON))
    private fun updateControls() {
        val unlocked = !busy && key().isBlank()
        save.isEnabled = unlocked; url.isEnabled = unlocked; token.isEnabled = unlocked
        check.isEnabled = !busy
        send.isEnabled = !busy && id().isBlank()
        refresh.isEnabled = !busy && id().isNotBlank()
        clear.isEnabled = !busy && key().isNotBlank()
        send.text = if (key().isBlank()) "Invia incarico" else "Riprendi invio (stesso testo)"
    }
    private fun saveConfig() {
        runCatching {
            val old = secure.get(BridgeService.ULTRON)
            val endpoint = url.text.toString().trim().trimEnd('/')
            val supplied = token.text.toString().trim()
            val secret = supplied.ifBlank { if (endpoint == old.baseUrl) old.token else "" }
            // Validate before writing; no plaintext transport.
            UltronBridgeClient(BridgeServiceConfig(endpoint, secret))
            secure.save(BridgeService.ULTRON, endpoint, secret, false)
        }.onSuccess { token.setText(""); result.text = "Configurazione salvata. Verifica la connessione." }
         .onFailure { result.text = "Configurazione non valida. Inserisci un URL HTTPS e una chiave del tuo Dots Bridge." }
    }
    private fun submit() {
        val text = prompt.text.toString()
        if (text.isBlank() || text.length > UltronBridgeProtocol.MAX_TEXT) {
            result.text = "Inserisci un incarico valido (massimo 16000 caratteri)."; return
        }
        val fingerprint = UltronBridgeProtocol.fingerprint(text)
        val existing = key()
        if (existing.isNotBlank() && pending.getString("fingerprint", "") != fingerprint) {
            result.text = "L'invio precedente non è confermato: riprova con lo stesso testo o archivia la vista."; return
        }
        val config = secure.get(BridgeService.ULTRON)
        val bridge = runCatching { UltronBridgeClient(config) }.getOrElse {
            result.text = "Salva prima una configurazione valida."; return
        }
        val requestKey = existing.ifBlank { UUID.randomUUID().toString() }
        if (!pending.edit().putString("key", requestKey).putString("fingerprint", fingerprint).commit()) {
            result.text = "Impossibile salvare la chiave di invio. Nessuna richiesta inviata."; return
        }
        runIo({
            val assigned = bridge.send(text, requestKey)
            if (key() == requestKey) check(pending.edit().putString("id", assigned).commit())
            assigned
        }) { assigned ->
            prompt.setText("")
            result.text = "Incarico registrato: $assigned\nIn attesa della risposta di Ultron."
        }
    }
    private fun refreshStatus() {
        val assigned = id()
        if (assigned.isBlank() || busy) return
        runIo({ client().status(assigned) }) { state ->
            result.text = buildString {
                append("Incarico: ").append(assigned)
                append("\nConsegna: ").append(state.delivery)
                append("\nRisposta: ").append(state.reply)
                for (u in state.updates) {
                    append("\n\n").append(when (u.kind) {
                        "reply" -> "Ultron"; "cancel" -> "Annullato"; else -> "Aggiornamento"
                    }).append(":\n").append(u.text)
                }
                if (state.truncated) append("\n\nLimite aggiornamenti raggiunto: consulta anche il server.")
            }
            // Do not keep polling a terminal request; manual refresh remains available.
            if (state.terminal) main.removeCallbacks(poll)
        }
    }
    private fun <T> runIo(work: () -> T, done: (T) -> Unit) {
        if (busy) return
        busy = true; updateControls()
        executor.execute {
            val outcome = runCatching(work)
            main.post {
                if (isDestroyed || isFinishing) return@post
                busy = false
                outcome.onSuccess(done).onFailure {
                    val code = (it as? BridgeHttpException)?.code
                    result.text = when {
                        code == 401 || code == 403 -> "Autenticazione non valida. Verifica la chiave sul server."
                        code == 409 -> "Conflitto o sottoscrizione non disponibile. Controlla il canale ge360-ultron sul server."
                        else -> "Comunicazione non confermata. Nessun reinvio automatico."
                    } + if (id().isNotBlank()) "\nIncarico: " + id() else ""
                }
                updateControls()
            }
        }
    }
    companion object {
        private val executor = Executors.newSingleThreadExecutor()
    }
}
