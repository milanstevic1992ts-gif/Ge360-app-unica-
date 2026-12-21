package it.edilmilan.ge360

import android.app.DatePickerDialog
import android.os.Bundle
import android.view.View
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import it.edilmilan.ge360.agenda.AgendaEntry
import it.edilmilan.ge360.agenda.AgendaReminderScheduler
import it.edilmilan.ge360.agenda.AgendaStore
import it.edilmilan.ge360.attrezzi.ResourceKind
import it.edilmilan.ge360.attrezzi.ResourceRequest
import it.edilmilan.ge360.attrezzi.ToolsStore
import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.centrocantiere.JobsiteWorkflowStore
import it.edilmilan.ge360.centrocantiere.OperationsWorkflowPolicy
import it.edilmilan.ge360.centrocantiere.WorkflowTemplates
import it.edilmilan.ge360.core.common.ui.BaseGeActivity
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import it.edilmilan.ge360.core.common.ui.GeRadius
import it.edilmilan.ge360.core.common.ui.GeSpace
import it.edilmilan.ge360.core.common.ui.GeTone
import it.edilmilan.ge360.core.common.ui.GeTouch
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.brandRounded
import it.edilmilan.ge360.core.common.ui.gePageTitle
import it.edilmilan.ge360.core.common.ui.dp
import it.edilmilan.ge360.core.common.ui.geFilterRow
import it.edilmilan.ge360.core.common.ui.geHeroCard
import it.edilmilan.ge360.core.common.ui.geInput
import it.edilmilan.ge360.core.common.ui.geIsAlive
import it.edilmilan.ge360.core.common.ui.geLabeledField
import it.edilmilan.ge360.core.common.ui.geLoad
import it.edilmilan.ge360.core.common.ui.gePrimaryButton
import it.edilmilan.ge360.core.common.ui.geScreen
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import it.edilmilan.ge360.core.common.ui.geSectionCard
import it.edilmilan.ge360.core.common.ui.geSectionLabel
import it.edilmilan.ge360.core.common.ui.geSignatureText
import it.edilmilan.ge360.core.common.ui.geStatusRow
import it.edilmilan.ge360.giornata.DailyStore
import it.edilmilan.ge360.preventivi.AgreedPrice
import it.edilmilan.ge360.preventivi.EstimateLifecycleStore
import it.edilmilan.ge360.preventivi.recalculateEstimate
import it.edilmilan.ge360.preventivi.EstimateRecord
import it.edilmilan.ge360.preventivi.EstimateStatuses
import it.edilmilan.ge360.preventivi.EstimateStore
import it.edilmilan.ge360.preventivi.SimpleEstimatePricing
import java.text.NumberFormat
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Passo 1b — "Preventivo accettato": in un solo gesto accetta e congela il
 * preventivo, crea (o programma) il cantiere, carica la checklist delle fasi,
 * mette i materiali da comprare e i promemoria in agenda.
 *
 * L'ordine conta: un preventivo accettato e' congelato e non si puo' piu'
 * collegare a un cantiere, quindi prima si crea il cantiere e si collega, poi
 * si accetta. Disegno: Figma, "P1·4 Preventivo accettato → crea cantiere".
 */
class EstimateAcceptedActivity : BaseGeActivity() {
    private val zone: ZoneId = ZoneId.of("Europe/Rome")
    private val dayLabel = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ITALIAN)
    private lateinit var estimate: EstimateRecord
    private var items: List<AcceptedJobPlanner.Item> = emptyList()
    private var start: LocalDate = LocalDate.now()
    private var team: List<String> = emptyList()
    private val chosenTeam = linkedSetOf<String>()
    private var busy = false
    /** Prezzo concordato diverso dal totale del preventivo (vuoto = quello del preventivo). */
    private var agreedOther = false
    private var agreedText = ""
    /** Le tre rate del preventivo come SAL del cantiere. */
    private var withRates = true
    private lateinit var hero: it.edilmilan.ge360.core.common.ui.GeHeroCard
    private lateinit var priceBox: LinearLayout

    private lateinit var durationTitle: TextView
    private lateinit var durationDetail: TextView
    private lateinit var phasesBox: LinearLayout
    private lateinit var materialsBox: LinearLayout
    private lateinit var ratesBox: LinearLayout
    private lateinit var createButton: com.google.android.material.button.MaterialButton

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getStringExtra(EXTRA_ESTIMATE_ID).orEmpty()
        val loaded = runCatching { EstimateStore(this).use { it.getByGe360Id(id) } }.getOrNull()
        if (loaded == null) { toast("Preventivo non trovato"); finish(); return }
        if (loaded.status == EstimateStatuses.ACCEPTED || runCatching { EstimateLifecycleStore(this).use { it.isLocked(loaded.ge360Id) } }.getOrDefault(false)) {
            toast("Preventivo gia' accettato"); finish(); return
        }
        estimate = loaded
        items = planItems(loaded)
        start = AcceptedJobPlanner.nextMonday(LocalDate.now(zone))
        team = runCatching { DailyStore(this).use { store -> store.personnel(activeOnly = true).map { it.name }.filter { it.isNotBlank() } } }
            .getOrDefault(emptyList())
        setContentView(buildScreen())
        renderPlan()
    }

    private fun planItems(record: EstimateRecord): List<AcceptedJobPlanner.Item> =
        record.items.filter { it.included && !it.optional }.map { item ->
            AcceptedJobPlanner.Item(WorkflowTemplates.fromEstimateItem(item).phase,
                listOf(item.name, item.description, item.category).joinToString(" "), item.quantity, item.unit)
        }

    /** Tornando da «Modifica lavorazioni» il preventivo puo' essere cambiato: si rilegge. */
    override fun onResume() {
        super.onResume()
        if (!::estimate.isInitialized || !::hero.isInitialized) return
        val fresh = runCatching { EstimateStore(this).use { it.getByGe360Id(estimate.ge360Id) } }.getOrNull() ?: return
        if (fresh.updatedAt == estimate.updatedAt && fresh.items.size == estimate.items.size) return
        estimate = fresh
        items = planItems(fresh)
        renderHero()
        renderPrice()
        renderPlan()
    }

    private fun renderHero() {
        hero.show("✓ Accettato", estimate.title.ifBlank { estimate.workType.ifBlank { "Lavori" } },
            euro(agreedValue() ?: estimate.finalTotal),
            listOf(estimate.clientName, estimate.number, if (agreedValue() != null) "prezzo concordato" else "")
                .filter { it.isNotBlank() }.joinToString(" · "))
        hero.action.visibility = View.GONE
        renderRates()
    }

    /** Importi e date previste delle rate, con il prezzo concordato se c'e'. */
    private fun renderRates() {
        if (!::ratesBox.isInitialized) return
        ratesBox.removeAllViews()
        val plan = AcceptedJobPlanner.plan(items, start)
        val rates = PaymentRatesSync.rates(estimate.copy(finalTotal = agreedValue() ?: estimate.finalTotal), start, plan.workingDays)
        if (rates.isEmpty()) {
            ratesBox.addView(geSignatureText("Rate non disponibili: manca il totale del preventivo.", GeType.BODY_SM))
            return
        }
        rates.forEach { rate ->
            ratesBox.addView(geStatusRow(rate.title, (if (rate.threshold == 100) "Alla consegna" else "Al ${rate.threshold}% dei lavori") +
                " · prevista " + rate.due.format(dayLabel), LiveRules.euro(rate.cents) + " + IVA",
                if (withRates) GeTone.ACCENT else GeTone.NEUTRAL))
        }
        ratesBox.addView(CheckBox(this).apply {
            text = "Crea le tre rate e avvisami quando posso chiederle"
            minHeight = dp(GeTouch.MINIMUM)
            isChecked = withRates
            setOnCheckedChangeListener { _, on -> withRates = on; renderRates() }
        })
    }

    /** Il prezzo concordato scritto, se e' "altro prezzo" ed e' valido. */
    private fun agreedValue(): Double? = if (!agreedOther) null
        else SimpleEstimatePricing.parseNumber(agreedText)?.takeIf { it > 0.0 }

    /** Figma: «Prezzo concordato» o «Altro prezzo», e «Modifica lavorazioni». */
    private fun renderPrice() {
        priceBox.removeAllViews()
        priceBox.addView(geSectionLabel("Prezzo"))
        priceBox.addView(geStatusRow("Prezzo del preventivo", "Il cliente accetta il totale com'è",
            euro(estimate.finalTotal), if (!agreedOther) GeTone.SUCCESS else GeTone.NEUTRAL) {
            agreedOther = false; renderPrice(); renderHero()
        })
        priceBox.addView(geStatusRow("Altro prezzo concordato", "Sconto o accordo a voce: cambia solo il totale",
            if (agreedOther) "✓" else "", if (agreedOther) GeTone.SUCCESS else GeTone.NEUTRAL) {
            agreedOther = true; renderPrice(); renderHero()
        })
        if (agreedOther) {
            val input = geInput(hint = "Totale concordato in €", inputType = android.text.InputType.TYPE_CLASS_NUMBER or
                android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL, initial = agreedText).apply {
                addTextChangedListener(object : android.text.TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                    override fun afterTextChanged(e: android.text.Editable?) { agreedText = e?.toString().orEmpty(); renderHero() }
                })
            }
            priceBox.geLabeledField("Totale concordato", input)
            priceBox.addView(geSignatureText("Le lavorazioni restano quelle; la differenza va come arrotondamento del preventivo.",
                GeType.BODY_SM).apply { setTextColor(Ge360Brand.TextSecondary) })
        }
        priceBox.addView(geSecondaryButton("Modifica lavorazioni") {
            startActivity(android.content.Intent().setClassName(packageName, "it.edilmilan.ge360.preventivi.EstimatesActivity")
                .putExtra("ge360_estimate_id", estimate.ge360Id))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.SM) })
    }

    private fun buildScreen(): View {
        val root = geScreen()
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(GeSpace.XXL))
        }
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        body.addView(gePageTitle(listOf(estimate.clientName, estimate.number).filter { it.isNotBlank() }
            .joinToString(" · ").uppercase(Locale.ITALIAN), "Preventivo accettato") { finish() })

        // Card scura: cosa e' stato accettato e per quanto.
        hero = geHeroCard()
        renderHero()
        body.addView(hero.root)

        // Prezzo: quello del preventivo o un altro concordato; e si possono ritoccare le lavorazioni.
        priceBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(priceBox)
        renderPrice()

        // Quando partiamo e chi c'e'.
        val mondays = listOf(start, start.plusWeeks(1))
        val labels = mondays.map { it.format(dayLabel) } + "Altra data…"
        durationTitle = geSignatureText("", GeType.H3, true)
        durationDetail = geSignatureText("", GeType.BODY_SM)
        body.addView(geSectionCard(null) { box ->
            box.addView(geSectionLabel("Data di inizio del cantiere"))
            box.addView(geFilterRow(labels, labels.first()) { label ->
                val index = labels.indexOf(label)
                if (index in mondays.indices) { start = mondays[index]; renderPlan() }
                else DatePickerDialog(this, { _, y, m, d -> start = LocalDate.of(y, m + 1, d); renderPlan() },
                    start.year, start.monthValue - 1, start.dayOfMonth).show()
            })
            box.addView(durationTitle, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.MD) })
            box.addView(durationDetail)
            if (team.isNotEmpty()) {
                box.addView(geSectionLabel("Squadra prevista"))
                team.forEach { name ->
                    box.addView(CheckBox(this).apply {
                        text = name
                        minHeight = dp(GeTouch.MINIMUM)
                        setOnCheckedChangeListener { _, on -> if (on) chosenTeam += name else chosenTeam -= name }
                    })
                }
            }
        }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.MD) } })

        body.addView(geSectionLabel("Pagamenti · come nel preventivo"))
        ratesBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(ratesBox)

        body.addView(geSectionLabel("Fasi del lavoro · dal preventivo"))
        phasesBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(phasesBox)

        body.addView(geSectionLabel("Materiali calcolati dalle superfici"))
        materialsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(materialsBox)

        // Accettazione: gli stessi dati di prima, qui insieme al cantiere.
        val signer = geInput(hint = "Nome di chi accetta (facoltativo)")
        val note = geInput(hint = "Nota accettazione (facoltativa)", singleLine = false)
        body.addView(geSectionCard(null) { box ->
            box.addView(geSectionLabel("Accettazione"))
            box.addView(geSignatureText("Il preventivo viene congelato: da qui le modifiche passano da Extra o Variante.", GeType.BODY_SM))
            box.geLabeledField("Chi accetta", signer)
            box.geLabeledField("Nota", note)
        }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.MD) } })

        body.addView(geSignatureText(
            "Creo anche i promemoria: inizio del cantiere e materiali da caricare la sera prima.",
            GeType.BODY_SM, true).apply {
            setTextColor(Ge360Brand.Accent)
            background = brandRounded(Ge360Brand.PrimarySoft, Ge360Brand.PrimarySoft, GeRadius.SMALL, 0)
            setPadding(dp(GeSpace.MD), dp(GeSpace.SM), dp(GeSpace.MD), dp(GeSpace.SM))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.MD) })

        val linked = estimate.jobsiteId.isNotBlank()
        createButton = gePrimaryButton(if (linked) "Accetta e programma " + estimate.jobsiteCode.ifBlank { "il cantiere" }
            else "Accetta e crea il cantiere") {
            create(signer.text.toString().trim(), note.text.toString().trim())
        }.apply { minimumHeight = dp(GeTouch.COMFORTABLE) }
        body.addView(createButton, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.MD) })
        body.addView(geSecondaryButton("Accetta senza creare il cantiere") {
            acceptOnly(signer.text.toString().trim(), note.text.toString().trim())
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.SM) })
        return root
    }

    private fun renderPlan() {
        val plan = AcceptedJobPlanner.plan(items, start)
        durationTitle.text = "${plan.workingDays} giorni lavorativi · stima"
        durationDetail.text = "Dal " + start.format(dayLabel) + " al " + plan.end.format(dayLabel) +
            " · si corregge in Piano lavorazioni"
        renderRates()
        phasesBox.removeAllViews()
        if (plan.phases.isEmpty()) phasesBox.addView(geSignatureText("Nessuna voce inclusa nel preventivo.", GeType.BODY_SM))
        val windows = AcceptedJobPlanner.windows(plan, start)
        plan.phases.forEachIndexed { index, phase ->
            val dates = windows[phase.name]?.let { (from, to) ->
                if (from == to) from.format(dayLabel) else from.format(dayLabel) + " – " + to.format(dayLabel)
            }
            phasesBox.addView(geStatusRow("${index + 1} · ${phase.name}", listOfNotNull(phase.detail.ifBlank { null }, dates).joinToString(" · "),
                if (phase.days == 0) "stesso giorno" else if (phase.days == 1) "1 g" else "${phase.days} g",
                tone = when (index) { 0 -> GeTone.DANGER; plan.phases.lastIndex -> GeTone.SUCCESS; else -> GeTone.INFO }))
        }
        materialsBox.removeAllViews()
        if (plan.materials.isEmpty()) materialsBox.addView(geSignatureText(
            "Nessuna voce a m² riconosciuta dal calcolatore: aggiungi i materiali in Materiali e attrezzi.", GeType.BODY_SM))
        plan.materials.forEach { m ->
            materialsBox.addView(geStatusRow(m.name, m.from, AcceptedJobPlanner.fmt(m.quantity) + " " + m.unit, GeTone.ACCENT))
        }
    }

    /** Il vecchio comportamento: accetta e congela, nient'altro. */
    private fun acceptOnly(signer: String, note: String) {
        if (busy) return
        busy = true
        geLoad({ accept(EstimateStore(this).use { store -> store.getByGe360Id(estimate.ge360Id) ?: error("Preventivo non trovato") }, null, signer, note) }) { result ->
            busy = false
            result.onSuccess { toast("Preventivo accettato e congelato"); setResult(RESULT_OK); finish() }
                .onFailure { toast("Non accettato: " + (it.message ?: "riprova")) }
        }
    }

    private fun accept(fresh: EstimateRecord, job: JobsiteRecord?, signer: String, note: String): EstimateRecord {
        require(SimpleEstimatePricing.mayUseStatus(fresh, EstimateStatuses.ACCEPTED)) {
            "Ci sono lavori da completare: completali prima di accettare"
        }
        var current = fresh
        // Prezzo concordato: la differenza va nell'arrotondamento, salvata prima di congelare.
        val agreed = agreedValue()
        var acceptNote = note
        if (agreed != null && kotlin.math.abs(agreed - current.finalTotal) >= 0.005) {
            val rounding = AgreedPrice.roundingFor(current, agreed) ?: error("Prezzo concordato non valido")
            acceptNote = listOf(note, "Prezzo concordato " + euro(agreed) + " (preventivo " + euro(current.finalTotal) + ")")
                .filter { n -> n.isNotBlank() }.joinToString(" · ")
            current.rounding = rounding
            recalculateEstimate(current)
            EstimateStore(this).use { it.save(current) }
            current = EstimateStore(this).use { it.getByGe360Id(fresh.ge360Id) } ?: error("Preventivo non trovato")
        }
        // Link first, in its own save: if acceptance then fails, a retry finds the
        // jobsite already linked and does not create a second one.
        if (job != null && current.jobsiteId.isBlank()) {
            current.jobsiteId = job.ge360Id; current.jobsiteCode = job.code; current.jobsiteTitle = job.displayTitle()
            EstimateStore(this).use { it.save(current) }
            current = EstimateStore(this).use { it.getByGe360Id(fresh.ge360Id) } ?: error("Preventivo non trovato")
        }
        current.status = EstimateStatuses.ACCEPTED
        EstimateStore(this).use { it.save(current) }
        val saved = EstimateStore(this).use { it.getByGe360Id(fresh.ge360Id) } ?: current
        EstimateLifecycleStore(this).use { it.freezeAccepted(saved, signer, acceptNote) }
        return saved
    }

    private fun create(signer: String, note: String) {
        if (busy) return
        busy = true
        createButton.isEnabled = false
        val plan = AcceptedJobPlanner.plan(items, start)
        val startDay = start
        val crew = chosenTeam.toList()
        val rates = withRates
        geLoad({
            val done = mutableListOf<String>()
            try {
                val fresh = EstimateStore(this).use { it.getByGe360Id(estimate.ge360Id) } ?: error("Preventivo non trovato")
                // Fail before writing anything if the estimate cannot be accepted yet.
                require(SimpleEstimatePricing.mayUseStatus(fresh, EstimateStatuses.ACCEPTED)) {
                    "Ci sono lavori da completare: completali prima di accettare"
                }
                // 1. Cantiere: nuovo, o quello gia' collegato al preventivo.
                val job = JobsiteStore(this).use { jobs ->
                    val existing = fresh.jobsiteId.takeIf { it.isNotBlank() }?.let { jobs.getByGe360Id(it) }
                    val record = existing ?: JobsiteRecord(
                        clientId = fresh.clientId, clientGe360Id = fresh.clientGe360Id, clientName = fresh.clientName,
                        title = fresh.title.ifBlank { fresh.workType }, address = fresh.workAddress, workType = fresh.workType)
                    if (existing == null || existing.status == JobsiteStore.STATUS_INSPECTION || existing.status == JobsiteStore.STATUS_ESTIMATE)
                        record.status = JobsiteStore.STATUS_SCHEDULED
                    record.startDate = startDay.toString()
                    record.targetEndDate = plan.end.toString()
                    val extra = listOfNotNull("Da preventivo " + fresh.number,
                        crew.takeIf { it.isNotEmpty() }?.let { "Squadra prevista: " + it.joinToString(", ") })
                        .joinToString(" · ")
                    record.notes = listOf(record.notes.trim(), extra).filter { it.isNotBlank() }.joinToString("\n")
                    jobs.save(record)
                    record
                }
                done += "cantiere " + job.code
                // 2. Collega e accetta: dopo il congelamento il collegamento non si potrebbe piu' fare.
                val accepted = accept(fresh, job, signer, note)
                done += "preventivo accettato"
                // 3. Checklist delle fasi, dalle voci del preventivo.
                val tasks = JobsiteWorkflowStore(this).use { it.applyEstimate(job, accepted) }
                done += "$tasks fasi in checklist"
                // 3b. Passo 3: ogni voce prende le date della sua fase, cosi' il carico della
                // sera prima e la card «Oggi in cantiere» sanno cosa succede e quando.
                // Solo le voci di questo preventivo ancora senza data: quelle gia' pianificate non si toccano.
                val windows = AcceptedJobPlanner.windows(plan, startDay)
                val dated = JobsiteWorkflowStore(this).use { store ->
                    store.tasks(job.ge360Id)
                        .filter { it.templateId == "preventivo:" + accepted.ge360Id && it.operationsDate.isNullOrBlank() }
                        .count { task ->
                            val window = windows[task.phase] ?: return@count false
                            runCatching {
                                store.rescheduleOperations(OperationsWorkflowPolicy.project(task), window.first,
                                    "Dal preventivo accettato", window.second)
                            }.isSuccess
                        }
                }
                if (dated > 0) done += "$dated voci con data"
                // 3c. Avanzamento a valore e rate del preventivo come SAL del cantiere.
                PaymentRatesSync.createProgress(this, job, accepted)
                val created = if (rates) PaymentRatesSync.create(this, job, accepted, startDay, plan.workingDays) else 0
                if (created > 0) done += "$created rate"
                // 4. Materiali da comprare.
                ToolsStore(this).use { tools ->
                    plan.materials.forEach { m ->
                        tools.saveRequest(ResourceRequest(jobsiteId = job.ge360Id, jobsiteCode = job.code, jobsiteTitle = job.displayTitle(),
                            kind = ResourceKind.MATERIAL, name = m.name, quantity = m.quantity, unit = m.unit,
                            note = "Dal preventivo " + accepted.number + " · " + m.from, requestedBy = "Preventivo accettato"))
                    }
                }
                done += "${plan.materials.size} materiali da comprare"
                // 5. Promemoria.
                saveReminders(job, startDay, plan, halfway = !rates)
                done += "promemoria"
                job.code
            } catch (error: Exception) {
                // What was written stays written: say exactly what, so nothing is done twice.
                throw IllegalStateException((if (done.isEmpty()) "Nulla salvato" else "Salvato: " + done.joinToString(", ")) +
                    ". Errore: " + (error.message ?: error.javaClass.simpleName), error)
            }
        }) { result ->
            busy = false
            if (!geIsAlive()) return@geLoad
            result.onSuccess { code ->
                toast("Cantiere $code programmato · checklist, materiali e promemoria pronti")
                setResult(RESULT_OK)
                finish()
            }.onFailure {
                createButton.isEnabled = true
                Toast.makeText(this, it.message ?: "Operazione non completata", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun saveReminders(job: JobsiteRecord, startDay: LocalDate, plan: AcceptedJobPlanner.Plan, halfway: Boolean) {
        val agenda = AgendaStore(this)
        val now = System.currentTimeMillis()
        fun at(day: LocalDate, hour: Int, minute: Int = 0) = day.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()
        val title = job.displayTitle()
        agenda.save(AgendaEntry(kind = AgendaEntry.EVENT, title = "Inizio cantiere ${job.code} · $title", body = job.address,
            dueAt = at(startDay, 7, 30), durationMinutes = 60, reminderEnabled = true, reminderLeadMinutes = 60,
            priority = AgendaEntry.HIGH, jobsiteGe360Id = job.ge360Id, clientGe360Id = job.clientGe360Id))
        val evening = at(startDay.minusDays(1), 18)
        if (evening > now) agenda.save(AgendaEntry(kind = AgendaEntry.TASK,
            title = "Domani parte ${job.code}: carica materiali e attrezzi", body = title,
            dueAt = evening, reminderEnabled = true, reminderLeadMinutes = 0,
            jobsiteGe360Id = job.ge360Id, clientGe360Id = job.clientGe360Id))
        // Con le rate automatiche le date previste sono gia' in agenda come SAL.
        if (halfway && plan.workingDays >= 4) {
            val middle = AcceptedJobPlanner.endDate(startDay, plan.workingDays / 2)
            agenda.save(AgendaEntry(kind = AgendaEntry.TASK, title = "SAL a metà lavori · ${job.code}", body = title,
                dueAt = at(middle, 17), reminderEnabled = true, reminderLeadMinutes = 0,
                jobsiteGe360Id = job.ge360Id, clientGe360Id = job.clientGe360Id))
        }
        AgendaReminderScheduler.reschedule(this)
    }

    private fun euro(value: Double): String = NumberFormat.getCurrencyInstance(Locale.ITALY).format(value).replace(",00", "")
    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    companion object {
        const val EXTRA_ESTIMATE_ID = "it.edilmilan.ge360.extra.ACCEPT_ESTIMATE_ID"
    }
}
