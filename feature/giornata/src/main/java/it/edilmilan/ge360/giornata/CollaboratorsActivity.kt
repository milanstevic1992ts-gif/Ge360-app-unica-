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
        val weeks: List<WeeklyPayReader.Week>, val ledgerDueCents: Long, val payments: List<FinanceRecord>
    )
    private data class Snapshot(val rows: List<Row>, val jobs: List<JobsiteRecord>, val paidThisMonthCents: Long)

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
        openPerson = savedInstanceState?.getString("person").orEmpty()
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
        val due = accruals.filter { it.status == CompensationAccrualStatus.CONFIRMED }
            .groupBy { owners[it.agreementGe360Id].orEmpty() }
            .mapValues { (_, rows) -> rows.sumOf { ledger.balance(it).remainingCents } }
        val plans = daily.assignments(monday, monday.plusDays(6)).groupBy { it.personnelId }
        val expenses = finance.all().filter { it.type == FinanceType.EXPENSE }
        val rows = daily.personnel(false).map { person ->
            val external = ExternalCollaboratorLedger.isExternal(person)
            val profile = PersonnelPayRules.current(agreements, person.ge360Id)
            val payments = expenses.filter {
                if (external) ExternalCollaboratorLedger.ownedBy(it, person) else SlobodanWeeklyPay.ownedBy(it, person)
            }.sortedWith(compareByDescending<FinanceRecord> { it.date }.thenByDescending { it.updatedAt })
            val current = WeeklyPayReader.week(person, monday, finance, ledger, agreements, accruals)
            // A missing week disappears on Monday: keep the last one visible until it is settled.
            val previous = WeeklyPayReader.week(person, monday.minusWeeks(1), finance, ledger, agreements, accruals)
                ?.takeIf { it.state != WeekPayState.PAID && (it.state == WeekPayState.LEDGER_DUE || payments.isNotEmpty()) }
            val own = plans[person.ge360Id].orEmpty()
            Row(person, external,
                when {
                    external -> ExternalCollaboratorLedger.trade(person)
                    profile != null -> profile.type.label + " · " + money(profile.rateCents) +
                        if (profile.type == PersonnelPayType.SQUARE_METRE) "/m²" else ""
                    current != null -> "Fisso settimanale · " + money(current.cents)
                    person.hourlyRate > 0.0 -> money(EconomicEngine.cents(person.hourlyRate)) + "/h"
                    else -> "Paga da impostare"
                },
                daily.sessionsForPersonnel(person, monday, monday.plusDays(6)).sumOf { it.durationMinutes() },
                own.sumOf { it.plannedMinutes.toLong() },
                own.filter { it.workDate == today.toString() }.map { it.jobsiteTitle.ifBlank { it.jobsiteCode } }.distinct(),
                daily.runningSessionForPersonnel(person.ge360Id, person.name)?.jobsiteTitle.orEmpty(),
                listOfNotNull(previous, current), due[person.ge360Id] ?: 0L, payments)
        }
        val month = today.toString().take(7)
        val paid = expenses.filter { it.date.startsWith(month) &&
            it.category in setOf(SlobodanWeeklyPay.CATEGORY, ExternalCollaboratorLedger.CATEGORY) }
            .fold(0L) { total, row -> Math.addExact(total, EconomicEngine.cents(row.amount)) }
        return Snapshot(rows, jobs.list().filter { it.status != JobsiteStore.STATUS_ARCHIVED }, paid)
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
        val openWeeks = active.sumOf { row -> row.weeks.count { it.state == WeekPayState.DUE } }
        val ledgerDue = active.fold(0L) { total, row -> Math.addExact(total, row.ledgerDueCents) }
        body.addView(geSectionCard { box ->
            box.addView(geSignatureText("Pagati questo mese: " + money(data.paidThisMonthCents), GeType.H2, true))
            box.addView(text("Uscite registrate in Spese, interni ed esterni"))
            if (openWeeks > 0) box.addView(attention(if (openWeeks == 1) "1 settimana da registrare" else "$openWeeks settimane da registrare"))
            if (ledgerDue > 0) box.addView(attention("Da saldare in Compensi: " + money(ledgerDue)))
        })
        body.addView(compact(
            gePrimaryButton("+ Aggiungi") { editPerson(null, filter == CollaboratorFilter.EXTERNAL) },
            geSecondaryButton("Paghe e cottimi") { openCompensation("") }))
        if (active.any { it.weeks.isNotEmpty() } && !notificationsGranted())
            body.addView(geSecondaryButton("Attiva il promemoria del sabato") { askNotifications() }, spaced())

        val visible = data.rows.filter { CollaboratorPolicy.matches(filter, it.person, search.text.toString()) }
        if (visible.isEmpty()) body.addView(geEmptyState("Nessun collaboratore",
            if (search.text.isNotBlank()) "Nessun risultato per questa ricerca." else "Tocca + Aggiungi per inserire una persona o un artigiano."))
        // Whoever still has something to settle comes first.
        visible.sortedWith(compareByDescending<Row> { row -> row.weeks.any { it.state != WeekPayState.PAID } || row.ledgerDueCents > 0 }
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
            if (person.active) buttons += payButton(data, row)
            if (person.phone.isNotBlank()) buttons += geSecondaryButton("Chiama") { dial(person.phone) }
            buttons += geSecondaryButton("Scheda") { showPerson(person.ge360Id) }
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
                WeekPayState.PAID -> box.addView(geSignatureText("$label: pagata", GeType.BODY_SM, true).apply { setTextColor(Ge360Brand.Success) })
                WeekPayState.DUE -> box.addView(attention("$label: da registrare · " + money(week.cents)))
                WeekPayState.LEDGER_DUE -> box.addView(attention("$label: da saldare in Compensi"))
            }
        }
        if (row.ledgerDueCents > 0) box.addView(attention("Residuo in Compensi: " + money(row.ledgerDueCents)))
        if (row.external) row.payments.firstOrNull()?.let {
            box.addView(text("Ultimo pagamento: " + money(EconomicEngine.cents(it.amount)) + " · " + date(it.date)))
        }
    }

    private fun payButton(data: Snapshot, row: Row): MaterialButton {
        val week = row.weeks.firstOrNull { it.state == WeekPayState.DUE }
        return when {
            row.external -> gePrimaryButton("Paga") { externalPayment(data, row.person, null) }
            week != null -> gePrimaryButton("Paga") { weeklyPayment(row.person, week.monday, week.cents, null) }
            else -> geSecondaryButton("Compensi") { openCompensation(row.person.ge360Id) }
        }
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
            if (person.active) box.addView(compact(payButton(data, row)))
            if (person.phone.isNotBlank()) box.addView(compact(
                geSecondaryButton("Chiama") { dial(person.phone) }, geSecondaryButton("WhatsApp") { whatsapp(person.phone) }))
            box.addView(compact(
                geSecondaryButton("Modifica") { editPerson(person, row.external) },
                geSecondaryButton("Paghe e cottimi") { openCompensation(person.ge360Id) }))
        })
        body.addView(geSectionLabel("Pagamenti rapidi registrati in Spese · ${row.payments.size}"))
        if (row.payments.isEmpty()) body.addView(text("Nessun pagamento rapido. Maturati e acconti sono in Paghe e cottimi."))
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

    private fun paymentActions(data: Snapshot, row: Row, payment: FinanceRecord) {
        val monday = SlobodanWeeklyPay.weekOf(payment)
        if (!row.external) {
            // A weekly payment keeps its own identity: it is corrected, not deleted and recreated.
            if (monday == null) toast("Pagamento modificabile da Spese")
            else weeklyPayment(row.person, monday, EconomicEngine.cents(payment.amount), payment)
            return
        }
        MaterialAlertDialogBuilder(this).setTitle(money(EconomicEngine.cents(payment.amount)) + " · " + date(payment.date))
            .setItems(arrayOf("Modifica", "Elimina")) { _, index ->
                if (index == 0) externalPayment(data, row.person, payment)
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
        // The numeric keyboard offers a comma or a dot depending on the phone: accept both.
        val amount = EditText(this).apply {
            applyGe360Input()
            isSingleLine = true
            keyListener = android.text.method.DigitsKeyListener.getInstance("0123456789.,")
            setRawInputType(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
            cents?.let { setText(MoneyInput.format(it)) }
        }
        val preview = text("")
        fun update() {
            val value = MoneyInput.cents(amount.text.toString())
            preview.text = if (value == null || value <= 0) "Scrivi l'importo, per esempio 550 oppure 1.250,50" else "Importo: " + money(value)
        }
        amount.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = update()
            override fun afterTextChanged(s: Editable?) = Unit
        })
        update()
        val noteInput = EditText(this).apply { applyGe360Input(); setText(note) }
        val form = Form(root, amount, noteInput, initialDate)
        root.geLabeledField("Importo in euro", amount)
        root.addView(preview)
        val dateButton = geSecondaryButton("Pagato il " + initialDate.format(day)) {}
        dateButton.setOnClickListener {
            DatePickerDialog(this, { _, y, m, d ->
                form.date = LocalDate.of(y, m + 1, d)
                dateButton.text = "Pagato il " + form.date.format(day)
            }, form.date.year, form.date.monthValue - 1, form.date.dayOfMonth).show()
        }
        root.addView(dateButton)
        return form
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

    private fun editPerson(existing: PersonnelRecord?, external: Boolean) {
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
                        SlobodanWeeklyPay.keepWeeklyPayOnRename(app, current, newName)
                        // The hourly cost is set in Giornata and must survive this form.
                        daily.savePersonnel(current.copy(name = newName,
                            role = if (isExternal) ExternalCollaboratorLedger.roleFor(newTrade) else newTrade.ifBlank { "Collaboratore" },
                            phone = newPhone, note = newNote, active = isActive))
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
    }
}
