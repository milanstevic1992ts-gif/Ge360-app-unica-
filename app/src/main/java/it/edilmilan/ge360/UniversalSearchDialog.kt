package it.edilmilan.ge360

import it.edilmilan.ge360.core.common.ui.GeSheetBuilder
import android.content.Intent
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.clienti.ClientStore
import it.edilmilan.ge360.clienti.ClientsActivity
import it.edilmilan.ge360.preventivi.EstimateStore
import it.edilmilan.ge360.preventivi.EstimatesActivity
import it.edilmilan.ge360.core.common.Ge360Contracts
import it.edilmilan.ge360.core.common.ui.GeReadLoader
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.geSearchInput
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import it.edilmilan.ge360.core.common.ui.geSignatureText
import it.edilmilan.ge360.core.common.ui.geSearchChoice
import it.edilmilan.ge360.core.common.ui.dp

/** Explicit, local, read-only search. No databases are opened by the bootstrap shell. */
internal class UniversalSearchDialog(private val host: MainActivity, private val launch: (Intent) -> Unit) {
    private enum class Kind { JOBSITE, CLIENT, ESTIMATE }
    private data class Hit(val kind: Kind, val id: String, val label: String)
    private data class ResultRows(val hits: List<Hit>, val unavailable: List<String>)
    private val loader = GeReadLoader<ResultRows>()

    fun show() {
        val root = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(host.dp(16), host.dp(8), host.dp(16), host.dp(8))
        }
        val query = host.geSearchInput("Cerca modulo, cliente, cantiere, preventivo")
        val results = LinearLayout(host).apply { orientation = LinearLayout.VERTICAL }
        root.addView(query)
        val height = (host.resources.configuration.screenHeightDp / 2).coerceIn(160, 420)
        root.addView(ScrollView(host).apply { addView(results) }, LinearLayout.LayoutParams(-1, host.dp(height)))
        val dialog = GeSheetBuilder(host).setTitle("Cerca in GE360")
            .setView(root).setNegativeButton("Chiudi", null).create()
        fun open(target: Intent) {
            dialog.dismiss()
            launch(target)
        }
        fun heading(value: String) { results.addView(host.geSignatureText(value, GeType.BODY_SM)) }
        fun renderModules(value: String): Int {
            val matches = SmartNavigation.destinations.filter { UniversalSearchPolicy.matches(value, it.label, it.aliases) }
            if (matches.isNotEmpty()) heading("Strumenti")
            matches.forEach { entry ->
                results.addView(host.geSecondaryButton(entry.label) { open(SmartNavigation.intent(host, entry.route)) })
            }
            return matches.size
        }
        fun renderHits(rows: ResultRows) {
            for (kind in Kind.values()) {
                val group = rows.hits.filter { it.kind == kind }
                if (group.isEmpty()) continue
                heading(when (kind) { Kind.JOBSITE -> "Cantieri"; Kind.CLIENT -> "Clienti"; Kind.ESTIMATE -> "Preventivi" })
                group.forEach { hit ->
                    results.addView(host.geSecondaryButton(hit.label) {
                        when (hit.kind) {
                            Kind.JOBSITE -> host.geSearchChoice("Azioni · " + hit.label, SmartNavigation.jobsiteActions.map { it.label }) { i ->
                                open(SmartNavigation.jobsiteIntent(host, SmartNavigation.jobsiteActions[i].route, hit.id))
                            }
                            Kind.CLIENT -> open(Intent(host, ClientsActivity::class.java).putExtra(Ge360Contracts.EXTRA_CLIENT_ID, hit.id))
                            Kind.ESTIMATE -> open(Intent(host, EstimatesActivity::class.java).putExtra(EstimatesActivity.EXTRA_ESTIMATE_ID, hit.id))
                        }
                    })
                }
            }
            if (rows.unavailable.isNotEmpty()) heading("Archivi non leggibili: " + rows.unavailable.joinToString(", "))
        }
        fun refresh(value: String) {
            loader.cancel()
            results.removeAllViews()
            val count = renderModules(value)
            if (!UniversalSearchPolicy.shouldSearchRecords(value)) {
                heading("Digita almeno 2 caratteri per cercare negli archivi.")
                return
            }
            heading("Ricerca negli archivi…")
            val app = host.applicationContext
            loader.submit(220, work = {
                val rows = mutableListOf<Hit>()
                val unavailable = mutableListOf<String>()
                fun collect(label: String, work: () -> List<Hit>) {
                    runCatching(work).onSuccess { rows.addAll(it) }.onFailure { unavailable.add(label) }
                }
                collect("Cantieri") {
                    JobsiteStore(app).use { store -> store.list(value.trim()).filter { it.ge360Id.isNotBlank() }
                        .take(UniversalSearchPolicy.MAX_PER_GROUP).map { Hit(Kind.JOBSITE, it.ge360Id,
                            listOf(it.displayTitle(), it.code, it.status).filter(String::isNotBlank).joinToString(" · ")) } }
                }
                collect("Clienti") {
                    ClientStore(app).use { store -> store.search(value.trim()).filter { it.ge360Id.isNotBlank() }
                        .take(UniversalSearchPolicy.MAX_PER_GROUP).map { Hit(Kind.CLIENT, it.ge360Id,
                            listOf(it.fullName(), it.phone, it.address).filter(String::isNotBlank).joinToString(" · ")) } }
                }
                collect("Preventivi") {
                    EstimateStore(app).use { store -> store.searchHeaders(value.trim()).filter { it.ge360Id.isNotBlank() }
                        .map { Hit(Kind.ESTIMATE, it.ge360Id,
                            listOf(it.number, it.title, it.clientName, it.status).filter(String::isNotBlank).joinToString(" · ")) } }
                }
                ResultRows(rows, unavailable)
            }) { outcome ->
                if (!dialog.isShowing || host.isFinishing || host.isDestroyed) return@submit
                results.removeAllViews()
                renderModules(value)
                outcome.onSuccess { rows ->
                    renderHits(rows)
                    if (rows.hits.isEmpty() && count == 0 && rows.unavailable.isEmpty()) heading("Nessun risultato.")
                    if (rows.hits.isNotEmpty()) heading("Fino a 12 risultati per archivio. Affina la ricerca se necessario.")
                }.onFailure { heading("Ricerca non disponibile. Riprova.") }
            }
        }
        query.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = refresh(s.toString())
            override fun afterTextChanged(s: Editable?) = Unit
        })
        dialog.setOnDismissListener { loader.cancel() }
        dialog.show()
        refresh("")
    }
}
