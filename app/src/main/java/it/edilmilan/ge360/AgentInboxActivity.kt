package it.edilmilan.ge360

import android.os.Bundle
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.EditText
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import it.edilmilan.ge360.core.bridge.*
import it.edilmilan.ge360.core.common.ui.*
import java.util.concurrent.Executors

/** Owner-only server inbox. Review is an acknowledgement, never a business action. */
class AgentInboxActivity : AppCompatActivity() {
    private lateinit var body: LinearLayout
    private var status = "pending"
    private var rows = emptyList<AgentInboxItem>()
    private var next: String? = null
    private var busy = false
    private var message = ""
    private val executor = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContentView(geScreen().apply {
            addView(buildScreenHeaderWithSubtitle(this@AgentInboxActivity, "Centro agenti",
                "Analisi, segnalazioni e proposte da verificare", onBack = { finish() }))
            body = LinearLayout(this@AgentInboxActivity).apply {
                orientation = LinearLayout.VERTICAL
            }
            addView(ScrollView(this@AgentInboxActivity).apply { addView(body) },
                LinearLayout.LayoutParams(-1, 0, 1f))
        })
        reload()
    }
    override fun onDestroy() {
        executor.shutdown()
        super.onDestroy()
    }
    private fun client() = AgentInboxClient(SecureBridgeSettings(applicationContext).get(BridgeService.JARVIS))
    private fun label(value: String, strong: Boolean = false) =
        geSignatureText(value, if (strong) GeType.H3 else GeType.BODY_SM, strong)
    private fun button(value: String, action: () -> Unit) =
        geSecondaryButton(value, action).apply { isEnabled = !busy }

    private fun render() {
        body.removeAllViews()
        body.addView(label("GE360 AGENT INBOX", true))
        body.addView(label("Le valutazioni non eseguono operazioni aziendali. I testi degli agenti sono proposte da controllare."))
        for ((key, title) in listOf("pending" to "Da valutare", "approved" to "Approvati",
            "rejected" to "Respinti", "all" to "Tutti")) {
            body.addView(button(if (key == status) "• $title" else title) { status = key; reload() })
        }
        body.addView(button("Aggiorna") { reload() })
        if (message.isNotBlank()) body.addView(label(message))
        if (busy) body.addView(label("Comunicazione con Debian…"))
        if (rows.isEmpty() && !busy && message.isBlank()) body.addView(label("Nessun risultato in questa vista."))
        for (row in rows) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                val p = (12 * resources.displayMetrics.density).toInt()
                setPadding(p, p, p, p)
            }
            val kind = when (row.kind) { "alert" -> "Segnalazione"; "proposal" -> "Proposta"; else -> "Analisi" }
            val review = when (row.reviewStatus) { "approved" -> "Approvato"; "rejected" -> "Respinto"; else -> "Da valutare" }
            val source = when (row.sourceStatus) {
                "current" -> "Riferimento coerente con l'indice"
                "historical_unverified" -> "Versione PDF storica: attualità non attestata"
                "changed" -> "Fonte modificata: richiedere nuova analisi"
                else -> "Fonte non disponibile"
            }
            card.addView(label("$kind · $review", true))
            card.addView(label(row.title, true))
            card.addView(label("${row.agent} · ${row.role} · ${row.eventType}"))
            card.addView(label(row.summary))
            if (row.proposedAction.isNotBlank()) card.addView(label("Proposta: " + row.proposedAction))
            card.addView(label(source))
            card.addView(label("Record: " + row.recordId + (row.sourceRevision?.let { " · revisione $it" } ?: "")))
            if (row.assetId != null) card.addView(label("File Vault: " + row.assetId))
            if (row.reviewNote.isNotBlank()) card.addView(label("Nota titolare: " + row.reviewNote))
            if (row.reviewStatus == "pending") {
                if (row.canApprove) card.addView(button("Approva valutazione") { confirm(row, "approved") })
                card.addView(button("Respingi valutazione") { confirm(row, "rejected") })
            }
            body.addView(card)
        }
        if (next != null && !busy) body.addView(button("Altri risultati") { loadMore() })
    }

    private fun reload() {
        if (busy) return
        rows = emptyList(); next = null; message = ""
        val filter = status
        runIo({ client().list(filter) }) { page ->
            rows = page.items; next = page.nextAfter
        }
    }
    private fun loadMore() {
        val cursor = next ?: return
        val filter = status
        runIo({ client().list(filter, cursor) }) { page ->
            rows = (rows + page.items).distinctBy { it.taskId }
            next = page.nextAfter
        }
    }
    private fun confirm(row: AgentInboxItem, decision: String) {
        if (busy) return
        val note = EditText(this).apply {
            hint = "Nota facoltativa (max 500 caratteri)"
            filters = arrayOf(android.text.InputFilter.LengthFilter(500))
            isSaveEnabled = false
        }
        val approve = decision == "approved"
        val warning = if (row.sourceStatus == "historical_unverified")
            "\nIl PDF potrebbe essere una versione storica." else ""
        AlertDialog.Builder(this).setTitle(if (approve) "Registrare approvazione?" else "Registrare rifiuto?")
            .setMessage("La decisione è definitiva per questo risultato e non modifica fatture, pagamenti, cantieri o documenti." + warning)
            .setView(note).setNegativeButton("Annulla", null)
            .setPositiveButton("Conferma") { _, _ ->
                val value = note.text.toString().trim()
                runIo({ client().review(row, decision, value) }) { result ->
                    // Keep the current review state only after a validated server acknowledgement.
                    rows = rows.map { if (it.taskId == result.taskId) result else it }
                        .filter { status == "all" || it.reviewStatus == status }
                    message = "Valutazione registrata. Nessuna azione aziendale eseguita."
                }
            }.show()
    }

    private fun <T> runIo(work: () -> T, done: (T) -> Unit) {
        if (busy) return
        busy = true; message = ""; render()
        executor.execute {
            val result = runCatching(work)
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                busy = false
                result.onSuccess(done).onFailure {
                    // A failed HTTP response is not proof that the server did not commit.
                    rows = emptyList(); next = null
                    message = "Comunicazione non confermata. Aggiorna per verificare lo stato sul server. Controlla HTTPS, credenziale e versione backend."
                }
                render()
            }
        }
    }
}
