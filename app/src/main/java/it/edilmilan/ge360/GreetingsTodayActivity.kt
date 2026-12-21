package it.edilmilan.ge360

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import it.edilmilan.ge360.clienti.ClientStore
import it.edilmilan.ge360.clienti.GreetingSendRecord
import it.edilmilan.ge360.core.common.GreetingCalendar
import it.edilmilan.ge360.core.common.GreetingMessage
import it.edilmilan.ge360.core.common.GreetingOccasion
import it.edilmilan.ge360.core.common.GreetingSettingsStore
import it.edilmilan.ge360.core.common.ui.BaseGeActivity
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import it.edilmilan.ge360.core.common.ui.GeRadius
import it.edilmilan.ge360.core.common.ui.GeSpace
import it.edilmilan.ge360.core.common.ui.GeTone
import it.edilmilan.ge360.core.common.ui.GeTouch
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.brandRounded
import it.edilmilan.ge360.core.common.ui.buildScreenHeader
import it.edilmilan.ge360.core.common.ui.dp
import it.edilmilan.ge360.core.common.ui.geActionBar
import it.edilmilan.ge360.core.common.ui.geBottomSheet
import it.edilmilan.ge360.core.common.ui.geEmptyState
import it.edilmilan.ge360.core.common.ui.geFieldLabel
import it.edilmilan.ge360.core.common.ui.geFilterRow
import it.edilmilan.ge360.core.common.ui.geInput
import it.edilmilan.ge360.core.common.ui.geIsAlive
import it.edilmilan.ge360.core.common.ui.geLabeledField
import it.edilmilan.ge360.core.common.ui.geLoad
import it.edilmilan.ge360.core.common.ui.gePrimaryButton
import it.edilmilan.ge360.core.common.ui.geProgressLine
import it.edilmilan.ge360.core.common.ui.geScreen
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import it.edilmilan.ge360.core.common.ui.geSectionCard
import it.edilmilan.ge360.core.common.ui.geSectionLabel
import it.edilmilan.ge360.core.common.ui.geSignatureText
import it.edilmilan.ge360.core.common.ui.geStatusRow
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Passo 6 — "Auguri di oggi": chi salutare oggi, con il messaggio pronto.
 *
 * Ogni augurio parte da un tocco di Milan: «WhatsApp» apre la chat con il
 * testo, e al ritorno l'app chiede «L'hai inviato?». Solo con «Sì» l'augurio
 * viene registrato (e la riga sparisce). Niente invii automatici.
 * Disegno: Figma, "Passo 6 · Auguri", P6·1b, P6·1c e P6·2.
 */
class GreetingsTodayActivity : BaseGeActivity() {
    private val zone = GreetingCalendar.ROME
    private val dayLabel = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ITALIAN)
    private val timeLabel = DateTimeFormatter.ofPattern("HH:mm", Locale.ITALIAN)

    private lateinit var body: LinearLayout
    private var day: GreetingsReader.Day? = null
    /** Tono scelto a mano per una riga (chiave riga → tono). */
    private val tones = mutableMapOf<String, GreetingMessage.Tone>()
    /** Testo cambiato a mano per una riga: vale solo per oggi e solo per quel cliente. */
    private val edited = mutableMapOf<String, String>()
    /** Messaggio aperto in WhatsApp in attesa del «L'hai inviato?». */
    private var pending: Pending? = null
    private var askOnResume = false

    /** Tutto quello che serve per registrare l'invio, anche se l'app e' stata chiusa nel frattempo. */
    private data class Pending(
        val clientId: Long, val clientGe360Id: String, val name: String,
        val occasionKey: String, val occasionLabel: String, val year: Int, val tone: String
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        restore(savedInstanceState)
        val root = geScreen()
        root.addView(buildScreenHeader(this, "Auguri di oggi", onBack = { finish() }))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dp(GeSpace.XXL)) }
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        if (pending != null && askOnResume) {
            askOnResume = false
            confirmSent()
        } else load()
    }

    // ------------------------------------------------------------------
    // Lettura e disegno
    // ------------------------------------------------------------------

    private fun load() {
        if (day == null) {
            body.removeAllViews()
            body.addView(geSignatureText("Preparo la lista degli auguri…", GeType.BODY_SM))
        }
        geLoad({ GreetingsReader.day(this) }) { result ->
            if (!geIsAlive()) return@geLoad
            result.onSuccess { d -> day = d; render(d) }.onFailure {
                body.removeAllViews()
                body.addView(geEmptyState("Lista non disponibile", it.message ?: "Archivio clienti non leggibile", "Riprova") { load() })
            }
        }
    }

    private fun render(d: GreetingsReader.Day) {
        body.removeAllViews()
        val labels = (d.labels + d.doneToday.map { it.second.occasionLabel }).distinct()
        body.addView(geSignatureText(listOf(labels.joinToString(", "), d.date.format(dayLabel)).filter { it.isNotBlank() }
            .joinToString(" · ").replaceFirstChar { it.uppercase() }, GeType.BODY_SM))

        if (d.total == 0 && d.doneToday.isEmpty()) {
            body.addView(geEmptyState("Nessun augurio da inviare oggi",
                d.weekPreview.ifBlank { "Quando arriva una ricorrenza o un compleanno, alle " +
                    "%d:%02d ricevi una notifica con i messaggi pronti.".format(d.settings.hour, d.settings.minute) }))
            addSettingsLink()
            return
        }

        // Avanzamento: "5 di 14 inviati".
        body.addView(geSectionCard { box ->
            box.addView(geSignatureText("${d.sentToday} di ${d.total} inviati", GeType.H2, true))
            box.addView(geProgressLine(d.sentToday, d.total, Ge360Brand.Success))
            box.addView(geSignatureText(if (d.rows.isEmpty()) "Tutti salutati. Bel lavoro!"
                else "${d.rows.size} da inviare · un solo messaggio per ricorrenza all'anno", GeType.BODY_SM))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.SM) })

        if (d.rows.isNotEmpty()) body.addView(geSectionLabel("Da salutare"))
        d.rows.forEach { row ->
            val holder = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            bind(holder, row, d)
            body.addView(holder, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.SM) })
        }

        if (d.doneToday.isNotEmpty()) {
            body.addView(geSectionLabel("Fatti oggi"))
            d.doneToday.forEach { (name, record) ->
                val time = Instant.ofEpochMilli(record.createdAt).atZone(zone).format(timeLabel)
                val sent = record.status == GreetingSendRecord.STATUS_SENT
                body.addView(geStatusRow(name,
                    (if (sent) "✓ Inviato su WhatsApp alle $time" else "Saltato quest'anno") + " · " + record.occasionLabel,
                    record.tone, if (sent) GeTone.SUCCESS else GeTone.NEUTRAL))
            }
        }

        // "Rimanda a domani": solo Natale e Capodanno, entro 3 giorni.
        val postponable = d.rows.map { it.occasion }.filter { GreetingCalendar.canPostpone(it, d.date) }
            .distinctBy { GreetingCalendar.carryKey(it) }
        if (postponable.isNotEmpty()) {
            val left = d.rows.count { row -> postponable.any { GreetingCalendar.carryKey(it) == GreetingCalendar.carryKey(row.occasion) } }
            body.addView(geSecondaryButton(if (left == 1) "Rimanda a domani l'ultimo rimasto" else "Rimanda a domani i $left rimasti") {
                postpone(d, postponable)
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.MD) })
            body.addView(geSignatureText("Solo per Natale e Capodanno, entro 3 giorni dalla data.", GeType.BODY_SM))
        }
        if (d.weekPreview.isNotBlank()) {
            body.addView(geSectionLabel("Settimana"))
            body.addView(geSignatureText(d.weekPreview, GeType.BODY))
        }
        addSettingsLink()
    }

    private fun addSettingsLink() {
        body.addView(geSecondaryButton("Impostazioni auguri") {
            startActivity(Intent(this, GreetingSettingsActivity::class.java))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.LG) })
    }

    private fun toneOf(row: GreetingsReader.Row) = tones[row.key] ?: row.person.autoTone

    private fun textOf(d: GreetingsReader.Day, row: GreetingsReader.Row): String? =
        edited[row.key] ?: GreetingsReader.message(d, row, toneOf(row))

    /** Una card cliente. Si ridisegna da sola quando cambia il tono, senza far saltare la lista. */
    private fun bind(holder: LinearLayout, row: GreetingsReader.Row, d: GreetingsReader.Day) {
        holder.removeAllViews()
        val person = row.person
        val tone = toneOf(row)
        val preview = textOf(d, row)
        val carried = row.occasion.date != d.date
        val subtitle = listOf(row.occasion.label + if (carried) " (rimandato)" else "", GreetingsReader.jobLabel(person))
            .filter { it.isNotBlank() }.joinToString(" · ")
        holder.addView(geSectionCard(title = person.candidate.fullName, subtitle = subtitle) { box ->
            box.addView(geFilterRow(GreetingMessage.Tone.values().map { it.label }, tone.label) { label ->
                tones[row.key] = GreetingMessage.toneFor(label)
                edited.remove(row.key)
                bind(holder, row, d)
            })
            box.addView(TextView(this).apply {
                this.text = preview ?: "Per questo cliente il modello resta vuoto: tocca «Modifica» e scrivi il messaggio."
                textSize = GeType.BODY
                setTextColor(if (preview == null) Ge360Brand.TextSecondary else Ge360Brand.Text)
                background = brandRounded(Ge360Brand.SurfaceWarm, Ge360Brand.Border, GeRadius.SMALL, 1)
                setPadding(dp(GeSpace.MD), dp(GeSpace.SM), dp(GeSpace.MD), dp(GeSpace.SM))
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.SM) })
            box.addView(geSignatureText(when {
                edited.containsKey(row.key) -> "Testo cambiato da te, solo per ${person.candidate.firstName.ifBlank { "questo cliente" }}"
                tone == person.autoTone -> "Tono scelto in automatico: ${person.toneReason}"
                else -> "Tono scelto da te"
            }, GeType.BODY_SM))
            box.addView(geActionBar(
                gePrimaryButton("WhatsApp") { send(row, toneOf(row), textOf(d, row)) }.apply {
                    backgroundTintList = android.content.res.ColorStateList.valueOf(Ge360Brand.Success)
                    isEnabled = preview != null
                },
                geSecondaryButton("Modifica") { edit(holder, row, d) }
            ))
            box.addView(geSecondaryButton("Salta quest'anno") { skip(row) }.apply {
                minimumHeight = dp(GeTouch.MINIMUM)
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.XS) })
        })
    }

    // ------------------------------------------------------------------
    // Modifica messaggio (pannello dal basso)
    // ------------------------------------------------------------------

    private fun edit(holder: LinearLayout, row: GreetingsReader.Row, d: GreetingsReader.Day) {
        var tone = toneOf(row)
        val input = geInput(singleLine = false, initial = textOf(d, row).orEmpty()).apply { minLines = 4 }
        val title = row.person.candidate.fullName + " · " + row.occasion.label + " " + row.occasion.year
        geBottomSheet("Modifica messaggio", title) { box, sheet ->
            box.addView(geFieldLabel("Tono"))
            box.addView(geFilterRow(GreetingMessage.Tone.values().map { it.label }, tone.label) { label ->
                tone = GreetingMessage.toneFor(label)
                input.setText(GreetingsReader.message(d, row, tone).orEmpty())
            })
            box.addView(geSignatureText("Automatico: ${row.person.autoTone.label} (${row.person.toneReason}).", GeType.BODY_SM))
            box.geLabeledField("Messaggio", input)
            box.addView(geSignatureText("Vale solo per questo cliente. I modelli si cambiano in Messaggi › Auguri.", GeType.BODY_SM))
            GreetingsAiPanel.attach(this, box, input, row, d) { tone }
            fun keep(): Boolean {
                val value = input.text.toString().trim()
                if (value.isBlank()) { toast("Scrivi il messaggio"); return false }
                tones[row.key] = tone
                edited[row.key] = value
                return true
            }
            box.addView(geActionBar(
                geSecondaryButton("Salva") { if (keep()) { sheet.dismiss(); bind(holder, row, d) } },
                gePrimaryButton("Apri WhatsApp") {
                    if (keep()) { sheet.dismiss(); bind(holder, row, d); send(row, tone, edited[row.key]) }
                }
            ))
        }.show()
    }

    // ------------------------------------------------------------------
    // Invio, conferma, salto, rinvio
    // ------------------------------------------------------------------

    private fun send(row: GreetingsReader.Row, tone: GreetingMessage.Tone, text: String?) {
        val message = text?.trim().orEmpty()
        if (message.isBlank()) { toast("Scrivi il messaggio"); return }
        val number = row.person.candidate.whatsapp
        if (number.isBlank()) { toast("Numero mancante o non valido"); return }
        val opened = runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$number?text=" + Uri.encode(message))))
        }.isSuccess
        if (!opened) { toast("Impossibile aprire WhatsApp"); return }
        pending = Pending(row.person.client.id, row.person.client.ge360Id, row.person.candidate.fullName,
            row.occasion.key, row.occasion.label, row.occasion.year, tone.label)
        askOnResume = true
    }

    private fun confirmSent() {
        val p = pending ?: return
        MaterialAlertDialogBuilder(this)
            .setTitle("L'hai inviato?")
            .setMessage("Sei tornato da WhatsApp con il messaggio per ${p.name}. Se l'hai mandato lo segno come inviato " +
                "e resta nello storico del cliente. Con «No» la riga resta nella lista.")
            .setPositiveButton("Sì, inviato") { _, _ -> record(p, GreetingSendRecord.STATUS_SENT) }
            .setNegativeButton("No, non ancora") { _, _ -> pending = null; load() }
            .setOnCancelListener { pending = null; load() }
            .show()
    }

    private fun skip(row: GreetingsReader.Row) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Saltare quest'anno?")
            .setMessage("Niente auguri di ${row.occasion.label} ${row.occasion.year} a ${row.person.candidate.fullName}. " +
                "Le altre ricorrenze restano. Per togliere del tutto il cliente dagli auguri spegni «Invia auguri» nella sua scheda.")
            .setPositiveButton("Salta") { _, _ ->
                record(Pending(row.person.client.id, row.person.client.ge360Id, row.person.candidate.fullName,
                    row.occasion.key, row.occasion.label, row.occasion.year, toneOf(row).label), GreetingSendRecord.STATUS_SKIPPED)
            }
            .setNegativeButton("Annulla", null)
            .show()
    }

    private fun record(p: Pending, status: String) {
        geLoad({
            ClientStore(this).use { store ->
                store.recordGreeting(p.clientId, GreetingSendRecord(
                    clientGe360Id = p.clientGe360Id, occasionKey = p.occasionKey, occasionLabel = p.occasionLabel,
                    year = p.year, status = status, tone = p.tone
                ), "Auguri ${p.occasionLabel} ${p.year}")
            }
        }) { result ->
            if (!geIsAlive()) return@geLoad
            pending = null
            result.onSuccess { inserted ->
                toast(when {
                    !inserted -> "Era già registrato: nessun doppione"
                    status == GreetingSendRecord.STATUS_SENT -> "Segnato come inviato · ${p.name}"
                    else -> "Saltato per quest'anno · ${p.name}"
                })
            }.onFailure { toast("Non registrato: " + (it.message ?: "riprova")) }
            load()
        }
    }

    private fun postpone(d: GreetingsReader.Day, occasions: List<GreetingOccasion>) {
        geLoad({ occasions.forEach { GreetingSettingsStore.postpone(this, it, d.date) } }) { result ->
            if (!geIsAlive()) return@geLoad
            result.onSuccess { toast("Li ritrovi anche domani nella lista") }
                .onFailure { toast("Non rimandato: " + (it.message ?: "riprova")) }
            load()
        }
    }

    // ------------------------------------------------------------------
    // Stato da conservare (rotazione, app chiusa mentre si e' in WhatsApp)
    // ------------------------------------------------------------------

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList(STATE_TONES, ArrayList(tones.map { it.key + SEP + it.value.label }))
        outState.putStringArrayList(STATE_EDITED, ArrayList(edited.map { it.key + SEP + it.value }))
        pending?.let { p ->
            outState.putLong(STATE_P_ID, p.clientId)
            outState.putStringArrayList(STATE_PENDING, arrayListOf(p.clientGe360Id, p.name, p.occasionKey, p.occasionLabel, p.year.toString(), p.tone))
            outState.putBoolean(STATE_ASK, askOnResume)
        }
    }

    private fun restore(state: Bundle?) {
        state ?: return
        state.getStringArrayList(STATE_TONES)?.forEach { item ->
            tones[item.substringBefore(SEP)] = GreetingMessage.toneFor(item.substringAfter(SEP))
        }
        state.getStringArrayList(STATE_EDITED)?.forEach { item -> edited[item.substringBefore(SEP)] = item.substringAfter(SEP) }
        state.getStringArrayList(STATE_PENDING)?.takeIf { it.size == 6 }?.let { v ->
            pending = Pending(state.getLong(STATE_P_ID), v[0], v[1], v[2], v[3], v[4].toIntOrNull() ?: return@let, v[5])
            askOnResume = state.getBoolean(STATE_ASK, false)
        }
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    companion object {
        private const val SEP = "\u0001"
        private const val STATE_TONES = "greetings.tones"
        private const val STATE_EDITED = "greetings.edited"
        private const val STATE_PENDING = "greetings.pending"
        private const val STATE_P_ID = "greetings.pending.id"
        private const val STATE_ASK = "greetings.ask"
    }
}
