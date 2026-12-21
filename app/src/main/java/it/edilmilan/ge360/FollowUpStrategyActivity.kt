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
import it.edilmilan.ge360.clienti.ClientRecord
import it.edilmilan.ge360.clienti.ClientStore
import it.edilmilan.ge360.core.common.ClientFlow
import it.edilmilan.ge360.core.common.ClientProfile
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
import it.edilmilan.ge360.core.common.ui.geLabeledField
import it.edilmilan.ge360.core.common.ui.geLoad
import it.edilmilan.ge360.core.common.ui.gePrimaryButton
import it.edilmilan.ge360.core.common.ui.geScreen
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import it.edilmilan.ge360.core.common.ui.geSectionLabel
import it.edilmilan.ge360.core.common.ui.geSignatureText
import it.edilmilan.ge360.core.common.ui.geStatusRow
import it.edilmilan.ge360.preventivi.EstimateLifecycleStore
import it.edilmilan.ge360.preventivi.EstimateRecord
import it.edilmilan.ge360.preventivi.EstimateRelationTypes
import it.edilmilan.ge360.preventivi.EstimateStatuses
import it.edilmilan.ge360.preventivi.EstimateStore
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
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
    private val zone: ZoneId = ZoneId.of("Europe/Rome")
    private val day = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ITALIAN)

    private data class Snapshot(
        val client: ClientRecord,
        val estimate: EstimateRecord,
        val facts: FollowUpStrategy.Facts,
        val tasks: List<AgendaEntry>
    )

    private var snapshot: Snapshot? = null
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
        geLoad({ read(clientId) }) { result ->
            if (!geIsAlive()) return@geLoad
            result.onSuccess { snap -> snapshot = snap; render(snap) }.onFailure {
                body.removeAllViews()
                body.addView(geSignatureText(it.message ?: "Strategia non disponibile", GeType.BODY))
            }
        }
    }

    private fun read(clientId: String): Snapshot {
        val client = ClientStore(this).use { it.getByGe360Id(clientId) } ?: error("Cliente non trovato")
        val estimates = EstimateStore(this).use { store -> store.list().filter { it.clientGe360Id == clientId } }
        val estimate = estimates.filter { it.status == EstimateStatuses.SENT }.maxByOrNull { it.updatedAt }
            ?: error("Nessun preventivo inviato e in attesa per questo cliente")
        val tasks = AgendaStore(this).list().filter { it.clientGe360Id == clientId && it.title.startsWith(ClientFlowWiring.FOLLOW_UP_PREFIX) }
            .sortedBy { it.dueAt }
        // Sent on: when its follow-ups were created; otherwise its last change.
        val sentAt = tasks.minOfOrNull { it.createdAt } ?: estimate.updatedAt
        val cheaper = runCatching {
            EstimateLifecycleStore(this).use { lifecycle ->
                val variants = lifecycle.children(lifecycle.rootEstimate(estimate.ge360Id)).filter { it.type == EstimateRelationTypes.VARIANT }
                EstimateStore(this).use { store -> variants.mapNotNull { store.getByGe360Id(it.childGe360Id) } }
                    .filter { it.finalTotal > 0 && it.finalTotal < estimate.finalTotal }
                    .maxByOrNull { it.finalTotal } // the closest cheaper option, not the most stripped-down
                    ?.let { it.title.ifBlank { it.number } to (estimate.finalTotal - it.finalTotal) }
            }
        }.getOrNull()
        val facts = FollowUpStrategy.Facts(
            firstName = client.firstName.trim(), fullName = client.fullName(),
            estimateTitle = estimate.title, estimateNumber = estimate.number, total = estimate.finalTotal,
            sentOn = Instant.ofEpochMilli(sentAt).atZone(zone).toLocalDate(),
            profile = ClientProfile.decode(client.profile), cheaperVariant = cheaper
        )
        return Snapshot(client, estimate, facts, tasks)
    }

    private fun render(snap: Snapshot) {
        body.removeAllViews()
        val today = LocalDate.now(zone)
        val plan = FollowUpStrategy.plan(snap.facts, today, variant)
        val days = java.time.temporal.ChronoUnit.DAYS.between(snap.facts.sentOn, today)

        body.addView(geSignatureText(snap.client.fullName(), GeType.TITLE, true))
        body.addView(geSignatureText(listOf(snap.estimate.title, FollowUpStrategy.euro(snap.estimate.finalTotal),
            if (days <= 0) "inviato oggi" else "inviato $days giorni fa").filter { it.isNotBlank() }.joinToString(" · "), GeType.BODY_SM))

        // Mossa consigliata.
        val hero = geHeroCard()
        val due = if (!plan.dueOn.isAfter(today)) "oggi" else plan.dueOn.format(day)
        hero.show("Mossa consigliata · $due", plan.headline, detailText = plan.why)
        if (plan.tags.isNotEmpty()) hero.extra.addView(geSignatureText(plan.tags.joinToString(" · "), GeType.BODY_SM, true).apply {
            setTextColor(Ge360Brand.Primary); setPadding(0, dp(GeSpace.SM), 0, 0)
        })
        hero.action.visibility = View.GONE
        body.addView(hero.root)

        if (snap.facts.profile.isEmpty) body.addView(geSecondaryButton("Profilo non compilato: compilalo per una strategia migliore") {
            ClientProfileSheet.show(this, snap.client.id) { load() }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.SM) })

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

    private fun currentTask(snap: Snapshot): AgendaEntry? =
        snap.tasks.filter { !it.completed }.minByOrNull { it.dueAt }

    private fun sendWhatsApp(number: String, snap: Snapshot, plan: FollowUpStrategy.Plan) {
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

    private fun postpone(snap: Snapshot, days: Long) {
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

    private fun rejected(snap: Snapshot) {
        val reasons = listOf("Prezzo", "Tempi", "Altra impresa", "Ha rinunciato al lavoro", "Altro")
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

    private fun rewriteWithAi(snap: Snapshot, today: LocalDate) {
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

    private fun gatewaySetup() {
        val url = geInput(hint = "https://gateway.tuo-tailnet.ts.net")
        val token = geInput(hint = "Token del gateway").apply {
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val model = geInput(hint = "Nome del modello", initial = FollowUpAi.model(this))
        geBottomSheet("Collega Qwen", "Il gateway IA di casa (API compatibile OpenAI). Servono HTTPS e token; il token resta cifrato sul telefono.") { box, sheet ->
            box.geLabeledField("Indirizzo del gateway", url)
            box.geLabeledField("Token", token)
            box.geLabeledField("Modello", model)
            box.addView(geActionBar(
                geSecondaryButton("Annulla") { sheet.dismiss() },
                gePrimaryButton("Salva") {
                    val u = url.text.toString().trim(); val t = token.text.toString().trim(); val m = model.text.toString().trim()
                    geLoad({ FollowUpAi.save(this, u, t, m) }) { result ->
                        if (!geIsAlive()) return@geLoad
                        result.onSuccess { sheet.dismiss(); toast("Qwen collegato"); snapshot?.let { render(it) } }
                            .onFailure { toast("Non salvato: " + (it.message ?: "controlla indirizzo e token")) }
                    }
                }
            ))
        }.show()
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    companion object {
        const val EXTRA_CLIENT_ID = "it.edilmilan.ge360.extra.FOLLOW_UP_CLIENT_ID"
    }
}
