package it.edilmilan.ge360

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import it.edilmilan.ge360.agenda.AgendaEntry
import it.edilmilan.ge360.agenda.AgendaReminderScheduler
import it.edilmilan.ge360.agenda.AgendaStore
import it.edilmilan.ge360.clienti.ClientFactualEventV1
import it.edilmilan.ge360.clienti.ClientProfileSheet
import it.edilmilan.ge360.clienti.ClientStore
import it.edilmilan.ge360.core.common.ClientFlow
import it.edilmilan.ge360.core.common.ClientProfile
import it.edilmilan.ge360.core.common.ClientReading
import it.edilmilan.ge360.core.common.FollowUpStrategy
import it.edilmilan.ge360.core.common.ui.BaseGeActivity
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import it.edilmilan.ge360.core.common.ui.GeSpace
import it.edilmilan.ge360.core.common.ui.GeTone
import it.edilmilan.ge360.core.common.ui.GeTouch
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.buildScreenHeader
import it.edilmilan.ge360.core.common.ui.dp
import it.edilmilan.ge360.core.common.ui.ge360Eyebrow
import it.edilmilan.ge360.core.common.ui.geActionBar
import it.edilmilan.ge360.core.common.ui.geBottomSheet
import it.edilmilan.ge360.core.common.ui.geFilterRow
import it.edilmilan.ge360.core.common.ui.geHeroCard
import it.edilmilan.ge360.core.common.ui.geInput
import it.edilmilan.ge360.core.common.ui.geIsAlive
import it.edilmilan.ge360.core.common.ui.geLoad
import it.edilmilan.ge360.core.common.ui.gePrimaryButton
import it.edilmilan.ge360.core.common.ui.geScreen
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import it.edilmilan.ge360.core.common.ui.geSectionLabel
import it.edilmilan.ge360.core.common.ui.geSignatureText
import it.edilmilan.ge360.core.common.ui.geStatusRow
import it.edilmilan.ge360.core.common.ui.tone
import it.edilmilan.ge360.preventivi.EstimateStatuses
import it.edilmilan.ge360.preventivi.EstimateStore
import it.edilmilan.ge360.preventivi.LostEstimates
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

/**
 * Passo 2 — "Strategia di sollecito": per un cliente con un preventivo
 * inviato, la mossa consigliata oggi, il messaggio pronto (modello fisso o
 * riscritto da Qwen), la sequenza dei ricontatti e l'esito.
 * Disegno: Figma, "P2·2 Strategia di sollecito".
 */
class FollowUpStrategyActivity : BaseGeActivity() {
    private val zone = DealReader.zone
    private val day = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ITALIAN)

    private var snapshot: DealReader.Snapshot? = null
    private var variant = FollowUpStrategy.Variant.STANDARD
    private lateinit var body: LinearLayout
    private lateinit var message: EditText
    private lateinit var aiStatus: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = geScreen()
        root.addView(buildScreenHeader(this, "Strategia di sollecito", onBack = { finish() }))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dp(GeSpace.XXL)) }
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        load()
    }

    private fun load() {
        val clientId = intent.getStringExtra(EXTRA_CLIENT_ID).orEmpty()
        body.removeAllViews()
        body.addView(geSignatureText("Lettura del cliente e del preventivo…", GeType.BODY_SM))
        val estimateId = intent.getStringExtra(EXTRA_ESTIMATE_ID).orEmpty()
        geLoad({ DealReader.read(this, estimateId, clientId) }) { result ->
            if (!geIsAlive()) return@geLoad
            result.onSuccess { snap -> snapshot = snap; render(snap) }.onFailure {
                body.removeAllViews()
                body.addView(geSignatureText(it.message ?: "Strategia non disponibile", GeType.BODY))
            }
        }
    }

    private fun render(snap: DealReader.Snapshot) {
        body.removeAllViews()
        val today = LocalDate.now(zone)
        val plan = FollowUpStrategy.plan(snap.facts, today, variant)
        val days = java.time.temporal.ChronoUnit.DAYS.between(snap.facts.sentOn, today)

        body.addView(geSignatureText(snap.client.fullName(), GeType.TITLE, true))
        body.addView(geSignatureText(listOf(snap.estimate.title, FollowUpStrategy.euro(snap.estimate.finalTotal),
            if (days <= 0) "inviato oggi" else "inviato $days giorni fa").filter { it.isNotBlank() }.joinToString(" · "), GeType.BODY_SM))

        body.addView(geSecondaryButton("Apri il preventivo") { DealSheet.openEstimate(this, snap.estimate.ge360Id) },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.SM) })

        // Mossa consigliata.
        val hero = geHeroCard()
        val due = if (!plan.dueOn.isAfter(today)) "oggi" else plan.dueOn.format(day)
        hero.show("Mossa consigliata · $due", plan.headline, detailText = plan.why)
        if (plan.tags.isNotEmpty()) hero.extra.addView(geSignatureText(plan.tags.joinToString(" · "), GeType.BODY_SM, true).apply {
            setTextColor(Ge360Brand.Primary); setPadding(0, dp(GeSpace.SM), 0, 0)
        })
        hero.action.visibility = View.GONE
        body.addView(hero.root)

        if (ClientProfile.decode(snap.client.profile).isEmpty) body.addView(geSecondaryButton("Profilo non compilato: compilalo per una strategia migliore") {
            ClientProfileSheet.show(this, snap.client.id) { load() }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.SM) })

        // Come sta andando: temperatura della trattativa, sempre con il perche'.
        val reading = plan.reading
        body.addView(geSectionLabel("Temperatura della trattativa"))
        body.addView(geStatusRow(reading.heat.label, reading.reasons.joinToString(" · ").ifBlank { "Segna che cosa ti dice: da lì si capisce" },
            "", reading.heat.tone()))
        body.addView(geStatusRow("Cosa lo frena: " + reading.doubt.label, "Obiettivo: " + plan.goal, "", GeTone.INFO),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.SM) })
        body.addView(geSignatureText("Da evitare. " + ClientReading.avoid(reading.doubt), GeType.BODY_SM, true).apply {
            setPadding(0, dp(GeSpace.SM), 0, 0)
        })
        body.addView(geSectionLabel("Cosa ti ha detto o fatto?"))
        body.addView(geFilterRow(ClientReading.Signal.values().map { it.label }, "") { label ->
            DealSheet.signal(this, snap, ClientReading.Signal.values().first { it.label == label }) { load() }
        })

        // Messaggio pronto.
        body.addView(geSectionLabel("Messaggio pronto"))
        message = geInput(singleLine = false, initial = plan.message).apply { minLines = 5 }
        body.addView(geFilterRow(FollowUpStrategy.Variant.values().map { it.label }, variant.label) { label ->
            variant = FollowUpStrategy.Variant.values().first { it.label == label }
            message.setText(FollowUpStrategy.plan(snap.facts, today, variant).message)
            aiStatus.text = "Modello fisso · scenario ${plan.step.label.lowercase()}"
        })
        body.addView(message, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.SM) })
        aiStatus = geSignatureText("Modello fisso · scenario ${plan.step.label.lowercase()}", GeType.BODY_SM)
        body.addView(aiStatus)
        body.addView(geSecondaryButton(if (FollowUpAi.configured(this)) "Riscrivi con Qwen" else "Collega Qwen (gateway IA)") {
            if (FollowUpAi.configured(this)) rewriteWithAi(snap, today) else gatewaySetup()
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.XS) })

        // Le risposte pronte: arrivare gia' preparati a quello che dira'.
        body.addView(geSectionLabel("Se ti dice…"))
        body.addView(geSignatureText("Tocca una risposta per usarla come messaggio.", GeType.CAPTION))
        ClientReading.replies(reading.doubt).forEach { (says, answer) ->
            body.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                minimumHeight = dp(GeTouch.MINIMUM)
                setPadding(0, dp(GeSpace.SM), 0, dp(GeSpace.SM))
                isClickable = true
                isFocusable = true
                contentDescription = "Se ti dice: $says Rispondi: $answer Tocca per usarla"
                addView(geSignatureText("«$says»", GeType.BODY, true))
                addView(geSignatureText(answer, GeType.BODY_SM))
                setOnClickListener {
                    message.setText(answer)
                    aiStatus.text = "Risposta pronta a «$says»"
                    message.requestFocus()
                }
            }, LinearLayout.LayoutParams(-1, -2))
        }

        // Azioni.
        val number = ClientFlow.whatsappNumber(snap.client.phone)
        body.addView(gePrimaryButton("Invia su WhatsApp") { sendWhatsApp(number, snap, plan) }.apply {
            minimumHeight = dp(GeTouch.COMFORTABLE)
            backgroundTintList = android.content.res.ColorStateList.valueOf(Ge360Brand.Success)
            isEnabled = number.isNotBlank()
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.MD) })
        body.addView(geActionBar(
            geSecondaryButton("Chiama") {
                if (snap.client.phone.isBlank()) toast("Numero mancante")
                else startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(snap.client.phone))))
            },
            geSecondaryButton("Rimanda di 3 giorni") { postpone(snap, 3) }
        ))

        // Sequenza.
        body.addView(geSectionLabel("Sequenza di ricontatto"))
        body.addView(geStatusRow("Preventivo inviato", snap.facts.sentOn.format(day) + " · " + snap.estimate.number, "✓", GeTone.SUCCESS))
        val sequence = FollowUpStrategy.sequence(snap.facts.sentOn, snap.facts.profile.pace)
        sequence.forEach { (step, date) ->
            val task = snap.tasks.firstOrNull { it.title.endsWith(step.label.lowercase()) }
            val done = task?.completed == true
            val current = step == plan.step && !done
            val shown = task?.let { Instant.ofEpochMilli(it.dueAt).atZone(zone).toLocalDate() } ?: date
            body.addView(geStatusRow(step.label + if (current) " · ora" else "",
                shown.format(day) + when (step) {
                    FollowUpStrategy.Step.FIRST -> " · messaggio"
                    FollowUpStrategy.Step.SECOND -> " · telefonata breve"
                    FollowUpStrategy.Step.CLOSING -> " · resto a disposizione"
                }, if (done) "✓" else "",
                when { done -> GeTone.SUCCESS; current -> GeTone.ACCENT; else -> GeTone.INFO }))
        }

        // Esito.
        body.addView(geSectionLabel("Ha deciso?"))
        body.addView(geActionBar(
            gePrimaryButton("Accettato") {
                startActivity(Intent(this, EstimateAcceptedActivity::class.java)
                    .putExtra(EstimateAcceptedActivity.EXTRA_ESTIMATE_ID, snap.estimate.ge360Id))
            },
            geSecondaryButton("Ci sta pensando") { postpone(snap, 3) },
            geSecondaryButton("Rifiutato") { rejected(snap) }
        ))
        body.addView(geSignatureText("Se rifiuta ti chiedo il motivo: serve a migliorare i prossimi preventivi.", GeType.BODY_SM))
    }

    private fun currentTask(snap: DealReader.Snapshot): AgendaEntry? =
        DealReader.openTask(snap)

    private fun sendWhatsApp(number: String, snap: DealReader.Snapshot, plan: FollowUpStrategy.Plan) {
        val text = message.text.toString().trim()
        if (text.isBlank()) { toast("Scrivi il messaggio"); return }
        val opened = runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$number?text=" + Uri.encode(text))))
        }.isSuccess
        if (!opened) { toast("Impossibile aprire WhatsApp"); return }
        // The reminder of this step has done its job.
        val task = currentTask(snap) ?: return
        geLoad({
            AgendaStore(this).setCompleted(task.id, true)
            ClientStore(this).use { store ->
                store.addFactualEvent(ClientFactualEventV1(UUID.randomUUID().toString(), snap.client.ge360Id, null,
                    "Follow-up", "${plan.step.label} su WhatsApp · preventivo ${snap.estimate.number}", "WhatsApp",
                    occurredAt = System.currentTimeMillis()))
            }
        }) { if (geIsAlive()) load() }
    }

    private fun postpone(snap: DealReader.Snapshot, days: Long) {
        val task = currentTask(snap) ?: run { toast("Nessun ricontatto aperto"); return }
        val next = LocalDate.now(zone).plusDays(days)
        geLoad({
            val store = AgendaStore(this)
            store.save(task.copy(dueAt = FollowUpStrategy.weekday(next).atTime(9, 0).atZone(zone).toInstant().toEpochMilli(),
                alertedDueAt = 0L, updatedAt = System.currentTimeMillis()))
            AgendaReminderScheduler.reschedule(this)
        }) { result ->
            if (!geIsAlive()) return@geLoad
            result.onSuccess { toast("Ricontatto spostato a " + FollowUpStrategy.weekday(next).format(day)); load() }
                .onFailure { toast("Non spostato: " + (it.message ?: "riprova")) }
        }
    }

    private fun rejected(snap: DealReader.Snapshot) {
        val reasons = LostEstimates.REASONS
        var reason = reasons.first()
        geBottomSheet("Preventivo rifiutato", "Perché? Serve a migliorare i prossimi preventivi.") { box, sheet ->
            box.addView(geFilterRow(reasons, reason) { reason = it })
            box.addView(geActionBar(
                geSecondaryButton("Annulla") { sheet.dismiss() },
                gePrimaryButton("Segna come rifiutato") {
                    geLoad({
                        val store = EstimateStore(this)
                        store.use {
                            val fresh = it.getByGe360Id(snap.estimate.ge360Id) ?: error("Preventivo non trovato")
                            fresh.status = EstimateStatuses.REJECTED
                            it.save(fresh)
                            it.setLostReason(fresh.ge360Id, reason)
                        }
                        val agenda = AgendaStore(this)
                        snap.tasks.filter { !it.completed }.forEach { agenda.setCompleted(it.id, true) }
                        AgendaReminderScheduler.reschedule(this)
                        ClientStore(this).use { clients ->
                            clients.addFactualEvent(ClientFactualEventV1(UUID.randomUUID().toString(), snap.client.ge360Id, null,
                                "Follow-up", "Preventivo ${snap.estimate.number} rifiutato · motivo: $reason", "Manuale",
                                occurredAt = System.currentTimeMillis()))
                        }
                    }) { result ->
                        if (!geIsAlive()) return@geLoad
                        result.onSuccess { sheet.dismiss(); toast("Segnato come rifiutato · motivo: $reason"); finish() }
                            .onFailure { toast("Non salvato: " + (it.message ?: "riprova")) }
                    }
                }
            ))
        }.show()
    }

    private fun rewriteWithAi(snap: DealReader.Snapshot, today: LocalDate) {
        val plan = FollowUpStrategy.plan(snap.facts, today, variant)
        aiStatus.text = "Qwen sta scrivendo…"
        geLoad({ FollowUpAi.rewrite(this, snap.facts, plan) }) { result ->
            if (!geIsAlive()) return@geLoad
            result.onSuccess { text ->
                message.setText(text)
                aiStatus.text = "Scritto da Qwen sui dati del cliente · controllalo prima di inviare"
            }.onFailure {
                message.setText(plan.message)
                aiStatus.text = "Qwen non disponibile o testo non conforme: uso il modello fisso"
            }
        }
    }

    private fun gatewaySetup() = FollowUpAi.showSetup(this) { snapshot?.let { render(it) } }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    companion object {
        const val EXTRA_CLIENT_ID = "it.edilmilan.ge360.extra.FOLLOW_UP_CLIENT_ID"
        /** Il preventivo giusto quando il cliente ne ha piu' d'uno in attesa. */
        const val EXTRA_ESTIMATE_ID = "it.edilmilan.ge360.extra.FOLLOW_UP_ESTIMATE_ID"
    }
}
