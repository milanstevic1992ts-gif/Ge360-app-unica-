package it.edilmilan.ge360

import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import it.edilmilan.ge360.core.common.ui.*
import org.json.JSONObject
import java.time.LocalDate

/** «Scadenze»: tasse da mettere da parte, pagamenti, DURC e documenti. Disegno: Figma, «Scadenze e documenti». */
class ObligationsActivity : BaseGeActivity() {
    private data class Data(val loaded: ServerReports.Loaded, val page: Obligations, val tax: Obligations.Tax?)

    private lateinit var body: LinearLayout
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = geScreen()
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dp(GeSpace.XXL)) }
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        head()
        body.addView(geSignatureText("Un attimo…", GeType.BODY))
        load()
    }

    private fun head() = body.addView(gePageTitle("FISCO", "Scadenze") { finish() })

    private fun load() {
        geLoad({
            val loaded = ServerReports.read(applicationContext, "/api/v1/obligations?days=120")
            // La stima e' un di piu': se manca, le scadenze si vedono lo stesso.
            Data(loaded, Obligations.parse(loaded.json), runCatching { Obligations.tax(ServerReports.read(applicationContext, "/api/v1/obligations/tax").json) }.getOrNull())
        }) { result ->
            body.removeAllViews()
            head()
            result.onSuccess(::render).onFailure {
                body.addView(geEmptyState("Scadenze non disponibili", it.message ?: "Riprova", "Riprova") { load() })
            }
        }
    }

    private fun render(data: Data) {
        if (data.loaded.offline) body.addView(serverCopyNote(data.loaded.at))
        data.tax?.let { tax ->
            body.addView(geStatRow(
                geStatTile("Metti da parte") { value, detail -> value.text = tax.percent?.let { "$it%" } ?: "—"; detail.text = "di quello che incassi" },
                geStatTile("Tasse stimate ${tax.year}") { value, detail -> value.text = wholeEuro(tax.total); detail.text = "INPS compresa" }),
                geButtonParams(GeSpace.MD))
        }
        val late = data.page.deadlines.filter { it.late }
        if (data.page.todo.isNotEmpty() || late.isNotEmpty()) {
            body.addView(geSectionLabel("Da fare"))
            late.forEach { row -> body.addView(geStatusRow(row.title, "Era per il " + Obligations.shortDate(row.date), "›", GeTone.DANGER) { finished(row) }) }
            data.page.todo.forEach { row -> body.addView(geStatusRow(row.title, "", "›", GeTone.DANGER) { task(row) }) }
        }
        body.addView(geSectionLabel("Prossime scadenze"))
        val next = data.page.deadlines.filterNot { it.late }
        if (next.isEmpty()) body.addView(geStatusRow("Niente nei prossimi quattro mesi", "", "", GeTone.SUCCESS))
        next.forEach { row ->
            body.addView(geStatusRow(row.title, row.note, Obligations.shortDate(row.date), if (row.daysLeft <= SOON_DAYS) GeTone.ACCENT else GeTone.NEUTRAL) { finished(row) })
        }
        body.addView(geSectionLabel("Documenti"))
        data.page.documents.forEach { row ->
            val left = row.daysLeft
            body.addView(geStatusRow(row.title, Obligations.detail(row), when (row.state) {
                Obligations.State.VALID -> "OK"
                Obligations.State.EXPIRING -> "$left gg"
                Obligations.State.EXPIRED -> "Scaduto"
                Obligations.State.MISSING -> "›"
            }, when (row.state) {
                Obligations.State.VALID -> GeTone.SUCCESS
                Obligations.State.EXPIRING -> GeTone.ACCENT
                Obligations.State.EXPIRED -> GeTone.DANGER
                Obligations.State.MISSING -> GeTone.NEUTRAL
            }) { document(row) })
        }
        val notes = listOf("Stima di massima. Conferma importi e date con la commercialista.") + data.tax?.notes.orEmpty().drop(1)
        body.addView(geSignatureText(notes.joinToString("\n"), GeType.BODY_SM), geButtonParams(GeSpace.LG))
    }

    private fun finished(row: Obligations.Deadline) = geBottomSheet(row.title, listOf(Obligations.shortDate(row.date), row.note).filter { it.isNotBlank() }.joinToString(" · ")) { content, sheet ->
        content.addView(gePrimaryButton("Fatto: pagato o inviato") {
            save("/api/v1/obligations/${row.id}/done", JSONObject().put("done", true)) { sheet.dismiss() }
        }, geButtonParams(GeSpace.MD))
        content.addView(geSecondaryButton("Non ancora") { sheet.dismiss() }, geButtonParams(GeSpace.SM))
    }.show()

    private fun task(row: Obligations.Todo) = geBottomSheet(row.title, row.note) { content, sheet ->
        if (row.id == Obligations.WASTE_TODO) content.addView(gePrimaryButton("Mi sono iscritto") {
            save("/api/v1/obligations/profile", JSONObject().put("wasteRegister", true)) { sheet.dismiss() }
        }, geButtonParams(GeSpace.MD))
        content.addView(geSecondaryButton("Non ancora") { sheet.dismiss() }, geButtonParams(GeSpace.SM))
    }.show()

    private fun document(row: Obligations.Document) {
        val durc = row.kind == Obligations.DURC
        geBottomSheet(row.title, if (durc) "Vale 120 giorni dalla data della richiesta." else null) { content, sheet ->
            val body = JSONObject()
            if (row.kind != Obligations.LICENCE) {
                val key = if (durc) "issuedOn" else "expiresOn"
                val start = if (durc) LocalDate.now(SiteDayStore.ZONE) else row.expires ?: LocalDate.now(SiteDayStore.ZONE).plusYears(1)
                body.put(key, start.toString())
                content.addView(geDateButton(if (durc) "Richiesto il " else "Scade il ", start) { body.put(key, it.toString()) }, geButtonParams(GeSpace.MD))
            }
            content.addView(gePrimaryButton(if (row.kind == Obligations.LICENCE) "Ce l’ho" else "Salva") {
                save("/api/v1/obligations/documents/${row.kind}", body) { sheet.dismiss() }
            }, geButtonParams(GeSpace.SM))
        }.show()
    }

    private fun save(path: String, content: JSONObject, done: () -> Unit) {
        if (busy) return
        busy = true
        geLoad({ ServerReports.put(applicationContext, path, content) }) { result ->
            busy = false
            result.onSuccess { done(); Toast.makeText(this, "Salvato", Toast.LENGTH_SHORT).show(); load() }
                .onFailure { Toast.makeText(this, (it.message ?: "Errore") + ". Non salvato", Toast.LENGTH_LONG).show() }
        }
    }

    private companion object {
        const val SOON_DAYS = 60
    }
}
