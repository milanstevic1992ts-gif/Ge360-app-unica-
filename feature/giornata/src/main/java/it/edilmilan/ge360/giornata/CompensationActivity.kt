package it.edilmilan.ge360.giornata

import it.edilmilan.ge360.core.common.economy.MoneyInput
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.text.Editable
import android.text.TextWatcher
import android.content.Intent
import it.edilmilan.ge360.core.common.Ge360Contracts
import it.edilmilan.ge360.core.common.JobsiteContextPolicy
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.result.contract.ActivityResultContracts
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import it.edilmilan.ge360.core.common.ui.GeReadLoader
import it.edilmilan.ge360.core.common.economy.EconomicEngine
import it.edilmilan.ge360.core.common.economy.ExpenseControlPolicy
import it.edilmilan.ge360.scanner.DocumentStore
import it.edilmilan.ge360.scanner.ScannerDocument
import it.edilmilan.ge360.spese.FinanceStore
import it.edilmilan.ge360.spese.FinanceRecord
import it.edilmilan.ge360.spese.FinanceScope
import it.edilmilan.ge360.spese.FinanceType
import java.io.File
import com.google.android.material.button.MaterialButton
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.core.common.ui.buildScreenHeaderWithSubtitle
import it.edilmilan.ge360.core.common.ui.geScreen
import it.edilmilan.ge360.core.common.ui.gePrimaryButton
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import it.edilmilan.ge360.core.common.ui.geActionBar
import it.edilmilan.ge360.core.common.ui.geAdvancedSection
import it.edilmilan.ge360.core.common.ui.geSearchChoice
import it.edilmilan.ge360.core.common.ui.geChoiceButton
import it.edilmilan.ge360.core.common.ui.geInput
import it.edilmilan.ge360.core.common.ui.geFieldLabel
import it.edilmilan.ge360.core.common.ui.geSectionCard
import it.edilmilan.ge360.core.common.ui.GeSpace
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.GeSmartEntryPolicy
import it.edilmilan.ge360.core.common.ui.dp
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import java.util.UUID

/**
 * Simple offline-first front end for the new Compensi V1 ledger.
 * Historical payments remain in CollaboratorsActivity / ExternalCollaboratorsActivity.
 * No automatic FinanceRecord creation; payment status means "registered by the operator".
 */
class CompensationActivity : AppCompatActivity() {
    private lateinit var daily: DailyStore
    private lateinit var jobs: JobsiteStore
    private lateinit var ledger: CompensationStore
    private lateinit var finance: FinanceStore
    private lateinit var body: LinearLayout
    private var viewMode = "Personale"
    private var personFilter = ""
    private val requestedJobId by lazy { intent.getStringExtra(Ge360Contracts.EXTRA_JOBSITE_ID).orEmpty() }
    private var scopeToJob = false
    private val intelligenceLoader = GeReadLoader<WorkforceMonthlyReport.Report>()
    private var pendingInvoiceAccrualId: String? = null
    private var pendingProofPaymentId: String? = null
    private val proofPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val paymentId = pendingProofPaymentId
        pendingProofPaymentId = null
        if (uri == null || paymentId == null) return@registerForActivityResult
        runCatching {
            val payment = ledger.payments().singleOrNull { it.ge360Id == paymentId }
                ?: error("Pagamento da documentare non trovato")
            require(payment.kind == CompensationPaymentKind.PAYMENT) {
                "Seleziona un pagamento, non uno storno"
            }
            val documentId = UUID.randomUUID().toString()
            val target = File(filesDir, "scanner/compensi/payment_$documentId.pdf")
            require(target.parentFile?.mkdirs() == true || target.parentFile?.isDirectory == true)
            contentResolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "PDF non leggibile" }
                target.outputStream().use { output -> input.copyTo(output) }
            }
            DocumentStore(this).use { store ->
                store.save(ScannerDocument(
                    ge360Id = documentId,
                    type = "PROVA_PAGAMENTO_COLLABORATORE",
                    documentDate = payment.recordedAt.toString(),
                    category = "Compensi",
                    pdfPath = target.absolutePath
                ))
            }
            ledger.attachPaymentProof(paymentId, documentId)
        }.onSuccess {
            toast("Comprovante allegato. Il pagamento resta una registrazione dichiarata.")
            refresh()
        }.onFailure { toast(it.message ?: "Comprovante non collegato") }
    }
    private val invoicePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val accrualId = pendingInvoiceAccrualId
        pendingInvoiceAccrualId = null
        if (uri == null || accrualId == null) return@registerForActivityResult
        runCatching {
            require(ledger.accruals().any { it.ge360Id == accrualId }) { "Maturato non presente" }
            val documentId = UUID.randomUUID().toString()
            val target = File(filesDir, "scanner/compensi/$documentId.pdf")
            require(target.parentFile?.mkdirs() == true || target.parentFile?.isDirectory == true)
            contentResolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "PDF non leggibile" }
                target.outputStream().use { output -> input.copyTo(output) }
            }
            val saved = ScannerDocument(
                ge360Id = documentId,
                type = "FATTURA_COLLABORATORE",
                documentDate = LocalDate.now().toString(),
                category = "Compensi",
                pdfPath = target.absolutePath
            )
            DocumentStore(this).use { store -> store.save(saved) }
            ledger.attachInvoice(CompensationInvoiceLinkV1(
                ge360Id = UUID.randomUUID().toString(),
                accrualGe360Id = accrualId,
                scannerDocumentGe360Id = documentId
            ))
        }.onSuccess {
            toast("Fattura collegata al maturato: pagamento non registrato.")
            refresh()
        }.onFailure { toast(it.message ?: "Allegato non salvato") }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        daily = DailyStore(this)
        jobs = JobsiteStore(this)
        ledger = CompensationStore(this)
        finance = FinanceStore(this)
        if (requestedJobId.isNotBlank() && jobs.getByGe360Id(requestedJobId) == null) {
            toast("Cantiere non disponibile")
            finish()
            return
        }
        viewMode = savedInstanceState?.getString("workforce_view")?.takeIf { it in listOf("Personale", "Compensi") }
            ?: if (requestedJobId.isNotBlank()) "Compensi" else "Personale"
        personFilter = savedInstanceState?.getString("workforce_person") ?: intent.getStringExtra(EXTRA_PERSON_ID).orEmpty()
        scopeToJob = savedInstanceState?.getBoolean("workforce_site_scope") ?: requestedJobId.isNotBlank()
        pendingInvoiceAccrualId = savedInstanceState?.getString("pending_invoice_accrual_id")
        pendingProofPaymentId = savedInstanceState?.getString("pending_proof_payment_id")
        setContentView(screen())
        refresh()
    }

    override fun onResume() {
        super.onResume()
        if (::body.isInitialized) refresh()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("workforce_view", viewMode)
        outState.putString("workforce_person", personFilter)
        outState.putBoolean("workforce_site_scope", scopeToJob)
        outState.putString("pending_invoice_accrual_id", pendingInvoiceAccrualId)
        outState.putString("pending_proof_payment_id", pendingProofPaymentId)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        intelligenceLoader.cancel()
        ledger.close()
        finance.close()
        jobs.close()
        daily.close()
        super.onDestroy()
    }

    private fun screen(): View {
        val root = geScreen()
        root.addView(buildScreenHeaderWithSubtitle(
            context = this, title = "Personale e paghe",
            subtitle = if (requestedJobId.isBlank()) "Squadre · maturato · pagamenti"
                else jobs.getByGe360Id(requestedJobId)?.displayTitle() ?: "Cantiere non disponibile",
            onBack = { finish() }
        ))
        val scroll = ScrollView(this)
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(body)
        root.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        return root
    }

    private fun refresh() {
        body.removeAllViews()
        val agreements = ledger.agreements().associateBy { it.ge360Id }
        val personnel = daily.personnel(false).associateBy { it.ge360Id }
        val rows = ledger.accruals()
        val invoices = ledger.invoices().groupBy { it.accrualGe360Id }
        val payEvents = ledger.payments()
        val allocationRows = ledger.allocations().groupBy { it.accrualId }
        val historicalAllocations = ledger.allocationHistory().groupBy { it.accrualId }
        val allocationReversals = ledger.allocationReversals().associateBy { it.allocationId }
        val sitesById = jobs.list().associateBy { it.ge360Id }
        val movements = finance.all().associateBy { it.ge360Id }
        val guards = finance.compensationGuards()
        val usedFinance = payEvents.mapNotNull { it.financeRecordGe360Id?.takeIf(String::isNotBlank) }.toSet()
        val linkedPayments = payEvents.associateBy { it.ge360Id }
        val unresolvedGuards = guards.count { linkedPayments[it.paymentUuid]?.financeRecordGe360Id != it.financeUuid }
        val confirmed = rows.filter { it.status == CompensationAccrualStatus.CONFIRMED }
        body.addView(geChoiceButton("Vista: $viewMode ▾", "Scegli vista",
            options = { listOf("Personale", "Compensi") },
            selectedIndex = { if (viewMode == "Personale") 0 else 1 }) { index ->
            viewMode = if (index == 0) "Personale" else "Compensi"
            refresh()
        })
        val people = personnel.values.sortedBy { it.name.lowercase(Locale.ITALY) }
        val filterPeople = people.filter { viewMode == "Compensi" || it.active }
        val labels = listOf("Tutte le persone") + filterPeople.map { it.name + " · " + it.role }
        body.addView(geSecondaryButton("Persona: " + (personnel[personFilter]?.name
            ?: if (personFilter.isBlank()) "Tutte" else "Non disponibile")) {
            val current = if (personFilter.isBlank()) 0 else filterPeople.indexOfFirst { it.ge360Id == personFilter } + 1
            geSearchChoice("Filtra per persona", labels, current, fixedCount = 1) { index ->
                personFilter = if (index == 0) "" else filterPeople[index - 1].ge360Id
                refresh()
            }
        })
        if (unresolvedGuards > 0) body.addView(text("$unresolvedGuards collegamenti Spese riservati ma non completati: riprova il collegamento allo stesso pagamento.",13f,true))
        val outside = PieceworkPay.unregistered(payEvents).size
        if (outside > 0) body.addView(gePrimaryButton("Pagamenti non ancora in Spese: $outside · registra") {
            androidx.appcompat.app.AlertDialog.Builder(this).setTitle("Registrare in Spese?")
                .setMessage("Sono pagamenti già segnati qui ma mai arrivati nelle Spese. Quelli che somigliano a un'uscita già presente restano da controllare.")
                .setNegativeButton("Annulla", null).setPositiveButton("Registra") { _, _ ->
                    runCatching { PieceworkPay.registerMissing(applicationContext) }
                        .onSuccess { toast(PieceworkPay.recoveryMessage(it)) }
                        .onFailure { toast(it.message ?: "Registrazione non riuscita") }
                    refresh()
                }.show()
        })
        if (viewMode == "Personale") {
        if (requestedJobId.isNotBlank()) body.addView(text("Anagrafica generale. Le assegnazioni propongono il cantiere di partenza.", 13f, false))
        body.addView(gePrimaryButton("+ Registra persona") { registerPayPerson() })
        body.addView(geActionBar(
            geSecondaryButton("Calendario squadre") { showWorkforceWeek() },
            geSecondaryButton("Paghe settimanali") { reviewWeeklyPay() }
        ))
        body.addView(geSecondaryButton("Statistiche mensili") { showMonthlyIntelligence() })
        body.addView(geSecondaryButton("Collaboratori ed esterni") { startActivity(Intent(this, CollaboratorsActivity::class.java)) })
        body.addView(text("Ore, maturato e pagamenti sono registrazioni distinte.", 13f, false))
        val activePeople = people.filter { it.active && (personFilter.isBlank() || it.ge360Id == personFilter) }
        if (activePeople.isEmpty()) body.addView(text("Nessuna persona attiva per questo filtro.", 13f, false))
        activePeople.forEach { person ->
            val profile = PersonnelPayRules.current(agreements.values.toList(), person.ge360Id)
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(8))
                setBackgroundColor(Ge360Brand.Surface)
            }
            box.addView(text(person.name + " · " + person.role, 18f, true))
            box.addView(text(profile?.let { "${it.type.label} · ${money(it.rateCents)}" +
                when (it.type) {
                    PersonnelPayType.SQUARE_METRE -> "/m²"
                    PersonnelPayType.MONTHLY -> "/mese"
                    else -> ""
                } }
                ?: "Paga predefinita da impostare", 13f, false))
            val week = CompensationLedgerRulesV1.currentWeekStart()
            val actual = daily.sessionsForPersonnel(person, week, week.plusDays(6)).sumOf { it.durationMinutes() }
            val plans = daily.assignments(week, week.plusDays(6), personnelId = person.ge360Id)
            val scheduled = plans.sumOf { it.plannedMinutes }
            box.addView(text("Settimana · Ore registrate ${actual / 60}h ${actual % 60}m · Pianificate ${scheduled / 60}h ${scheduled % 60}m", 12f, false))
            val thisWeek = confirmed.filter { row -> agreements[row.agreementGe360Id]?.collaboratorGe360Id == person.ge360Id &&
                !row.periodStart.isAfter(week.plusDays(6)) && !row.periodEnd.isBefore(week) }
            val balances = thisWeek.map { ledger.balance(it) }
            box.addView(text("Maturato ${money(balances.sumOf { it.accruedCents })} · Registrato pagato ${money(balances.sumOf { it.paidCents })} · Residuo ${money(balances.sumOf { it.remainingCents })}", 13f, true))
            val details = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            if (plans.isNotEmpty()) details.addView(action("Vedi assegnazioni della settimana") {
                androidx.appcompat.app.AlertDialog.Builder(this).setTitle("Cantieri · ${person.name}")
                    .setMessage(plans.joinToString("\n") { "${it.workDate} · ${it.jobsiteTitle} · ${it.plannedMinutes / 60}h ${it.plannedMinutes % 60}m" })
                    .setPositiveButton("Chiudi", null).show()
            })
            box.addView(gePrimaryButton(when (profile?.type) {
                null -> "Imposta paga"
                PersonnelPayType.MONTHLY -> "Apri paga mensile"
                else -> "Registra maturato"
            }) {
                when {
                    profile == null -> editPayProfile(person)
                    // Monthly pay lives in one place only, or it would be counted twice.
                    profile.type == PersonnelPayType.MONTHLY ->
                        startActivity(Intent(this, CollaboratorsActivity::class.java).putExtra(EXTRA_PERSON_ID, person.ge360Id))
                    else -> accrueFromProfile(person, profile)
                }
            })
            if (profile != null) details.addView(action("Modifica paga predefinita") { editPayProfile(person) })
            box.addView(geSecondaryButton("Assegna a cantiere") { planPerson(person) })
            details.addView(geSecondaryButton("Apri compensi della persona") {
                personFilter = person.ge360Id
                viewMode = "Compensi"
                refresh()
            })
            geAdvancedSection(box, details, false, "Altre azioni")
            body.addView(geSectionCard { it.addView(box) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        }
        return
        }
        if (requestedJobId.isNotBlank()) body.addView(geSecondaryButton(
            if (scopeToJob) "Cantiere corrente · mostra tutti i compensi" else "Tutti i cantieri · limita a questo cantiere") {
            scopeToJob = !scopeToJob
            refresh()
        })
        val visibleRows = rows.filter { row ->
            val agreement = agreements[row.agreementGe360Id]
            WorkforceExperiencePolicy.matches(personFilter, agreement?.collaboratorGe360Id,
                if (scopeToJob) requestedJobId else "", agreement?.jobsiteGe360Id,
                allocationRows[row.ge360Id].orEmpty().map { it.jobsiteId })
        }
        val remaining = visibleRows.filter { it.status == CompensationAccrualStatus.CONFIRMED }
            .fold(0L) { total, row -> Math.addExact(total, ledger.balance(row).remainingCents) }
        body.addView(text("Registro compensi", 21f, true))
        body.addView(text(
            "${visibleRows.size} maturati visibili · Residuo complessivo delle prestazioni ${money(remaining)}",
            13f, false
        ))
        body.addView(text(
            "Le ore e i pagamenti storici restano negli archivi precedenti. " +
                "Ogni pagamento registrato qui diventa anche un'uscita in Spese. Non viene eseguito nessun bonifico.",
            12f, false
        ))
        if (scopeToJob && requestedJobId.isNotBlank()) body.addView(text(
            "Sono mostrati i compensi collegati al cantiere, anche tramite ripartizione. Importi e residui sono dell'intera prestazione, non della sola quota cantiere.", 13f, false))
        body.addView(gePrimaryButton("+ Compenso manuale / extra") { newCompensation() })
        if (scopeToJob || personFilter.isNotBlank()) body.addView(text("Il compenso manuale consente di scegliere persona e cantiere: verifica il collegamento prima di salvare.", 12f, false))
        if (visibleRows.isEmpty()) {
            body.addView(text("Nessun compenso per questo filtro. Puoi cambiare vista o filtro.", 13f, false))
        }
        visibleRows.forEach { row ->
            val agreement = agreements[row.agreementGe360Id]
            val person = personnel[agreement?.collaboratorGe360Id]?.name ?: "Collaboratore non disponibile"
            val label = WorkforceExperiencePolicy.compensationLabel(agreement?.mode, agreement?.description.orEmpty())
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(14), dp(14), dp(14))
                setBackgroundColor(Ge360Brand.Surface)
            }
            card.addView(text("$person · $label", 17f, true))
            card.addView(text("${row.periodStart} · ${row.description.ifBlank { "Prestazione" }}", 12f, false))
            card.addView(text("Maturato: ${money(row.amountCents)}", 14f, true))
            val details = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            if (row.status == CompensationAccrualStatus.CONFIRMED) {
                val balance = ledger.balance(row)
                card.addView(text("Pagato registrato: ${money(balance.paidCents)} · Residuo: ${money(balance.remainingCents)}", 14f, true))
                if (balance.remainingCents > 0L) card.addView(gePrimaryButton("Registra pagamento") { recordPayment(row) })
            } else card.addView(text("Stato: " + if (row.status == CompensationAccrualStatus.VOIDED) "annullato" else "bozza", 12f, false))
            val allocated = allocationRows[row.ge360Id].orEmpty()
            val residualAllocation = ExpenseControlPolicy
                .remainingAllocation(row.amountCents, allocated.map { it.cents })
            historicalAllocations[row.ge360Id].orEmpty().forEach { part ->
                val reversal = allocationReversals[part.uuid]
                details.addView(text("Ripartizione · ${sitesById[part.jobsiteId]?.displayTitle() ?: "Cantiere non disponibile"} · ${money(part.cents)}" +
                    if (reversal != null) " · STORNATA: ${reversal.reason}" else " · ${part.reason}",12f,false))
                if (reversal == null) details.addView(action("STORNA RIPARTIZIONE") {
                    val why = edit("Motivo dello storno")
                    val dialog = androidx.appcompat.app.AlertDialog.Builder(this).setTitle("Storna ripartizione")
                        .setMessage("La quota originale resta nello storico. Nessun movimento di cassa viene modificato.")
                        .setView(why).setNegativeButton("Annulla",null).setPositiveButton("Storna",null).create()
                    dialog.setOnShowListener {
                        dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                            runCatching { ledger.reverseAllocation(part.uuid,why.text.toString()) }
                                .onSuccess { dialog.dismiss(); refresh() }.onFailure { toast(it.message ?: "Storno non riuscito") }
                        }
                    }
                    dialog.show()
                })
            }
            if (row.status == CompensationAccrualStatus.CONFIRMED) {
                details.addView(text("Non ripartito esplicitamente: ${money(residualAllocation)}",12f,false))
                if (residualAllocation > 0) details.addView(action("RIPARTISCI COSTO") {
                    allocateCost(row, agreement?.jobsiteGe360Id, residualAllocation)
                })
            }
            val attached = invoices[row.ge360Id].orEmpty()
            details.addView(text(
                if (attached.isEmpty()) "Nessuna fattura allegata" else "${attached.size} fatture collegate",
                12f, false
            ))
            details.addView(action("ALLEGA FATTURA PDF") {
                pendingInvoiceAccrualId = row.ge360Id
                invoicePicker.launch(arrayOf("application/pdf"))
            })
            if (row.status == CompensationAccrualStatus.CONFIRMED) {
                val balance = ledger.balance(row)
                if (balance.fullyPaid) {
                    details.addView(text("Interamente registrato come pagato", 12f, true))
                }
                val entries = payEvents.filter { it.accrualGe360Id == row.ge360Id }
                val reversedIds = entries.filter { it.kind == CompensationPaymentKind.REVERSAL }
                    .mapNotNull { it.reversesPaymentGe360Id }.toSet()
                entries.filter { it.kind == CompensationPaymentKind.PAYMENT }.forEach { payment ->
                    val linkedId = payment.financeRecordGe360Id
                    details.addView(text(
                        "Pagamento ${payment.recordedAt} · ${money(payment.amountCents)}",
                        12f, true
                    ))
                    if (payment.proofDocumentGe360Id.isNullOrBlank()) {
                        details.addView(action("ALLEGA COMPROVANTE PDF") {
                            pendingProofPaymentId = payment.ge360Id
                            proofPicker.launch(arrayOf("application/pdf"))
                        })
                    } else {
                        details.addView(text("Comprovante PDF registrato · ID ${payment.proofDocumentGe360Id.takeLast(8)}", 12f, false))
                    }
                    if (payment.ge360Id in reversedIds) {
                        details.addView(text("Stornato nel registro Compensi", 12f, false))
                    } else if (!linkedId.isNullOrBlank()) {
                        val verified = CompensationFinanceReconciliation.linkedFinanceValid(
                            payment, movements[linkedId], agreement?.jobsiteGe360Id
                        )
                        details.addView(text(
                            if (verified) "Collegato a Spese · UUID ${linkedId.takeLast(12)}"
                            else "ATTENZIONE: movimento Spese assente o difforme; riconciliazione da verificare",
                            12f, verified
                        ))
                        if (PieceworkPay.paymentOf(linkedId) == payment.ge360Id) details.addView(action("ANNULLA PAGAMENTO") {
                            androidx.appcompat.app.AlertDialog.Builder(this).setTitle("Annullare il pagamento?")
                                .setMessage("${money(payment.amountCents)} del ${payment.recordedAt}: viene tolto dalle Spese e torna da pagare. Lo storico resta in archivio.")
                                .setNegativeButton("Indietro", null).setPositiveButton("Annulla pagamento") { _, _ ->
                                    runCatching { PieceworkPay.cancel(applicationContext, payment.ge360Id) }
                                        .onSuccess { refresh() }.onFailure { toast(it.message ?: "Pagamento non annullato") }
                                }.show()
                        })
                        if (verified && guards.none { it.financeUuid == linkedId && it.paymentUuid == payment.ge360Id }) {
                            details.addView(action("VERIFICA E PROTEGGI COLLEGAMENTO") {
                                runCatching {
                                    val current = finance.getByGe360Id(linkedId) ?: error("Spesa non disponibile")
                                    ledger.linkFinanceRecord(payment.ge360Id,current)
                                }.onSuccess { refresh() }.onFailure { toast(it.message ?: "Protezione non salvata") }
                            })
                        }
                    } else {
                        details.addView(text("Non collegato a Spese", 12f, false))
                        val candidates = CompensationFinanceReconciliation.matching(
                            payment, agreement?.jobsiteGe360Id, movements.values.toList(), usedFinance
                        )
                        if (candidates.isNotEmpty()) {
                            details.addView(action("COLLEGA A SPESA ESISTENTE") {
                                chooseExistingFinance(payment, agreement?.jobsiteGe360Id, candidates)
                            })
                        }
                        details.addView(action("REGISTRA ANCHE IN SPESE") {
                            confirmNewFinanceExpense(payment, agreement?.jobsiteGe360Id)
                        })
                        details.addView(action("STORNA QUESTA REGISTRAZIONE") {
                            confirmReversal(payment)
                        })
                    }
                }
            }
            geAdvancedSection(card, details, false, "Ripartizioni, documenti e pagamenti")
            val box = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) }
            body.addView(geSectionCard { it.addView(card) }, box)
        }
    }

    private fun showMonthlyIntelligence(initial: YearMonth = YearMonth.now(java.time.ZoneId.of("Europe/Rome"))) {
        val form = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12),dp(6),dp(12),dp(12)) }
        val dialog = androidx.appcompat.app.AlertDialog.Builder(this).setTitle("Statistiche mensili")
            .setView(ScrollView(this).apply { addView(form) }).setNegativeButton("Chiudi", null).create()
        dialog.setOnDismissListener { intelligenceLoader.cancel() }
        var month = initial
        var showPeople = true
        var snapshot: WorkforceMonthlyReport.Report? = null
        val context = applicationContext
        fun minutes(value: Long) = "${value / 60}h ${value % 60}m"
        fun render() {
            form.removeAllViews()
            form.addView(text(month.atDay(1).format(java.time.format.DateTimeFormatter.ofPattern("MMMM yyyy",Locale.ITALY)),20f,true))
            form.addView(action("← Mese precedente") { month = month.minusMonths(1); snapshot = null; dialog.dismiss(); showMonthlyIntelligence(month) })
            if (month < YearMonth.now(java.time.ZoneId.of("Europe/Rome"))) form.addView(action("Mese successivo →") {
                month = month.plusMonths(1); snapshot = null; dialog.dismiss(); showMonthlyIntelligence(month)
            })
            val report = snapshot
            if (report == null) {
                form.addView(text("Caricamento statistiche…",14f,false))
                return
            }
            form.addView(text("Compensi maturati · ${money(report.totalAccruedCents)}",18f,true))
            form.addView(text("Pagamenti registrati per questi maturati (saldo attuale) · ${money(report.totalPaidOnAccrualsCents)}",13f,false))
            form.addView(text("Residuo · ${money(report.totalAccruedCents - report.totalPaidOnAccrualsCents)}",14f,true))
            form.addView(text("Maturati non attribuiti · ${money(report.unallocatedCents)}",13f,false))
            form.addView(text("Cassa aziendale del mese · Entrate ${money(report.monthlyIncomeCents)} · Uscite ${money(report.monthlyExpenseCents)}",13f,true))
            form.addView(text("Saldo di cassa · ${money(Math.subtractExact(report.monthlyIncomeCents,report.monthlyExpenseCents))} (non utile netto)",14f,true))
            form.addView(text("I compensi seguono la fine del periodo (la settimana intera nel mese della domenica). La cassa segue la data dei movimenti. I valori non si sommano alle stime orarie.",12f,false))
            if (report.unassignedSessions > 0 || report.invalidQuantityRecords > 0 || report.multiSiteQuantityRecords > 0) {
                form.addView(text("Verifiche: ${report.unassignedSessions} sessioni senza operatore riconosciuto; ${report.invalidQuantityRecords} quantità non verificabili; ${report.multiSiteQuantityRecords} quantità non ripartibili per cantiere.",13f,true))
            }
            form.addView(action(if (showPeople) "VEDI CANTIERI" else "VEDI PERSONALE") { showPeople = !showPeople; render() })
            form.addView(text(if (showPeople) "PERSONALE" else "CANTIERI",19f,true))
            val rows = if (showPeople) report.people else report.sites
            if (rows.isEmpty()) form.addView(text("Nessuna registrazione nel periodo",13f,false))
            rows.forEach { row ->
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL; setPadding(dp(12),dp(8),dp(12),dp(8)); setBackgroundColor(Ge360Brand.Surface)
                }
                card.addView(text(row.label,17f,true))
                card.addView(text("Ore chiuse ${minutes(row.closedMinutes)} · Pianificate ${minutes(row.plannedMinutes)}",13f,false))
                if (row.openSessions > 0 || row.overlappingSessions > 0 || row.unratedMinutes > 0) {
                    card.addView(text("Da verificare: ${row.openSessions} sessioni aperte, ${row.overlappingSessions} sovrapposizioni, ${minutes(row.unratedMinutes)} senza tariffa.",12f,true))
                }
                card.addView(text("Costo maturato · ${money(row.accruedCents)}",15f,true))
                if (showPeople) {
                    card.addView(text("Pagato registrato ${money(row.paidOnAccrualsCents)} · Residuo ${money(row.remainingCents)}",13f,false))
                } else {
                    card.addView(text("Entrate ${money(row.incomeCents)} · Uscite ${money(row.expenseCents)}",13f,false))
                    card.addView(text("Saldo cassa ${money(row.cashBalanceCents)}",14f,true))
                }
                card.addView(text("Stima oraria storica (alternativa, non aggiuntiva) · ${money(row.hourlyEstimateCents)}",12f,false))
                val perHour = WorkforceMonthlyReport.indicativeCostPerHour(row)
                if (perHour != null) card.addView(text("Maturato / ore chiuse del mese · ${money(perHour)}/h (indicativo, non tariffa)",12f,false))
                card.addView(text(if (row.measuredAccruals > 0)
                    "m² dichiarati nei nuovi maturati: ${row.documentedSquareMetres.stripTrailingZeros().toPlainString()} · ${row.measuredAccruals} registrazioni"
                    else "Metri quadrati documentati: non disponibili",13f,false))
                form.addView(card,LinearLayout.LayoutParams(-1,-2).apply { topMargin = dp(8) })
            }
            form.addView(text("Le quantità si riferiscono a lavorazioni anche diverse: non sono un indice comparabile di produttività. Per l'utile servono ricavi di competenza, materiali, costi indiretti e riconciliazione ore/compensi.",12f,false))
        }
        render()
        dialog.show()
        val requested = month
        intelligenceLoader.submit(work = {
            val start = requested.atDay(1); val end = requested.atEndOfMonth()
            DailyStore(context).use { attendance ->
                JobsiteStore(context).use { jobStore ->
                    CompensationStore(context).use { comp ->
                        FinanceStore(context).use { cash ->
                            WorkforceMonthlyReport.calculate(requested,attendance.personnel(false),
                                jobStore.list().associate { it.ge360Id to it.displayTitle() },
                                attendance.sessionsBetween(start,end),attendance.assignments(start,end),
                                comp.agreements(),comp.accruals(),comp.payments(),
                                comp.allocations().map { CompensationJobsiteAllocationV1(it.uuid,it.accrualId,it.jobsiteId,it.cents) },
                                cash.businessBetween(start,end))
                        }
                    }
                }
            }
        }) { result ->
            if (!isFinishing && !isDestroyed && dialog.isShowing) result.onSuccess {
                snapshot = it; render()
            }.onFailure {
                form.addView(text("Statistiche non disponibili: ${it.message ?: "controlla gli archivi"}",14f,true))
                form.addView(action("RIPROVA") { dialog.dismiss(); showMonthlyIntelligence(requested) })
            }
        }
    }

    private fun showWorkforceWeek(week: LocalDate = CompensationLedgerRulesV1.currentWeekStart()) {
        val monday = CompensationLedgerRulesV1.isoWeekStart(week)
        val end = monday.plusDays(6)
        val people = daily.personnel(activeOnly = true).sortedBy { it.name.lowercase(Locale.ITALY) }
        val assignments = daily.assignments(monday, end)
        val form = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(6), dp(12), dp(12)) }
        val dialog = androidx.appcompat.app.AlertDialog.Builder(this).setTitle("Squadre · $monday – $end")
            .setView(ScrollView(this).apply { addView(form) }).setNegativeButton("Chiudi", null).create()
        form.addView(action("← Settimana precedente") { dialog.dismiss(); showWorkforceWeek(monday.minusWeeks(1)) })
        form.addView(action("Settimana successiva →") { dialog.dismiss(); showWorkforceWeek(monday.plusWeeks(1)) })
        form.addView(text("Presenze pianificate, non ore effettive. Nessun costo o pagamento viene creato.", 13f, false))
        for (i in 0..6) {
            val day = monday.plusDays(i.toLong())
            val label = day.format(java.time.format.DateTimeFormatter.ofPattern("EEEE dd/MM", Locale.ITALY))
            form.addView(text(label, 17f, true))
            val rows = assignments.filter { it.workDate == day.toString() }
            if (rows.isEmpty()) form.addView(text("Nessuna assegnazione", 13f, false))
            rows.forEach { row ->
                form.addView(action("${row.personnelName} · ${row.jobsiteTitle} · ${row.plannedMinutes / 60}h ${row.plannedMinutes % 60}m") {
                    androidx.appcompat.app.AlertDialog.Builder(this).setTitle("Assegnazione pianificata")
                        .setMessage("${row.personnelName}\n${row.jobsiteTitle}\n${row.workDate}\nL'annullamento non modifica ore effettive o pagamenti.")
                        .setNegativeButton("Chiudi", null).setPositiveButton("Annulla assegnazione") { _, _ ->
                            runCatching {
                                val current = daily.assignments(day, day, personnelId = row.personnelId, jobsiteId = row.jobsiteId)
                                    .singleOrNull { it.ge360Id == row.ge360Id }
                                require(current != null && current.updatedAt == row.updatedAt) { "Assegnazione cambiata: riapri la settimana" }
                                daily.setAssignmentStatus(current.id, PersonnelAssignment.STATUS_CANCELLED)
                            }.onSuccess { dialog.dismiss(); refresh(); showWorkforceWeek(monday) }
                                .onFailure { toast(it.message ?: "Assegnazione non annullata") }
                        }.show()
                })
            }
            form.addView(action("+ Assegna operatore") {
                if (people.isEmpty()) { toast("Registra prima una persona"); return@action }
                androidx.appcompat.app.AlertDialog.Builder(this).setTitle("Scegli operatore · $label")
                    .setItems(people.map { it.name }.toTypedArray()) { _, index ->
                        dialog.dismiss(); planPerson(people[index], day) { showWorkforceWeek(monday) }
                    }.setNegativeButton("Annulla", null).show()
            })
        }
        dialog.show()
    }

    private fun reviewWeeklyPay(week: LocalDate = CompensationLedgerRulesV1.currentWeekStart()) {
        val monday = CompensationLedgerRulesV1.isoWeekStart(week)
        val today = LocalDate.now(java.time.ZoneId.of("Europe/Rome"))
        if (!SmartWorkforce.isReviewableWeek(monday, today)) { toast("Settimana non disponibile per la proposta"); return }
        val end = monday.plusDays(6)
        val agreements = ledger.agreements()
        val accrued = ledger.accruals()
        val people = daily.personnel(activeOnly = true).sortedBy { it.name.lowercase(Locale.ITALY) }
        val form = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(6), dp(12), dp(12)) }
        val dialog = androidx.appcompat.app.AlertDialog.Builder(this).setTitle("Paghe settimanali · $monday – $end")
            .setView(ScrollView(this).apply { addView(form) }).setNegativeButton("Chiudi", null).create()
        form.addView(action("← Settimana precedente") { dialog.dismiss(); reviewWeeklyPay(monday.minusWeeks(1)) })
        if (monday.plusWeeks(1) <= today) form.addView(action("Settimana successiva →") { dialog.dismiss(); reviewWeeklyPay(monday.plusWeeks(1)) })
        form.addView(text(if (end.isAfter(today)) "Settimana in corso: importi indicativi, conferma solo quanto effettivamente maturato."
            else "Proposte da verificare. Nessuna paga o uscita viene creata automaticamente.", 13f, false))
        form.addView(text("Le proposte usano la paga predefinita attuale: per settimane passate verifica eventuali variazioni del compenso.", 13f, false))
        var eligible = 0
        people.forEach { person ->
            val profile = PersonnelPayRules.current(agreements, person.ge360Id)
            if (profile?.type == PersonnelPayType.WEEKLY) {
                eligible++
                val exists = PersonnelPayRules.weeklyExists(person.ge360Id, monday, agreements, accrued)
                val legacy = finance.getByGe360Id("weekly-pay:${person.ge360Id}:$monday") != null
                form.addView(text("${person.name} · ${money(profile.rateCents)}", 17f, true))
                when {
                    exists -> form.addView(text("Già presente nel registro Compensi", 13f, false))
                    legacy -> form.addView(text("Pagamento storico già presente in Spese", 13f, false))
                    else -> form.addView(action("Verifica proposta") {
                        dialog.dismiss(); accrueFromProfile(person, profile, monday)
                    })
                }
            }
        }
        if (eligible == 0) form.addView(text("Nessun profilo a paga settimanale configurato", 13f, false))
        dialog.show()
    }

    private fun weeklyTimeEntries(person: PersonnelRecord, accrual: CompensationAccrualV1): List<SmartWorkforce.TimeEntry> =
        daily.sessionsForPersonnel(person, accrual.periodStart, accrual.periodEnd).map {
            SmartWorkforce.TimeEntry(it.jobsiteId, if (it.isRunning()) 0L else it.durationMinutes(), !it.isRunning())
        }

    private fun registerPayPerson() {
        val name = edit("Nome e cognome")
        val role = edit("Ruolo").apply { setText("Dipendente") }
        val form = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(name); addView(role) }
        val dialog = androidx.appcompat.app.AlertDialog.Builder(this).setTitle("Registra personale")
            .setView(form).setNegativeButton("Annulla", null).setPositiveButton("Continua", null).create()
        dialog.setOnShowListener {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                runCatching {
                    val n = name.text.toString().trim()
                    require(n.isNotBlank()) { "Inserisci il nome" }
                    require(daily.personnelByName(n) == null) { "Persona già registrata: apri la scheda esistente" }
                    PersonnelRecord(name = n, role = role.text.toString().trim().ifBlank { "Dipendente" }).also { daily.savePersonnel(it) }
                }.onSuccess { person -> dialog.dismiss(); refresh(); editPayProfile(person) }
                    .onFailure { toast(it.message ?: "Persona non registrata") }
            }
        }
        dialog.show()
    }

    private fun editPayProfile(person: PersonnelRecord) {
        val previous = PersonnelPayRules.current(ledger.agreements(), person.ge360Id)
        val types = PersonnelPayType.values().toList()
        val mode = Spinner(this).apply {
            adapter = ArrayAdapter(this@CompensationActivity, android.R.layout.simple_spinner_dropdown_item, types.map { it.label })
            setSelection(types.indexOf(previous?.type ?: PersonnelPayType.WEEKLY))
        }
        val rate = edit("Importo € / tariffa €/m²", true).apply {
            previous?.let { setText(BigDecimal.valueOf(it.rateCents, 2).toPlainString()) }
        }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(text("Tipo di paga", 13f, true)); addView(mode)
            addView(text("Importo a settimana, importo al mese, tariffa al m² o importo a corpo", 13f, false)); addView(rate)
        }
        val dialog = androidx.appcompat.app.AlertDialog.Builder(this).setTitle("Paga di ${person.name}")
            .setMessage("Valore gestionale predefinito per le prossime registrazioni. Non crea un debito, un pagamento o una busta paga. I compensi storici restano invariati.")
            .setView(form).setNegativeButton("Annulla", null).setPositiveButton("Salva", null).create()
        dialog.setOnShowListener {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                runCatching {
                    require(daily.getPersonnel(person.ge360Id)?.active == true) { "Persona non più attiva" }
                    val current = PersonnelPayRules.current(ledger.agreements(), person.ge360Id)
                    require(current == previous) { "Profilo aggiornato: riapri la scheda" }
                    val next = PersonnelPayDefault(person.ge360Id, types[mode.selectedItemPosition],
                        parseMoney(rate.text.toString()), maxOf(System.currentTimeMillis(), (current?.revision ?: 0L) + 1))
                    ledger.savePayDefault(previous, next)
                }.onSuccess { dialog.dismiss(); refresh(); toast("Paga predefinita salvata") }
                    .onFailure { toast(it.message ?: "Paga non salvata") }
            }
        }
        dialog.show()
    }

    private fun accrueFromProfile(person: PersonnelRecord, profile: PersonnelPayDefault, initialDate: LocalDate = LocalDate.now()) {
        val form = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(6), dp(12), dp(6)) }
        val rate = edit("Importo / tariffa €", true).apply { setText(BigDecimal.valueOf(profile.rateCents, 2).toPlainString()) }
        val date = edit("Data AAAA-MM-GG").apply { setText(initialDate.toString()) }
        val quantity = edit("m² effettivamente eseguiti", true)
        val description = edit("Descrizione prestazione / nota")
        form.addView(text(profile.type.label, 16f, true)); form.addView(rate)
        if (profile.type == PersonnelPayType.SQUARE_METRE) form.addView(quantity)
        val preview = text("", 18f, true)
        form.addView(preview)
        fun updatePreview() {
            val amount = runCatching {
                val cents = parseMoney(rate.text.toString())
                val qty = if (profile.type == PersonnelPayType.SQUARE_METRE)
                    requireNotNull(SquareMetres.parse(quantity.text.toString())) { "Scrivi i m², per esempio 42,5" } else null
                PersonnelPayRules.amount(profile.type, cents, qty)
            }.getOrNull()
            preview.text = if (amount == null) "Maturato: completa i dati" else "Maturato proposto: " + money(amount)
        }
        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = updatePreview()
            override fun afterTextChanged(s: Editable?) = Unit
        }
        rate.addTextChangedListener(watcher)
        quantity.addTextChangedListener(watcher)
        updatePreview()
        form.addView(geFieldLabel("Data prestazione")); form.addView(date)
        form.addView(description)
        val dialog = androidx.appcompat.app.AlertDialog.Builder(this).setTitle("Maturato · ${person.name}")
            .setMessage("Verifica l'importo maturato. Puoi cambiare il prezzo per questa registrazione senza cambiare la paga predefinita.")
            .setView(ScrollView(this).apply { addView(form) }).setNegativeButton("Annulla", null).setPositiveButton("Scegli cantieri", null).create()
        dialog.setOnShowListener {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                runCatching {
                    val cents = parseMoney(rate.text.toString())
                    val qty = if (profile.type == PersonnelPayType.SQUARE_METRE)
                        requireNotNull(SquareMetres.parse(quantity.text.toString())) { "Scrivi i m², per esempio 42,5" } else null
                    val amount = PersonnelPayRules.amount(profile.type, cents, qty)
                    val day = LocalDate.parse(date.text.toString().trim())
                    val start = if (profile.type == PersonnelPayType.WEEKLY) CompensationLedgerRulesV1.isoWeekStart(day) else day
                    val end = if (profile.type == PersonnelPayType.WEEKLY) start.plusDays(6) else start
                    if (profile.type == PersonnelPayType.WEEKLY) require(!start.isAfter(LocalDate.now(java.time.ZoneId.of("Europe/Rome")))) {
                        "Settimana futura: nessun maturato"
                    }
                    val note = description.text.toString().trim()
                    require(profile.type == PersonnelPayType.WEEKLY || note.isNotBlank()) { "Descrivi la prestazione a cottimo / a corpo" }
                    val label = when (profile.type) {
                        PersonnelPayType.WEEKLY -> "Fisso settimanale"
                        PersonnelPayType.SQUARE_METRE -> "${qty!!.stripTrailingZeros().toPlainString()} m² × ${money(cents)}/m²"
                        PersonnelPayType.BODY -> "A corpo"
                        PersonnelPayType.MONTHLY -> error("La paga mensile si registra da Collaboratori")
                    } + if (note.isBlank()) "" else " · $note"
                    val agreementDescription = if (profile.type == PersonnelPayType.SQUARE_METRE)
                        WorkforceMonthlyReport.quantityDescription(requireNotNull(qty), cents, label) else label
                    val agreement = CompensationAgreementV1(UUID.randomUUID().toString(), person.ge360Id,
                        profile.type.mode, amount, agreementDescription)
                    val accrual = CompensationAccrualV1(UUID.randomUUID().toString(), agreement.ge360Id, amount,
                        CompensationAccrualStatus.CONFIRMED, start, end, label)
                    agreement to accrual
                }.onSuccess { (agreement, accrual) ->
                    dialog.dismiss(); selectCostSites(person, profile, agreement, accrual)
                }.onFailure { toast(it.message ?: "Dati non validi") }
            }
        }
        dialog.show()
    }

    private fun selectCostSites(person: PersonnelRecord, profile: PersonnelPayDefault,
                                agreement: CompensationAgreementV1, accrual: CompensationAccrualV1) {
        val sites = jobs.list().filter { it.ge360Id.isNotBlank() }
        val weekly = profile.type == PersonnelPayType.WEEKLY
        val entries = if (weekly) weeklyTimeEntries(person, accrual) else emptyList()
        val workedIds = entries.filter { it.closed && it.minutes > 0 }.map { it.siteId }.distinct()
        val candidate = SmartWorkforce.split(accrual.amountCents, entries, workedIds)
        val autoSelect = weekly && candidate.usable && workedIds.all { id -> sites.any { it.ge360Id == id } }
        val chosen = BooleanArray(sites.size) { i ->
            if (autoSelect) sites[i].ge360Id in workedIds
            else !weekly && requestedJobId.isNotBlank() && sites[i].ge360Id == requestedJobId
        }
        val labels = sites.map { site ->
            val minutes = entries.filter { it.siteId == site.ge360Id && it.closed }.sumOf { it.minutes }
            site.displayTitle() + if (weekly && minutes > 0) " · ${minutes / 60}h ${minutes % 60}m effettivi" else ""
        }
        val builder = androidx.appcompat.app.AlertDialog.Builder(this).setTitle("Attribuisci ${money(accrual.amountCents)}")
            .setMultiChoiceItems(labels.toTypedArray(), chosen) { _, i, checked -> chosen[i] = checked }
            .setNegativeButton("Annulla", null)
            .setNeutralButton("Senza cantiere") { _, _ -> confirmProfileAccrual(person, profile, agreement, accrual, emptyList(), emptyList()) }
            .setPositiveButton("Ripartisci", null)
        val dialog = builder.create()
        dialog.setOnShowListener {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val selected = sites.filterIndexed { i, _ -> chosen[i] }
                if (selected.isEmpty()) { toast("Scegli almeno un cantiere oppure Senza cantiere"); return@setOnClickListener }
                val proposal = if (weekly) SmartWorkforce.split(accrual.amountCents, weeklyTimeEntries(person, accrual),
                    selected.map { it.ge360Id }) else SmartWorkforce.Result(emptyList(), "Compenso a prestazione")
                runCatching {
                    if (proposal.usable) proposal.shares.map { it.cents }
                    else PersonnelPayRules.equalSplit(accrual.amountCents, selected.map { it.ge360Id })
                }.onSuccess { split ->
                        dialog.dismiss()
                        val fields = selected.mapIndexed { i, site ->
                            site to edit("Quota €", true).apply { setText(BigDecimal.valueOf(split[i], 2).toPlainString()) }
                        }
                        val form = LinearLayout(this).apply {
                            orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(6), dp(12), dp(6))
                            fields.forEach { (site, field) -> addView(text(site.displayTitle(), 14f, true)); addView(field) }
                        }
                        val basis = if (proposal.usable) "Proposta in proporzione alle ore effettive chiuse del periodo."
                            else "${proposal.reason ?: "Dati non sufficienti"}. Proposta manuale in parti uguali: verifica e modifica le quote."
                        val review = androidx.appcompat.app.AlertDialog.Builder(this).setTitle("Ripartisci il costo")
                            .setMessage("$basis Il totale delle quote deve essere ${money(accrual.amountCents)}.")
                            .setView(ScrollView(this).apply { addView(form) }).setNegativeButton("Annulla", null).setPositiveButton("Verifica", null).create()
                        review.setOnShowListener {
                            review.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                                runCatching {
                                    val amounts = fields.map { parseMoney(it.second.text.toString()) }
                                    require(ExpenseControlPolicy.remainingAllocation(accrual.amountCents, amounts) == 0L) {
                                        "Le quote devono coprire esattamente il maturato"
                                    }
                                    amounts
                                }.onSuccess { amounts ->
                                    review.dismiss()
                                    confirmProfileAccrual(person, profile, agreement, accrual,
                                        selected.map { it.ge360Id }, amounts)
                                }.onFailure { toast(it.message ?: "Quote non valide") }
                            }
                        }
                        review.show()
                    }.onFailure { toast(it.message ?: "Ripartizione non valida") }
            }
        }
        dialog.show()
    }

    private fun confirmProfileAccrual(person: PersonnelRecord, profile: PersonnelPayDefault,
                                      agreement: CompensationAgreementV1, accrual: CompensationAccrualV1,
                                      sites: List<String>, amounts: List<Long>) {
        val summary = buildString {
            append("${person.name} · ${accrual.description}\n${accrual.periodStart} – ${accrual.periodEnd}\nMaturato: ${money(accrual.amountCents)}")
            if (sites.isEmpty()) append("\nCosto non attribuito a un cantiere")
            else sites.forEachIndexed { index, id ->
                append("\n${jobs.getByGe360Id(id)?.displayTitle() ?: "Cantiere non disponibile"}: ${money(amounts[index])}")
            }
            append("\n\nNon viene registrato alcun pagamento o uscita in Spese. Non sommare questo costo alla stima oraria della stessa prestazione.")
        }
        androidx.appcompat.app.AlertDialog.Builder(this).setTitle("Conferma costo maturato").setMessage(summary)
            .setNegativeButton("Annulla", null).setPositiveButton("Registra") { _, _ ->
                runCatching {
                    require(daily.getPersonnel(person.ge360Id)?.active == true)
                    require(PersonnelPayRules.current(ledger.agreements(), person.ge360Id) == profile) { "Paga cambiata: riapri la scheda" }
                    require(sites.all { jobs.getByGe360Id(it) != null }) { "Cantiere non disponibile" }
                    val parts = sites.mapIndexed { i, id -> CompensationStore.Allocation(UUID.randomUUID().toString(),
                        accrual.ge360Id, id, amounts[i], System.currentTimeMillis(), "Ripartizione confermata da scheda personale") }
                    ledger.saveConfirmedAccrual(agreement, accrual, parts)
                }.onSuccess { refresh(); toast("Maturato e ripartizione registrati") }
                    .onFailure { toast(it.message ?: "Maturato non registrato") }
            }.show()
    }

    private fun planPerson(person: PersonnelRecord, initialDate: LocalDate = LocalDate.now(), onSaved: () -> Unit = {}) {
        val sites = jobs.list().filter { it.ge360Id.isNotBlank() }
        if (sites.isEmpty()) { toast("Nessun cantiere disponibile"); return }
        var selectedSite = sites.indexOfFirst { it.ge360Id == requestedJobId }
        val picker = geSecondaryButton(sites.getOrNull(selectedSite)?.displayTitle() ?: "Scegli cantiere") {}
        picker.setOnClickListener {
            geSearchChoice("Scegli cantiere", sites.map { it.code + " · " + it.displayTitle() + " · " + it.status }, selectedSite) { index ->
                selectedSite = index
                picker.text = sites[index].displayTitle()
            }
        }
        val date = edit("Data AAAA-MM-GG").apply { setText(initialDate.toString()) }
        val hours = edit("Ore pianificate", true).apply { setText("8") }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(6), dp(12), dp(8))
            addView(picker); addView(geFieldLabel("Data")); addView(date)
            addView(geSecondaryButton("Scegli data") {
                val day = runCatching { LocalDate.parse(date.text.toString()) }.getOrDefault(initialDate)
                android.app.DatePickerDialog(this@CompensationActivity, { _, y, m, d ->
                    date.setText(LocalDate.of(y, m + 1, d).toString())
                }, day.year, day.monthValue - 1, day.dayOfMonth).show()
            })
            addView(geFieldLabel("Ore pianificate")); addView(hours)
            addView(geActionBar(geSecondaryButton("4 ore") { hours.setText("4") },
                geSecondaryButton("8 ore") { hours.setText("8") }))
        }
        val dialog = androidx.appcompat.app.AlertDialog.Builder(this).setTitle("Assegna ${person.name}")
            .setMessage("Pianifica la presenza; non registra ore effettive né un costo maturato. Puoi assegnare più cantieri in giorni diversi o dividere le ore della giornata.")
            .setView(form).setNegativeButton("Annulla", null).setPositiveButton("Assegna", null).create()
        dialog.setOnShowListener {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                runCatching {
                    val site = sites.getOrNull(selectedSite) ?: error("Scegli il cantiere")
                    require(jobs.getByGe360Id(site.ge360Id) != null && daily.getPersonnel(person.ge360Id)?.active == true)
                    val day = LocalDate.parse(date.text.toString().trim())
                    val minutes = BigDecimal(hours.text.toString().trim().replace(',', '.')).multiply(BigDecimal(60))
                        .setScale(0, RoundingMode.UNNECESSARY).intValueExact()
                    require(minutes in 15..1440) { "Inserisci da 15 minuti a 24 ore" }
                    daily.saveAssignment(PersonnelAssignment(personnelId = person.ge360Id, personnelName = person.name,
                        jobsiteId = site.ge360Id, jobsiteCode = site.code, jobsiteTitle = site.displayTitle(),
                        workDate = day.toString(), plannedMinutes = minutes, hourlyRate = 0.0,
                        note = "Pianificazione presenza da scheda personale; costo separato"), requireNew = true)
                }.onSuccess { dialog.dismiss(); refresh(); toast("Presenza pianificata"); onSaved() }
                    .onFailure { toast(it.message ?: "Assegnazione non riuscita") }
            }
        }
        dialog.show()
    }

    private fun allocateCost(row: CompensationAccrualV1, fixedJob: String?, remaining: Long) {
        val sites = jobs.list().filter { fixedJob.isNullOrBlank() || it.ge360Id == fixedJob }
        if (sites.isEmpty()) { toast("Nessun cantiere disponibile"); return }
        val picker = Spinner(this).apply {
            adapter = ArrayAdapter(this@CompensationActivity, android.R.layout.simple_spinner_dropdown_item,
                sites.map { it.displayTitle() })
        }
        val amount = edit("Quota in euro",true).apply { setText(BigDecimal.valueOf(remaining,2).toPlainString()) }
        val reason = edit("Motivo della ripartizione")
        val form = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(picker); addView(amount); addView(reason) }
        val dialog = androidx.appcompat.app.AlertDialog.Builder(this).setTitle("Attribuisci costo maturato")
            .setMessage("La quota non crea pagamenti né nuove spese. Le ripartizioni sono storiche e non sovrascrivibili.")
            .setView(form).setNegativeButton("Annulla",null).setPositiveButton("Salva",null).create()
        dialog.setOnShowListener {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                runCatching {
                    val site = sites[picker.selectedItemPosition]
                    require(jobs.getByGe360Id(site.ge360Id) != null)
                    ledger.allocate(CompensationStore.Allocation(UUID.randomUUID().toString(),row.ge360Id,
                        site.ge360Id,parseMoney(amount.text.toString()),System.currentTimeMillis(),reason.text.toString().trim()))
                }.onSuccess { dialog.dismiss(); refresh() }.onFailure { toast(it.message ?: "Ripartizione non valida") }
            }
        }
        dialog.show()
    }

    private fun newCompensation() {
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), 0)
        }
        val name = edit("Nome collaboratore (obbligatorio)")
        val modes = listOf("Settimanale", "A cottimo")
        val mode = Spinner(this).apply {
            adapter = ArrayAdapter(this@CompensationActivity,
                android.R.layout.simple_spinner_dropdown_item, modes)
        }
        val amount = edit("Importo concordato €", true)
        val date = edit("Data (AAAA-MM-GG)").apply {
            setText(CompensationLedgerRulesV1.currentWeekStart().toString())
        }
        val description = edit("Descrizione lavoro / cottimo (facoltativa)")
        val sites = jobs.list()
        val labels = listOf("Senza cantiere") + sites.map { it.displayTitle() }
        val jobsite = Spinner(this).apply {
            adapter = ArrayAdapter(this@CompensationActivity,
                android.R.layout.simple_spinner_dropdown_item, labels)
        }
        form.addView(text("COLLABORATORE", 12f, true))
        form.addView(name)
        form.addView(text("MODALITÀ", 12f, true))
        form.addView(mode)
        form.addView(text("IMPORTO E PERIODO", 12f, true))
        form.addView(amount)
        form.addView(date)
        form.addView(description)
        form.addView(text("CANTIERE (FACOLTATIVO)", 12f, true))
        form.addView(jobsite)
        val dialog = androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Nuovo compenso")
            .setView(form)
            .setNegativeButton("Annulla", null)
            .setPositiveButton("SALVA MATURATO", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                runCatching {
                    val collaboratorName = name.text.toString().trim()
                    require(collaboratorName.isNotEmpty()) { "Inserisci il nome del collaboratore" }
                    val euros = parseMoney(amount.text.toString())
                    require(euros > 0L) { "L'importo deve essere positivo" }
                    val inputDate = LocalDate.parse(date.text.toString().trim())
                    val kind = if (mode.selectedItemPosition == 0) CompensationMode.WEEKLY
                    else CompensationMode.PIECEWORK
                    val start = if (kind == CompensationMode.WEEKLY) {
                        CompensationLedgerRulesV1.isoWeekStart(inputDate)
                    } else inputDate
                    val end = if (kind == CompensationMode.WEEKLY) start.plusDays(6) else start
                    val found = daily.personnel(false).firstOrNull {
                        it.name.trim().equals(collaboratorName, ignoreCase = true)
                    }
                    val person = found ?: PersonnelRecord(name = collaboratorName).also {
                        daily.savePersonnel(it)
                    }
                    val jobsiteId = sites.getOrNull(jobsite.selectedItemPosition - 1)?.ge360Id
                    val agreement = CompensationAgreementV1(
                        ge360Id = UUID.randomUUID().toString(),
                        collaboratorGe360Id = person.ge360Id,
                        mode = kind,
                        agreedAmountCents = euros,
                        description = description.text.toString().trim(),
                        jobsiteGe360Id = jobsiteId
                    )
                    val accrual = CompensationAccrualV1(
                        ge360Id = UUID.randomUUID().toString(),
                        agreementGe360Id = agreement.ge360Id,
                        amountCents = euros,
                        status = CompensationAccrualStatus.CONFIRMED,
                        periodStart = start,
                        periodEnd = end,
                        description = description.text.toString().trim()
                    )
                    CompensationLedgerRulesV1.validatePeriod(kind, accrual)
                    ledger.saveConfirmedAccrual(agreement, accrual)
                }.onSuccess {
                    dialog.dismiss()
                    refresh()
                }.onFailure { toast(it.message ?: "Salvataggio non riuscito") }
            }
        }
        dialog.show()
    }

    private fun chooseExistingFinance(
        payment: CompensationPaymentEventV1,
        jobsiteId: String?,
        candidates: List<FinanceRecord>
    ) {
        val labels = candidates.map { record ->
            "${record.date} · ${money(CompensationFinanceReconciliation.financeCents(record))}" +
                " · ${record.category} · ${record.note.take(45)} · ${record.ge360Id.takeLast(8)}"
        }
        val picker = Spinner(this).apply {
            adapter = ArrayAdapter(this@CompensationActivity,
                android.R.layout.simple_spinner_dropdown_item, labels)
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), 0)
            addView(text(
                "Seleziona soltanto l'uscita che rappresenta realmente questo pagamento. " +
                    "Non verrà creata una seconda Spesa.", 12f, false))
            addView(picker)
        }
        val dialog = androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Collega a movimento Spese esistente")
            .setView(container)
            .setNegativeButton("Annulla", null)
            .setPositiveButton("COLLEGA", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                runCatching {
                    val selected = candidates[picker.selectedItemPosition]
                    // Always re-read; a record may have been edited while this dialog was open.
                    val current = finance.getByGe360Id(selected.ge360Id)
                        ?: error("Uscita non più disponibile")
                    CompensationFinanceReconciliation.validateLink(payment, current, jobsiteId)
                    ledger.linkFinanceRecord(payment.ge360Id, current)
                }.onSuccess {
                    dialog.dismiss()
                    refresh()
                    toast("Collegato a Spese esistente: nessuna nuova uscita creata.")
                }.onFailure { toast(it.message ?: "Collegamento non valido") }
            }
        }
        dialog.show()
    }

    private fun confirmNewFinanceExpense(
        payment: CompensationPaymentEventV1, jobsiteId: String?
    ) {
        val options = listOf("Collaboratori", "Collaboratori esterni")
        val categories = Spinner(this).apply {
            adapter = ArrayAdapter(this@CompensationActivity,
                android.R.layout.simple_spinner_dropdown_item, options)
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), 0)
            addView(text(
                "Il movimento verrà aggiunto una sola volta a Spese aziendali. " +
                    "Controlla prima che non sia già presente nel tuo archivio: " +
                    "due uscite distinte con stesso importo e data possono essere reali.",
                12f, false
            ))
            addView(text("Categoria dell'uscita", 12f, true))
            addView(categories)
        }
        val dialog = androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Registra uscita in Spese")
            .setView(container)
            .setNegativeButton("Annulla", null)
            .setPositiveButton("REGISTRA USCITA", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                runCatching {
                    val stableId = "ge360-compensi-payment:${payment.ge360Id}"
                    val currentPayment = ledger.payments().single { it.ge360Id == payment.ge360Id }
                    require(currentPayment == payment && ledger.payments().none { it.reversesPaymentGe360Id == payment.ge360Id }) {
                        "Pagamento cambiato o stornato: aggiorna la schermata"
                    }
                    val existing = finance.getByGe360Id(stableId)
                    if (existing == null) {
                        val used = ledger.payments().mapNotNull { it.financeRecordGe360Id }.toSet()
                        require(CompensationFinanceReconciliation.matching(payment,jobsiteId,finance.all(),used).isEmpty()) {
                            "Esiste una possibile uscita: verifica il collegamento prima di crearne un'altra"
                        }
                    }
                    val job = jobsiteId?.takeIf { it.isNotBlank() }
                        ?.let { jobs.getByGe360Id(it) }
                    val amount = EconomicEngine.euroDouble(payment.amountCents)
                    require(amount.isFinite() && amount > 0) { "Importo non rappresentabile in Spese" }
                    val expense = existing ?: FinanceRecord(
                        ge360Id = stableId,
                        type = FinanceType.EXPENSE,
                        amount = amount,
                        category = options[categories.selectedItemPosition],
                        note = "Pagamento registrato Compensi · ${payment.ge360Id}",
                        date = payment.recordedAt.toString(),
                        scope = FinanceScope.BUSINESS,
                        jobsiteId = jobsiteId.orEmpty(),
                        jobsiteCode = job?.code.orEmpty(),
                        jobsiteTitle = job?.displayTitle().orEmpty()
                    )
                    CompensationFinanceReconciliation.validateLink(
                        payment, expense, jobsiteId
                    )
                    if (existing == null) {
                        finance.save(expense)
                    }
                    val recorded = finance.getByGe360Id(stableId)
                        ?: error("Movimento Spese non verificabile dopo il salvataggio")
                    ledger.linkFinanceRecord(payment.ge360Id, recorded)
                }.onSuccess {
                    dialog.dismiss()
                    refresh()
                    toast("Uscita collegata a Compensi: una sola registrazione in Spese.")
                }.onFailure { toast(it.message ?: "Non è stato possibile registrare l'uscita") }
            }
        }
        dialog.show()
    }

    private fun confirmReversal(payment: CompensationPaymentEventV1) {
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Storna registrazione di pagamento")
            .setMessage("Questo storno conserva lo storico e ripristina il residuo. " +
                "Non modifica movimenti bancari né crea o cancella Spese.")
            .setNegativeButton("Annulla", null)
            .setPositiveButton("CONFERMA STORNO") { _, _ ->
                runCatching {
                    require(payment.financeRecordGe360Id.isNullOrBlank()) {
                        "Pagamento collegato a Spese: serve prima una riconciliazione contabile"
                    }
                    ledger.recordPayment(CompensationPaymentEventV1(
                        ge360Id = UUID.randomUUID().toString(),
                        accrualGe360Id = payment.accrualGe360Id,
                        kind = CompensationPaymentKind.REVERSAL,
                        amountCents = payment.amountCents,
                        recordedAt = LocalDate.now(),
                        reversesPaymentGe360Id = payment.ge360Id
                    ))
                }.onSuccess { refresh() }
                 .onFailure { toast(it.message ?: "Storno non registrato") }
            }.show()
    }

    private fun recordPayment(row: CompensationAccrualV1) {
        val balance = ledger.balance(row)
        if (balance.remainingCents <= 0L) return
        val input = edit("Pagamento registrato €", true).apply {
            setText(MoneyInput.format(balance.remainingCents))
        }
        val paymentDate = edit("Data pagamento (AAAA-MM-GG)").apply {
            setText(LocalDate.now().toString())
        }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), 0)
            addView(input)
            addView(paymentDate)
        }
        val dialog = androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Registra pagamento")
            .setMessage("Registra soltanto un pagamento già fatto. L'uscita viene scritta anche in Spese. Non viene eseguito nessun bonifico.")
            .setView(form)
            .setNegativeButton("Annulla", null)
            .setPositiveButton("CONFERMA", null)
            .create()
        // One identifier for the whole form: confirming twice cannot pay twice.
        val paymentId = UUID.randomUUID().toString()
        fun attempt(reason: String?) {
            runCatching {
                val cents = parseMoney(input.text.toString())
                require(cents > 0L && cents <= balance.remainingCents) { "Importo superiore al residuo o non valido" }
                val paidOn = LocalDate.parse(paymentDate.text.toString().trim())
                require(!paidOn.isAfter(LocalDate.now())) { "La data del pagamento è nel futuro" }
                val owner = ledger.agreements().single { it.ge360Id == row.agreementGe360Id }.collaboratorGe360Id
                PieceworkPay.pay(applicationContext, daily.getPersonnel(owner) ?: PersonnelRecord(name = "Collaboratore"),
                    row, cents, paidOn, "", paymentId, reason)
            }.onSuccess {
                dialog.dismiss()
                refresh()
                toast("Pagamento registrato anche in Spese")
            }.onFailure { error ->
                if (error is it.edilmilan.ge360.spese.PossibleDuplicateExpense)
                    androidx.appcompat.app.AlertDialog.Builder(this).setTitle("Pagamento già presente?")
                        .setMessage("In Spese c'è già un'uscita con stessa data, importo, categoria e cantiere.")
                        .setNegativeButton("Controllo prima", null)
                        .setPositiveButton("È un altro pagamento") { _, _ -> attempt("Pagamento distinto confermato da Compensi") }.show()
                else toast(error.message ?: "Pagamento non registrato")
            }
        }
        dialog.setOnShowListener {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener { attempt(null) }
        }
        dialog.show()
    }

    private fun money(cents: Long): String =
        NumberFormat.getCurrencyInstance(Locale.ITALY)
            .format(BigDecimal(cents).movePointLeft(2))

    private fun parseMoney(raw: String): Long {
        return requireNotNull(MoneyInput.cents(raw)) { "Importo non valido: scrivi per esempio 1.250,50" }
    }

    private fun edit(hintText: String, numeric: Boolean = false) = geInput(hint = hintText,
        inputType = if (numeric) InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            else InputType.TYPE_CLASS_TEXT).apply {
        // Some phones drop the separator they do not expect, even from a prefilled amount: accept both.
        if (numeric) {
            keyListener = android.text.method.DigitsKeyListener.getInstance("0123456789.,")
            setRawInputType(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        }
    }
    private fun text(value: String, size: Float, bold: Boolean) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(if (bold) Ge360Brand.Text else Ge360Brand.TextSecondary)
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        setPadding(dp(4), dp(8), dp(4), dp(6))
    }
    private fun action(label: String, pressed: () -> Unit) = geSecondaryButton(label, pressed)
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    companion object { const val EXTRA_PERSON_ID = "ge360.compensation.person_id" }
}
