package it.edilmilan.ge360.giornata

import android.Manifest
import android.app.DatePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.telephony.PhoneNumberUtils
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.core.common.economy.EconomicEngine
import it.edilmilan.ge360.core.common.ui.*
import it.edilmilan.ge360.spese.FinanceRecord
import it.edilmilan.ge360.spese.FinanceStore
import it.edilmilan.ge360.spese.FinanceType
import it.edilmilan.ge360.spese.PossibleDuplicateExpense
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Everyone who works with the company, internal and external, in one place.
 * Hours stay in Giornata, quick payments in Spese, earned pay in Compensi:
 * this screen reads them together and never copies an amount from one to another.
 */
open class CollaboratorsActivity : AppCompatActivity() {
    private data class Row(
        val person: PersonnelRecord, val external: Boolean, val payLabel: String,
        val workedMinutes: Long, val plannedMinutes: Long, val today: List<String>, val runningAt: String,
        val weeks: List<WeeklyPayReader.Week>, val weekHistory: List<WeeklyPayReader.Week>,
        val months: List<MonthlyPay.Month>, val works: List<PieceworkPay.Work>,
        val ledgerDueCents: Long, val payments: List<FinanceRecord>, val profile: PersonnelPayDefault?
    ) {
        val piecework: Boolean get() = profile?.type == PersonnelPayType.SQUARE_METRE || profile?.type == PersonnelPayType.BODY
        /** Periods already over, or weeks, with no payment recorded. */
        val openPeriods: Int get() = weeks.count { it.state == WeekPayState.DUE } + months.count { it.state == MonthPayState.DUE }
        val toSettle: Boolean get() = openPeriods > 0 || ledgerDueCents > 0 || weeks.any { it.state == WeekPayState.LEDGER_DUE }
    }
    private data class Snapshot(val rows: List<Row>, val jobs: List<JobsiteRecord>, val paidThisMonthCents: Long,
        val unregistered: Int)

    private val loader = GeReadLoader<Snapshot>()
    private lateinit var search: EditText
    private lateinit var filterRow: GeFilterRow
    private lateinit var body: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var back: OnBackPressedCallback
    private var snapshot: Snapshot? = null
    private var filter = CollaboratorFilter.ALL
    private var openPerson = ""
    private var busy = false
    private val day = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ITALY)

    internal open val initialFilter: CollaboratorFilter get() = CollaboratorFilter.ALL

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        filter = savedInstanceState?.getString("filter")?.let { name -> CollaboratorFilter.values().firstOrNull { it.name == name } }
            ?: initialFilter
        openPerson = savedInstanceState?.getString("person") ?: intent.getStringExtra(CompensationActivity.EXTRA_PERSON_ID).orEmpty()
        back = object : OnBackPressedCallback(openPerson.isNotBlank()) {
            override fun handleOnBackPressed() = showPerson("")
        }
        onBackPressedDispatcher.addCallback(this, back)
        setContentView(buildScreen())
        search.setText(savedInstanceState?.getString("query").orEmpty())
        CollaboratorPaymentReminderScheduler.schedule(applicationContext)
    }

    override fun onResume() { super.onResume(); reload() }
    override fun onStop() { loader.cancel(); super.onStop() }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("filter", filter.name)
        outState.putString("person", openPerson)
        outState.putString("query", search.text.toString())
        super.onSaveInstanceState(outState)
    }

    private fun buildScreen(): View = geScreen().apply {
        addView(buildScreenHeaderWithSubtitle(this@CollaboratorsActivity, "Collaboratori", "Squadra, artigiani e pagamenti",
            onBack = { if (openPerson.isNotBlank()) showPerson("") else finish() }))
        search = geSearchInput("Cerca nome, mestiere o telefono…").apply {
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = render()
                override fun afterTextChanged(s: Editable?) = Unit
            })
        }
        addView(search)
        filterRow = geFilterRow(CollaboratorFilter.values().map { it.label }, filter.label) { label ->
            filter = CollaboratorFilter.values().first { it.label == label }
            render()
        }
        addView(filterRow)
        body = LinearLayout(this@CollaboratorsActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(GeSpace.SM), 0, dp(GeSpace.XXL))
        }
        scroll = ScrollView(this@CollaboratorsActivity).apply { addView(body) }
        addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    private fun reload() {
        if (snapshot == null) render()
        val app = applicationContext
        loader.submit(work = {
            DailyStore(app).use { daily -> FinanceStore(app).use { finance -> CompensationStore(app).use { ledger ->
                JobsiteStore(app).use { jobs -> read(daily, finance, ledger, jobs) }
            } } }
        }) { result ->
            result.onSuccess { snapshot = it; render() }.onFailure {
                snapshot = null
                body.removeAllViews()
                body.addView(geEmptyState("Collaboratori non leggibili", "Nessun dato è stato modificato.", "Riprova") { reload() })
            }
        }
    }

    private fun read(daily: DailyStore, finance: FinanceStore, ledger: CompensationStore, jobs: JobsiteStore): Snapshot {
        SlobodanWeeklyPay.ensurePersonnel(daily)
        val today = LocalDate.now()
        val monday = SlobodanWeeklyPay.weekStart(today)
        val agreements = ledger.agreements()
        val accruals = ledger.accruals()
        val owners = agreements.associate { it.ge360Id to it.collaboratorGe360Id }
        val events = ledger.payments()
        val eventsByAccrual = events.groupBy { it.accrualGe360Id }
        fun balance(row: CompensationAccrualV1) = CompensationLedgerRulesV1.balance(row, eventsByAccrual[row.ge360Id].orEmpty())
        val due = accruals.filter { it.status == CompensationAccrualStatus.CONFIRMED }
            .groupBy { owners[it.agreementGe360Id].orEmpty() }
            .mapValues { (_, rows) -> rows.sumOf { balance(it).remainingCents } }
        // Expenses generated by a Compensi payment belong to the person of that agreement.
        val ownerByAccrual = accruals.associate { it.ge360Id to owners[it.agreementGe360Id].orEmpty() }
        val linkedExpenses = events.filter { !it.financeRecordGe360Id.isNullOrBlank() }
            .groupBy({ ownerByAccrual[it.accrualGe360Id].orEmpty() }, { it.financeRecordGe360Id.orEmpty() })
            .mapValues { it.value.toSet() }
        val plans = daily.assignments(monday, monday.plusDays(6)).groupBy { it.personnelId }
        val expenses = finance.all().filter { it.type == FinanceType.EXPENSE }
        val rows = daily.personnel(false).map { person ->
            val external = ExternalCollaboratorLedger.isExternal(person)
            val profile = PersonnelPayRules.current(agreements, person.ge360Id)
            val linked = linkedExpenses[person.ge360Id].orEmpty()
            val payments = expenses.filter {
                ExternalCollaboratorLedger.ownedBy(it, person) || SlobodanWeeklyPay.ownedBy(it, person) ||
                    MonthlyPay.ownedBy(it, person) || it.ge360Id in linked
            }.sortedWith(compareByDescending<FinanceRecord> { it.date }.thenByDescending { it.updatedAt })
            val weeklyIds = agreements.filter { it.collaboratorGe360Id == person.ge360Id && it.mode == CompensationMode.WEEKLY }
                .map { it.ge360Id }.toSet()
            val recordedWeeks = payments.filter { SlobodanWeeklyPay.ownedBy(it, person) }.mapNotNull { SlobodanWeeklyPay.weekOf(it) } +
                accruals.filter { it.agreementGe360Id in weeklyIds && it.status != CompensationAccrualStatus.VOIDED }.map { it.periodStart } +
                // The first week of a new person counts even before any payment.
                listOfNotNull(PersonnelPayRules.since(agreements, person.ge360Id, PersonnelPayType.WEEKLY)?.let { SlobodanWeeklyPay.weekStart(it) })
            val history = CollaboratorPolicy.knownWeeks(monday, WEEKS_SHOWN, recordedWeeks)
                .mapNotNull { WeeklyPayReader.week(person, it, finance, ledger, agreements, accruals) }
            val current = history.firstOrNull { it.monday == monday }
            // A missing week disappears on Monday: keep the last one visible until it is settled.
            val previous = history.firstOrNull { it.monday == monday.minusWeeks(1) && it.state != WeekPayState.PAID }
            val own = plans[person.ge360Id].orEmpty()
            Row(person, external,
                when {
                    external -> ExternalCollaboratorLedger.trade(person) + (profile?.let { " · " + payText(it) } ?: "")
                    profile != null -> payText(profile)
                    current != null -> "Fisso settimanale · " + money(current.cents)
                    person.hourlyRate > 0.0 -> money(EconomicEngine.cents(person.hourlyRate)) + "/h"
                    else -> "Paga da impostare"
                },
                daily.sessionsForPersonnel(person, monday, monday.plusDays(6)).sumOf { it.durationMinutes() },
                own.sumOf { it.plannedMinutes.toLong() },
                own.filter { it.workDate == today.toString() }.map { it.jobsiteTitle.ifBlank { it.jobsiteCode } }.distinct(),
                daily.runningSessionForPersonnel(person.ge360Id, person.name)?.jobsiteTitle.orEmpty(),
                listOfNotNull(previous, current), history,
                MonthlyPay.open(person, profile, PersonnelPayRules.since(agreements, person.ge360Id, PersonnelPayType.MONTHLY), payments, today),
                PieceworkPay.works(person.ge360Id, agreements, accruals, ::balance),
                due[person.ge360Id] ?: 0L, payments, profile)
        }
        val month = today.toString().take(7)
        val paid = expenses.filter { it.date.startsWith(month) &&
            it.category in setOf(SlobodanWeeklyPay.CATEGORY, ExternalCollaboratorLedger.CATEGORY) }
            .fold(0L) { total, row -> Math.addExact(total, EconomicEngine.cents(row.amount)) }
        return Snapshot(rows, jobs.list().filter { it.status != JobsiteStore.STATUS_ARCHIVED }, paid, PieceworkPay.unregistered(events).size)
    }

    private fun showPerson(uuid: String) {
        openPerson = uuid
        back.isEnabled = uuid.isNotBlank()
        render()
        scroll.scrollTo(0, 0)
    }

    private fun render() {
        if (!::body.isInitialized) return
        body.removeAllViews()
        val data = snapshot
        val detail = data?.rows?.firstOrNull { it.person.ge360Id == openPerson }
        if (data != null && detail == null && openPerson.isNotBlank()) { openPerson = ""; back.isEnabled = false }
        search.visibility = if (detail == null) View.VISIBLE else View.GONE
        filterRow.visibility = search.visibility
        if (data == null) { body.addView(text("Caricamento collaboratori…")); return }
        if (detail != null) { personDetail(data, detail); return }

        val active = data.rows.filter { it.person.active }
        val openPeriods = active.sumOf { it.openPeriods }
        val ledgerDue = active.fold(0L) { total, row -> Math.addExact(total, row.ledgerDueCents) }
        body.addView(geSectionCard { box ->
            box.addView(geSignatureText("Pagati questo mese: " + money(data.paidThisMonthCents), GeType.H2, true))
            box.addView(text("Uscite registrate in Spese, interni ed esterni"))
            if (openPeriods > 0) box.addView(attention(if (openPeriods == 1) "1 paga da registrare" else "$openPeriods paghe da registrare"))
            if (ledgerDue > 0) box.addView(attention("Lavori da saldare: " + money(ledgerDue)))
        })
        body.addView(compact(
            gePrimaryButton("+ Aggiungi") { editPerson(null, filter == CollaboratorFilter.EXTERNAL, null) },
            geSecondaryButton("Paghe e cottimi") { openCompensation("") }))
        if (data.unregistered > 0) body.addView(geSecondaryButton("Pagamenti non ancora in Spese: ${data.unregistered} · registra") { registerMissing() }, spaced())
        if (active.any { it.weeks.isNotEmpty() || it.months.isNotEmpty() } && !notificationsGranted())
            body.addView(geSecondaryButton("Attiva il promemoria delle paghe") { askNotifications() }, spaced())

        val visible = data.rows.filter { CollaboratorPolicy.matches(filter, it.person, search.text.toString()) }
        if (visible.isEmpty()) body.addView(geEmptyState("Nessun collaboratore",
            if (search.text.isNotBlank()) "Nessun risultato per questa ricerca." else "Tocca + Aggiungi per inserire una persona o un artigiano."))
        // Whoever still has something to settle comes first.
        visible.sortedWith(compareByDescending<Row> { it.toSettle }
            .thenBy { it.person.name.lowercase(Locale.ITALY) }).forEach { personCard(data, it) }
    }

    private fun personCard(data: Snapshot, row: Row) {
        val person = row.person
        val card = geSectionCard { box ->
            box.addView(LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(geSignatureText(person.name, GeType.H2, true), LinearLayout.LayoutParams(0, -2, 1f))
                addView(geSignatureText(if (!person.active) "Non attivo" else if (row.external) "Esterno" else "Interno", GeType.CAPTION, true).apply {
                    setTextColor(if (row.external) Ge360Brand.TechnicalBlue else Ge360Brand.Forest)
                })
            })
            box.addView(text(listOf(person.role.takeIf { !row.external && it.isNotBlank() && it != "Collaboratore" }, row.payLabel)
                .filterNotNull().joinToString(" · ")))
            workLines(row).forEach { box.addView(text(it)) }
            payLines(box, row)
            val buttons = mutableListOf<MaterialButton>()
            if (person.active) buttons += payButtons(data, row)
            if (person.phone.isNotBlank()) buttons += geSecondaryButton("Chiama") { dial(person.phone) }
            // The whole card already opens the person: four buttons would not fit on a phone.
            if (buttons.size < 3) buttons += geSecondaryButton("Scheda") { showPerson(person.ge360Id) }
            box.addView(compact(*buttons.toTypedArray()))
        }
        card.isClickable = true
        card.setOnClickListener { showPerson(person.ge360Id) }
        body.addView(card, spaced())
    }

    private fun workLines(row: Row): List<String> = listOfNotNull(
        row.runningAt.takeIf { it.isNotBlank() }?.let { "Al lavoro ora: $it" },
        row.today.takeIf { it.isNotEmpty() }?.let { "Oggi previsto: " + it.joinToString(", ") },
        if (row.workedMinutes > 0 || row.plannedMinutes > 0) "Settimana: ${CollaboratorPolicy.hours(row.workedMinutes)} registrate · " +
            "${CollaboratorPolicy.hours(row.plannedMinutes)} previste" else null)

    private fun payLines(box: LinearLayout, row: Row) {
        row.weeks.forEach { week ->
            val label = "Settimana " + SlobodanWeeklyPay.periodLabel(week.monday)
            when (week.state) {
                WeekPayState.PAID -> box.addView(settled(weekPaidText(row, week)))
                WeekPayState.DUE -> box.addView(attention("$label: da registrare · " + money(week.cents)))
                WeekPayState.LEDGER_DUE -> box.addView(attention("$label: da saldare in Compensi"))
            }
        }
        row.months.forEach { month ->
            val label = MonthlyPay.label(month.month).replaceFirstChar { it.titlecase(Locale.ITALY) }
            val advance = if (month.paidCents > 0) " · già dati " + money(month.paidCents) else ""
            when (month.state) {
                MonthPayState.PAID -> box.addView(settled("$label: pagato " + money(month.paidCents) + " il " + date(month.lastPaid)))
                MonthPayState.DUE -> box.addView(attention("$label: da pagare " + money(month.remainingCents) + advance))
                MonthPayState.IN_PROGRESS -> box.addView(text("$label: restano " + money(month.remainingCents) + advance))
            }
        }
        val open = row.works.count { it.remainingCents > 0 }
        if (row.ledgerDueCents > 0) box.addView(attention(
            (if (open == 1) "1 lavoro da saldare: " else if (open > 1) "$open lavori da saldare: " else "Da saldare in Compensi: ") + money(row.ledgerDueCents)))
        else if (row.piecework && row.works.isNotEmpty()) box.addView(settled("Lavori tutti pagati"))
        if (row.external || row.piecework) row.payments.firstOrNull()?.let {
            box.addView(text("Ultimo pagamento: " + money(EconomicEngine.cents(it.amount)) + " · " + date(it.date)))
        }
    }

    private fun weekPaidText(row: Row, week: WeeklyPayReader.Week): String {
        val payment = row.payments.firstOrNull { SlobodanWeeklyPay.ownedBy(it, row.person) && SlobodanWeeklyPay.weekOf(it) == week.monday }
        return "Settimana " + SlobodanWeeklyPay.periodLabel(week.monday) + ": " +
            if (payment == null) "pagata in Compensi" else "pagata " + money(EconomicEngine.cents(payment.amount)) + " il " + date(payment.date)
    }

    /** What can be recorded now, according to how the person is paid. */
    private fun payButtons(data: Snapshot, row: Row): List<MaterialButton> {
        val week = row.weeks.firstOrNull { it.state == WeekPayState.DUE }
        val month = row.months.firstOrNull { it.state != MonthPayState.PAID }
        val buttons = mutableListOf<MaterialButton>()
        if (week != null) buttons += gePrimaryButton("Paga") { weeklyPayment(row.person, week.monday, week.cents, null) }
        else if (month?.state == MonthPayState.DUE) buttons += gePrimaryButton("Paga") { monthlyPayment(row, month, null) }
        else if (month != null) buttons += geSecondaryButton("Paga") { monthlyPayment(row, month, null) }
        val profile = row.profile
        if (profile != null && row.piecework) {
            val label = if (profile.type == PersonnelPayType.SQUARE_METRE) "+ m²" else "+ Lavoro"
            if (row.works.any { it.remainingCents > 0 }) {
                buttons += gePrimaryButton("Paga") { chooseWork(row) }
                buttons += geSecondaryButton(label) { newWork(data, row.person, profile) }
            } else buttons += gePrimaryButton(label) { newWork(data, row.person, profile) }
        }
        if (buttons.isEmpty()) when {
            row.weeks.any { it.state == WeekPayState.LEDGER_DUE } || row.ledgerDueCents > 0 ->
                buttons += geSecondaryButton("Compensi") { openCompensation(row.person.ge360Id) }
            profile == null && row.external -> buttons += gePrimaryButton("Paga") { externalPayment(data, row.person, null) }
            profile == null && row.weeks.isEmpty() -> buttons += gePrimaryButton("Imposta paga") { editPerson(row.person, row.external, row) }
        }
        return buttons
    }

    private fun personDetail(data: Snapshot, row: Row) {
        val person = row.person
        body.addView(geSectionCard { box ->
            box.addView(geSignatureText(person.name, GeType.TITLE, true))
            box.addView(text((if (row.external) "Esterno · " else "Interno · ") + row.payLabel + if (person.active) "" else " · Non attivo"))
            if (person.phone.isNotBlank()) box.addView(text(person.phone))
            if (person.note.isNotBlank()) box.addView(text(person.note))
            workLines(row).forEach { box.addView(text(it)) }
            payLines(box, row)
            if (person.active) payButtons(data, row).takeIf { it.isNotEmpty() }?.let { box.addView(compact(*it.toTypedArray())) }
            if (person.phone.isNotBlank()) box.addView(compact(
                geSecondaryButton("Chiama") { dial(person.phone) }, geSecondaryButton("WhatsApp") { whatsapp(person.phone) }))
            box.addView(compact(
                geSecondaryButton("Modifica") { editPerson(person, row.external, row) },
                geSecondaryButton("Paghe e cottimi") { openCompensation(person.ge360Id) }))
        })
        if (person.active && row.external && row.profile != null) body.addView(
            geSecondaryButton("Pagamento senza lavoro collegato") { externalPayment(data, person, null) }, spaced())
        weekHistory(row)
        worksList(data, row)
        body.addView(geSectionLabel("Pagamenti registrati in Spese · ${row.payments.size}"))
        if (row.payments.isEmpty()) body.addView(text("Nessun pagamento registrato."))
        row.payments.take(MAX_PAYMENTS).forEach { payment ->
            val card = geSectionCard { box ->
                box.addView(geSignatureText(money(EconomicEngine.cents(payment.amount)) + " · " + date(payment.date), GeType.H3, true))
                box.addView(text(listOf(payment.jobsiteTitle, payment.note).filter { it.isNotBlank() }.joinToString(" · ")))
            }
            card.isClickable = true
            card.contentDescription = "Pagamento " + money(EconomicEngine.cents(payment.amount)) + ", tocca per modificare"
            card.setOnClickListener { paymentActions(data, row, payment) }
            body.addView(card, spaced())
        }
        if (row.payments.size > MAX_PAYMENTS) body.addView(text("Mostrati gli ultimi $MAX_PAYMENTS. Gli altri sono in Spese."))
    }

    /** The last weeks one by one, so a forgotten one is visible and can still be recorded. */
    private fun weekHistory(row: Row) {
        if (row.weekHistory.size < 2) return
        body.addView(geSectionLabel("Ultime settimane"))
        row.weekHistory.forEach { week ->
            val label = "Settimana " + SlobodanWeeklyPay.periodLabel(week.monday)
            when (week.state) {
                WeekPayState.PAID -> body.addView(settled(weekPaidText(row, week)))
                WeekPayState.LEDGER_DUE -> body.addView(attention("$label: da saldare in Compensi"))
                WeekPayState.DUE -> body.addView(geSecondaryButton("$label: non registrata") {
                    weeklyPayment(row.person, week.monday, week.cents, null)
                }, spaced())
            }
        }
    }

    private fun worksList(data: Snapshot, row: Row) {
        if (row.works.isEmpty()) return
        body.addView(geSectionLabel("Lavori a cottimo · ${row.works.size}"))
        // Never hide a work that still has to be paid.
        val shown = row.works.filterIndexed { index, work -> index < MAX_WORKS || work.remainingCents > 0 }
        shown.forEach { work ->
            val card = geSectionCard { box ->
                box.addView(geSignatureText(work.accrual.description, GeType.H3, true))
                box.addView(text(listOf(work.accrual.periodStart.format(day), jobTitle(data, work.jobsiteId)).filter { it.isNotBlank() }.joinToString(" · ")))
                box.addView(text("Totale " + money(work.accrual.amountCents) + " · pagati " + money(work.paidCents)))
                box.addView(if (work.remainingCents > 0) attention("Restano " + money(work.remainingCents)) else settled("Pagato"))
                if (work.remainingCents > 0) box.addView(compact(
                    gePrimaryButton("Paga") { workPayment(row.person, work) },
                    geSecondaryButton("Annulla lavoro") { cancelWork(work) }))
            }
            body.addView(card, spaced())
        }
        if (shown.size < row.works.size) body.addView(text("Gli altri lavori, già pagati, sono in Paghe e cottimi."))
    }

    private fun registerMissing() {
        MaterialAlertDialogBuilder(this).setTitle("Registrare in Spese?")
            .setMessage("Sono pagamenti già segnati in Paghe e cottimi ma mai arrivati nelle Spese. Quelli che somigliano a un'uscita già presente restano da controllare.")
            .setNegativeButton("Annulla", null)
            .setPositiveButton("Registra") { _, _ ->
                if (busy) return@setPositiveButton
                busy = true
                val app = applicationContext
                geLoad(work = { PieceworkPay.registerMissing(app) }) { result ->
                    busy = false
                    result.onSuccess { toast(PieceworkPay.recoveryMessage(it)) }.onFailure { toast(it.message ?: "Registrazione non riuscita") }
                    reload()
                }
            }.show()
    }

    private fun cancelWork(work: PieceworkPay.Work) {
        if (work.paidCents > 0) { toast("Annulla prima i pagamenti di questo lavoro"); return }
        MaterialAlertDialogBuilder(this).setTitle("Annullare questo lavoro?")
            .setMessage(work.accrual.description + "\n" + money(work.accrual.amountCents) + "\nResta nello storico come annullato e non va più pagato.")
            .setNegativeButton("Indietro", null)
            .setPositiveButton("Annulla lavoro") { _, _ ->
                write("Lavoro annullato") { CompensationStore(applicationContext).use { it.voidAccrual(work.accrual.ge360Id) } }
            }.show()
    }

    private fun paymentActions(data: Snapshot, row: Row, payment: FinanceRecord) {
        val compensation = PieceworkPay.paymentOf(payment.ge360Id)
        val monthly = MonthlyPay.ownedBy(payment, row.person)
        when {
            // A weekly payment keeps its own identity: it is corrected, not deleted and recreated.
            SlobodanWeeklyPay.ownedBy(payment, row.person) -> {
                val monday = SlobodanWeeklyPay.weekOf(payment)
                if (monday == null) toast("Pagamento modificabile da Spese")
                else weeklyPayment(row.person, monday, EconomicEngine.cents(payment.amount), payment)
                return
            }
            compensation != null -> {
                MaterialAlertDialogBuilder(this).setTitle("Annullare il pagamento?")
                    .setMessage(money(EconomicEngine.cents(payment.amount)) + " del " + date(payment.date) +
                        ". Viene tolto dalle Spese e il lavoro torna da pagare. Lo storico resta in archivio.")
                    .setNegativeButton("Indietro", null)
                    .setPositiveButton("Annulla pagamento") { _, _ ->
                        write("Pagamento annullato") { PieceworkPay.cancel(applicationContext, compensation) }
                    }.show()
                return
            }
            !monthly && !ExternalCollaboratorLedger.ownedBy(payment, row.person) -> {
                toast("Pagamento collegato: modificalo da Paghe e cottimi")
                return
            }
        }
        MaterialAlertDialogBuilder(this).setTitle(money(EconomicEngine.cents(payment.amount)) + " · " + date(payment.date))
            .setItems(arrayOf("Modifica", "Elimina")) { _, index ->
                if (index == 0) { if (monthly) monthlyPayment(row, null, payment) else externalPayment(data, row.person, payment) }
                else MaterialAlertDialogBuilder(this).setTitle("Eliminare il pagamento?")
                    .setMessage("Viene tolto anche dalle Spese. Lo storico delle modifiche resta in archivio.")
                    .setNegativeButton("Annulla", null)
                    .setPositiveButton("Elimina") { _, _ -> write("Pagamento eliminato") { FinanceStore(applicationContext).use { it.delete(payment.id) } } }
                    .show()
            }.show()
    }

    // ---- Forms ------------------------------------------------------------

    private class Entry(val cents: Long, val note: String, val date: LocalDate)
    private class Form(val root: LinearLayout, val amount: EditText, val note: EditText, var date: LocalDate)

    private fun paymentForm(cents: Long?, note: String, initialDate: LocalDate): Form {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(GeSpace.LG), dp(GeSpace.SM), dp(GeSpace.LG), 0)
        }
        val amount = moneyInput(cents)
        val preview = text("")
        fun update() {
            val value = MoneyInput.cents(amount.text.toString())
            preview.text = if (value == null || value <= 0) "Scrivi l'importo, per esempio 550 oppure 1.250,50" else "Importo: " + money(value)
        }
        watch(amount) { update() }
        update()
        val noteInput = EditText(this).apply { applyGe360Input(); setText(note) }
        val form = Form(root, amount, noteInput, initialDate)
        root.geLabeledField("Importo in euro", amount)
        root.addView(preview)
        root.addView(dateButton("Pagato il ", initialDate) { form.date = it })
        return form
    }

    /** The numeric keyboard offers a comma or a dot depending on the phone: accept both. */
    private fun moneyInput(cents: Long?): EditText = EditText(this).apply {
        applyGe360Input()
        isSingleLine = true
        keyListener = android.text.method.DigitsKeyListener.getInstance("0123456789.,")
        setRawInputType(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        cents?.let { setText(MoneyInput.format(it)) }
    }

    private fun dateButton(label: String, initial: LocalDate, onChange: (LocalDate) -> Unit): MaterialButton {
        var selected = initial
        val button = geSecondaryButton(label + initial.format(day)) {}
        button.setOnClickListener {
            DatePickerDialog(this, { _, y, m, d ->
                selected = LocalDate.of(y, m + 1, d)
                button.text = label + selected.format(day)
                onChange(selected)
            }, selected.year, selected.monthValue - 1, selected.dayOfMonth).show()
        }
        return button
    }

    private fun watch(input: EditText, changed: () -> Unit) = input.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = changed()
        override fun afterTextChanged(s: Editable?) = Unit
    })

    /** [month] for a new payment, [existing] for a correction. */
    private fun monthlyPayment(row: Row, month: MonthlyPay.Month?, existing: FinanceRecord?) {
        val person = row.person
        val period = month?.month ?: existing?.let { MonthlyPay.monthOf(it) }
        if (period == null) { toast("Pagamento modificabile da Spese"); return }
        val form = paymentForm(existing?.let { EconomicEngine.cents(it.amount) } ?: month?.remainingCents,
            existing?.let { MonthlyPay.userNote(it) }.orEmpty(), existing?.let { parse(it.date) } ?: LocalDate.now())
        var settled = existing?.let { MonthlyPay.settles(it) } ?: false
        form.root.addView(CheckBox(this).apply {
            text = "Con questo pagamento il mese è chiuso"
            isChecked = settled
            setOnCheckedChangeListener { _, checked -> settled = checked }
        })
        form.root.addView(text("Se dai un acconto lascia vuoto: l'app tiene il conto di quanto manca. Spuntalo solo per chiudere il mese con una cifra più bassa."))
        form.root.geLabeledField("Nota (facoltativa)", form.note)
        confirmDialog(if (existing == null) "Paga ${person.name}" else "Modifica pagamento",
            "Mese di " + MonthlyPay.label(period) + ". Viene registrata un'uscita in Spese.", form) { entry, reason ->
            FinanceStore(applicationContext).use { finance ->
                MonthlyPay.savePayment(finance, person, period, entry.cents, entry.note, entry.date, settled,
                    CollaboratorPolicy.category(person), existing, reason)
            }
        }
    }

    private fun chooseWork(row: Row) {
        val open = row.works.filter { it.remainingCents > 0 }.sortedBy { it.accrual.periodStart }
        if (open.size == 1) { workPayment(row.person, open.first()); return }
        MaterialAlertDialogBuilder(this).setTitle("Quale lavoro paghi?")
            .setItems(open.map { it.accrual.description + "\nRestano " + money(it.remainingCents) }.toTypedArray()) { _, index ->
                workPayment(row.person, open[index])
            }.setNegativeButton("Annulla", null).show()
    }

    private fun workPayment(person: PersonnelRecord, work: PieceworkPay.Work) {
        val form = paymentForm(work.remainingCents, "", LocalDate.now())
        form.root.geLabeledField("Nota (facoltativa)", form.note)
        // One identifier for the whole form: confirming twice cannot pay twice.
        val paymentId = java.util.UUID.randomUUID().toString()
        confirmDialog("Paga ${person.name}", work.accrual.description + ". Restano " + money(work.remainingCents) +
            ": per un acconto scrivi una cifra più bassa. Viene registrata anche l'uscita in Spese.", form) { entry, reason ->
            PieceworkPay.pay(applicationContext, person, work.accrual, entry.cents, entry.date, entry.note, paymentId, reason)
        }
    }

    /** Square metres done (or a job at a fixed price): it creates what is owed, not a payment. */
    private fun newWork(data: Snapshot, person: PersonnelRecord, profile: PersonnelPayDefault) {
        val square = profile.type == PersonnelPayType.SQUARE_METRE
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(GeSpace.LG), dp(GeSpace.SM), dp(GeSpace.LG), 0)
        }
        val quantity = moneyInput(null)
        val rate = moneyInput(profile.rateCents)
        val note = EditText(this).apply { applyGe360Input() }
        val preview = geSignatureText("", GeType.H3, true)
        var workDate = LocalDate.now()
        var job: JobsiteRecord? = null
        fun total(): Long? = runCatching {
            PersonnelPayRules.amount(profile.type, requireNotNull(MoneyInput.cents(rate.text.toString())),
                if (square) SquareMetres.parse(quantity.text.toString()) else null)
        }.getOrNull()
        fun update() {
            preview.text = total()?.let { "Totale: " + money(it) } ?: if (square) "Scrivi i m², per esempio 42,5" else "Scrivi l'importo"
        }
        if (square) { root.geLabeledField("Metri quadri fatti", quantity); watch(quantity) { update() } }
        root.geLabeledField(if (square) "Prezzo al m² in euro" else "Importo del lavoro in euro", rate)
        watch(rate) { update() }
        root.addView(preview)
        update()
        root.geLabeledField("Lavoro, es. posa piastrelle bagno", note)
        val picker = geSecondaryButton("Cantiere: nessuno") {}
        picker.setOnClickListener {
            geSearchChoice("Cantiere", listOf("Nessun cantiere") + data.jobs.map { it.code + " · " + it.displayTitle() },
                data.jobs.indexOfFirst { it.ge360Id == job?.ge360Id } + 1, fixedCount = 1) { index ->
                job = data.jobs.getOrNull(index - 1)
                picker.text = "Cantiere: " + (job?.displayTitle() ?: "nessuno")
            }
        }
        root.addView(picker)
        root.addView(dateButton("Fatto il ", workDate) { workDate = it })
        val dialog = MaterialAlertDialogBuilder(this).setTitle((if (square) "Metri fatti da " else "Lavoro di ") + person.name)
            .setMessage("Segna quanto gli devi. Il pagamento lo registri dopo con Paga.")
            .setView(ScrollView(this).apply { addView(root) })
            .setNegativeButton("Annulla", null).setPositiveButton("Registra", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (total() == null) { (if (square) quantity else rate).error = "Controlla metri e prezzo"; return@setOnClickListener }
                if (note.text.isBlank()) { note.error = "Scrivi che lavoro è"; return@setOnClickListener }
                if (workDate.isAfter(LocalDate.now())) { toast("La data del lavoro è nel futuro"); return@setOnClickListener }
                if (busy) return@setOnClickListener
                val built = runCatching {
                    val cents = requireNotNull(MoneyInput.cents(rate.text.toString()))
                    PieceworkPay.build(person.ge360Id, profile.type, cents, if (square) SquareMetres.parse(quantity.text.toString()) else null,
                        note.text.toString(), job?.ge360Id.orEmpty(), workDate, money(cents))
                }.getOrElse { toast(it.message ?: "Lavoro non valido"); return@setOnClickListener }
                busy = true
                val app = applicationContext
                geLoad(work = { CompensationStore(app).use { it.saveConfirmedAccrual(built.first, built.second) } }) { result ->
                    busy = false
                    result.onSuccess { dialog.dismiss(); toast("Da pagare: " + money(built.second.amountCents)); reload() }
                        .onFailure { toast(it.message ?: "Lavoro non registrato") }
                }
            }
        }
        dialog.show()
    }

    private fun weeklyPayment(person: PersonnelRecord, monday: LocalDate, cents: Long, existing: FinanceRecord?) {
        val form = paymentForm(cents, existing?.let { SlobodanWeeklyPay.userNote(it) }.orEmpty(),
            existing?.let { parse(it.date) } ?: LocalDate.now())
        form.root.geLabeledField("Nota (facoltativa)", form.note)
        confirmDialog(if (existing == null) "Paga ${person.name}" else "Modifica pagamento",
            "Settimana " + SlobodanWeeklyPay.periodLabel(monday) + ". Viene registrata un'uscita in Spese.", form) { entry, reason ->
            val app = applicationContext
            CompensationStore(app).use { ledger ->
                require(!PersonnelPayRules.weeklyExists(person.ge360Id, monday, ledger.agreements(), ledger.accruals())) {
                    "Settimana già in Compensi: registra lì il pagamento"
                }
            }
            FinanceStore(app).use { finance ->
                SlobodanWeeklyPay.savePayment(finance, person, EconomicEngine.euroDouble(entry.cents), entry.note,
                    entry.date, monday, existing, reason)
            }
        }
    }

    private fun externalPayment(data: Snapshot, person: PersonnelRecord, existing: FinanceRecord?) {
        val form = paymentForm(existing?.let { EconomicEngine.cents(it.amount) },
            existing?.let { ExternalCollaboratorLedger.userNote(it, person) }.orEmpty(), existing?.let { parse(it.date) } ?: LocalDate.now())
        var job = data.jobs.firstOrNull { it.ge360Id == existing?.jobsiteId }
        // An archived jobsite is no longer selectable but must not be lost while editing.
        val keepsArchived = existing != null && existing.jobsiteId.isNotBlank() && job == null
        var changed = false
        val picker = geSecondaryButton("Cantiere: " + (job?.displayTitle() ?: existing?.jobsiteTitle?.takeIf { keepsArchived } ?: "nessuno")) {}
        picker.setOnClickListener {
            geSearchChoice("Cantiere", listOf("Nessun cantiere") + data.jobs.map { it.code + " · " + it.displayTitle() },
                data.jobs.indexOfFirst { it.ge360Id == job?.ge360Id } + 1, fixedCount = 1) { index ->
                changed = true
                job = data.jobs.getOrNull(index - 1)
                picker.text = "Cantiere: " + (job?.displayTitle() ?: "nessuno")
            }
        }
        form.root.addView(picker)
        form.root.geLabeledField("Nota, es. acconto impianto bagno", form.note)
        confirmDialog(if (existing == null) "Paga ${person.name}" else "Modifica pagamento",
            ExternalCollaboratorLedger.trade(person) + ". Viene registrata un'uscita in Spese.", form) { entry, reason ->
            FinanceStore(applicationContext).use { finance ->
                ExternalCollaboratorLedger.savePayment(finance, person, EconomicEngine.euroDouble(entry.cents), job, entry.note,
                    entry.date, existing, keepJobsite = keepsArchived && !changed, duplicateReason = reason)
            }
        }
    }

    /** [save] runs off the main thread; the form closes only after a confirmed write. */
    private fun confirmDialog(title: String, message: String, form: Form, save: (Entry, String?) -> Unit) {
        val dialog = MaterialAlertDialogBuilder(this).setTitle(title).setMessage(message)
            .setView(ScrollView(this).apply { addView(form.root) })
            .setNegativeButton("Annulla", null).setPositiveButton("Registra", null).create()
        fun attempt(reason: String?) {
            val cents = MoneyInput.cents(form.amount.text.toString())
            if (cents == null || cents <= 0) { form.amount.error = "Importo non valido"; return }
            if (form.date.isAfter(LocalDate.now())) { toast("La data del pagamento è nel futuro"); return }
            if (busy) return
            busy = true
            val entry = Entry(cents, form.note.text.toString(), form.date)
            geLoad(work = { save(entry, reason) }) { result ->
                busy = false
                val error = result.exceptionOrNull()
                when {
                    error == null -> { dialog.dismiss(); toast("Registrato · " + money(cents)); reload() }
                    error is PossibleDuplicateExpense -> MaterialAlertDialogBuilder(this).setTitle("Pagamento già presente?")
                        .setMessage("In Spese c'è già un'uscita con stessa data, importo, categoria e cantiere. Può essere un'altra persona, oppure lo stesso pagamento.")
                        .setNegativeButton("Controllo prima", null)
                        .setPositiveButton("È un altro pagamento") { _, _ -> attempt("Pagamento distinto confermato da Collaboratori") }.show()
                    else -> toast(error.message ?: "Pagamento non registrato")
                }
            }
        }
        dialog.setOnShowListener { dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { attempt(null) } }
        dialog.show()
    }

    private fun editPerson(existing: PersonnelRecord?, external: Boolean, row: Row?) {
        val before = row?.profile
        // Slobodan's weekly pay existed before the profiles: show it as it is.
        var payType: PersonnelPayType? = before?.type ?: PersonnelPayType.WEEKLY.takeIf { row?.weeks?.isNotEmpty() == true }
        val rate = moneyInput(before?.rateCents ?: row?.weeks?.lastOrNull()?.cents)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(GeSpace.LG), dp(GeSpace.SM), dp(GeSpace.LG), 0)
        }
        fun input(value: String, type: Int = InputType.TYPE_CLASS_TEXT) = EditText(this).apply {
            applyGe360Input(); isSingleLine = true; inputType = type; setText(value)
        }
        val externalCheck = CheckBox(this).apply { text = "Esterno (artigiano, subappalto, fornitore)"; isChecked = external }
        val name = input(existing?.name.orEmpty(), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        val trade = input(existing?.let { if (ExternalCollaboratorLedger.isExternal(it)) ExternalCollaboratorLedger.trade(it) else it.role }.orEmpty())
        val phone = input(existing?.phone.orEmpty(), InputType.TYPE_CLASS_PHONE)
        val note = EditText(this).apply { applyGe360Input(); setText(existing?.note.orEmpty()) }
        val active = CheckBox(this).apply { text = "Attivo"; isChecked = existing?.active ?: true }
        root.addView(externalCheck)
        root.geLabeledField("Nome o azienda", name)
        root.geLabeledField("Mestiere, es. piastrellista", trade)
        val rateHint = text("")
        fun showPay() {
            rate.visibility = if (payType == null) View.GONE else View.VISIBLE
            rateHint.text = payType?.let { payHint(it) } ?: "Scegli come lo paghi: l'app ti ricorda le paghe e tiene il conto."
        }
        val typeButton = geSecondaryButton("Come lo paghi: " + (payType?.label ?: "da scegliere")) {}
        typeButton.setOnClickListener {
            val types = PersonnelPayType.values().toList()
            MaterialAlertDialogBuilder(this).setTitle("Come lo paghi?")
                .setSingleChoiceItems(types.map { it.label }.toTypedArray(), types.indexOf(payType)) { choice, index ->
                    // A weekly amount is never a good price per square metre: do not carry it over.
                    if (payType != types[index]) rate.setText("")
                    payType = types[index]
                    typeButton.text = "Come lo paghi: " + types[index].label
                    showPay()
                    choice.dismiss()
                }.setNegativeButton("Annulla", null).show()
        }
        root.addView(typeButton)
        root.addView(rateHint)
        root.addView(rate)
        showPay()
        root.geLabeledField("Telefono", phone)
        root.geLabeledField("Note", note)
        root.addView(active)
        val dialog = MaterialAlertDialogBuilder(this).setTitle(if (existing == null) "Nuovo collaboratore" else "Modifica collaboratore")
            .setView(ScrollView(this).apply { addView(root) })
            .setNegativeButton("Annulla", null).setPositiveButton("Salva", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val newName = name.text.toString().trim()
                val newTrade = trade.text.toString().trim()
                if (newName.isBlank()) { name.error = "Scrivi il nome"; return@setOnClickListener }
                if (externalCheck.isChecked && newTrade.isBlank()) { trade.error = "Indica il mestiere"; return@setOnClickListener }
                val chosenType = payType
                val cents = MoneyInput.cents(rate.text.toString()) ?: 0L
                if (chosenType != null && cents <= 0) { rate.error = "Importo non valido"; return@setOnClickListener }
                if (busy) return@setOnClickListener
                busy = true
                val app = applicationContext
                val isExternal = externalCheck.isChecked
                val newPhone = phone.text.toString().trim()
                val newNote = note.text.toString().trim()
                val isActive = active.isChecked
                geLoad(work = {
                    DailyStore(app).use { daily ->
                        val people = daily.personnel(false)
                        require(!CollaboratorPolicy.nameTaken(newName, existing?.ge360Id.orEmpty(), people)) {
                            "Esiste già una persona con questo nome"
                        }
                        val current = existing?.let { old ->
                            val fresh = people.firstOrNull { it.ge360Id == old.ge360Id } ?: error("Persona non più presente")
                            check(fresh.updatedAt == old.updatedAt) { "Scheda cambiata nel frattempo: riaprila" }
                            fresh
                        } ?: PersonnelRecord()
                        // The hourly cost is set in Giornata and must survive this form.
                        val saved = current.copy(name = newName,
                            role = if (isExternal) ExternalCollaboratorLedger.roleFor(newTrade) else newTrade.ifBlank { "Collaboratore" },
                            phone = newPhone, note = newNote, active = isActive)
                        CompensationStore(app).use { ledger ->
                            val stored = PersonnelPayRules.current(ledger.agreements(), existing?.ge360Id.orEmpty())
                            require(stored == before) { "Paga cambiata nel frattempo: riapri la scheda" }
                            daily.savePersonnel(saved)
                            if (chosenType != null && (stored?.type != chosenType || stored?.rateCents != cents)) ledger.savePayDefault(stored,
                                PersonnelPayDefault(saved.ge360Id, chosenType, cents, maxOf(System.currentTimeMillis(), (stored?.revision ?: 0L) + 1)))
                        }
                    }
                }) { result ->
                    busy = false
                    result.onSuccess { dialog.dismiss(); toast("Salvato"); reload() }
                        .onFailure { toast(it.message ?: "Scheda non salvata") }
                }
            }
        }
        dialog.show()
    }

    private fun write(done: String, action: () -> Unit) {
        if (busy) return
        busy = true
        geLoad(work = action) { result ->
            busy = false
            toast(if (result.isSuccess) done else result.exceptionOrNull()?.message ?: "Modifica non salvata")
            reload()
        }
    }

    // ---- Small helpers ----------------------------------------------------

    private fun openCompensation(person: String) = startActivity(Intent(this, CompensationActivity::class.java)
        .putExtra(CompensationActivity.EXTRA_PERSON_ID, person))

    private fun dial(phone: String) = launchApp(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(phone))), "Telefono non disponibile")

    private fun whatsapp(phone: String) {
        val digits = PhoneNumberUtils.normalizeNumber(phone) ?: ""
        val number = when {
            digits.startsWith("+") -> digits.drop(1)
            digits.startsWith("00") -> digits.drop(2)
            digits.startsWith("3") && digits.length in 9..10 -> "39$digits"
            else -> digits
        }
        launchApp(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$number")), "WhatsApp non disponibile")
    }

    private fun launchApp(intent: Intent, failure: String) {
        runCatching { startActivity(intent) }.onFailure { toast(failure) }
    }

    private fun askNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && !ActivityCompat.shouldShowRequestPermissionRationale(this, Manifest.permission.POST_NOTIFICATIONS) &&
            getPreferences(MODE_PRIVATE).getBoolean("asked_notifications", false)) {
            // Android no longer shows the question after two refusals: open the app settings.
            launchApp(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName), "Impostazioni non disponibili")
            return
        }
        getPreferences(MODE_PRIVATE).edit().putBoolean("asked_notifications", true).apply()
        if (Build.VERSION.SDK_INT >= 33)
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
    }

    private fun notificationsGranted(): Boolean = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** Short buttons side by side; with enlarged text they stack instead of being cut. */
    private fun compact(vararg buttons: MaterialButton): LinearLayout = LinearLayout(this).apply {
        val stacked = resources.configuration.fontScale > 1.25f && buttons.size > 1
        orientation = if (stacked) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        setPadding(0, dp(GeSpace.SM), 0, 0)
        buttons.forEachIndexed { index, button ->
            button.minWidth = 0
            button.minimumWidth = 0
            button.setPadding(dp(GeSpace.XS), 0, dp(GeSpace.XS), 0)
            addView(button, LinearLayout.LayoutParams(if (stacked) -1 else 0, -2, if (stacked) 0f else 1f).apply {
                if (index > 0) { if (stacked) topMargin = dp(GeSpace.XS) else marginStart = dp(GeSpace.SM) }
            })
        }
    }

    private fun payText(profile: PersonnelPayDefault): String = profile.type.label + " · " + money(profile.rateCents) + when (profile.type) {
        PersonnelPayType.SQUARE_METRE -> "/m²"
        PersonnelPayType.MONTHLY -> "/mese"
        else -> ""
    }

    private fun payHint(type: PersonnelPayType): String = when (type) {
        PersonnelPayType.WEEKLY -> "Euro a settimana. Promemoria il sabato sera."
        PersonnelPayType.MONTHLY -> "Euro al mese. Promemoria l'ultimo giorno del mese; puoi dare acconti."
        PersonnelPayType.SQUARE_METRE -> "Euro al m². Segni i metri fatti e l'app calcola quanto gli devi."
        PersonnelPayType.BODY -> "Importo abituale per lavoro, modificabile ogni volta."
    }

    private fun jobTitle(data: Snapshot, uuid: String): String = when {
        uuid.isBlank() -> ""
        else -> data.jobs.firstOrNull { it.ge360Id == uuid }?.displayTitle() ?: "Cantiere archiviato"
    }

    private fun settled(value: String): TextView = geSignatureText(value, GeType.BODY_SM, true).apply { setTextColor(Ge360Brand.Success) }
    private fun text(value: String): TextView = geSignatureText(value, GeType.BODY_SM)
    private fun attention(value: String): TextView = geSignatureText(value, GeType.BODY_SM, true).apply { setTextColor(Ge360Brand.Danger) }
    private fun spaced() = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.SM) }
    private fun money(cents: Long): String = NumberFormat.getCurrencyInstance(Locale.ITALY).format(java.math.BigDecimal.valueOf(cents, 2))
    private fun parse(value: String): LocalDate? = runCatching { LocalDate.parse(value) }.getOrNull()
    private fun date(value: String): String = parse(value)?.format(day) ?: value
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    companion object {
        private const val REQUEST_NOTIFICATIONS = 55021
        private const val MAX_PAYMENTS = 24
        private const val MAX_WORKS = 12
        private const val WEEKS_SHOWN = 8
    }
}
