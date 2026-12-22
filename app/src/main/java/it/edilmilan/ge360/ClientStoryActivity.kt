package it.edilmilan.ge360

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import it.edilmilan.ge360.agenda.AgendaEntry
import it.edilmilan.ge360.agenda.AgendaStore
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.clienti.ClientProfileSheet
import it.edilmilan.ge360.clienti.ClientCheckInSheet
import it.edilmilan.ge360.clienti.ClientStore
import it.edilmilan.ge360.clienti.ClientsActivity
import it.edilmilan.ge360.core.common.ClientFlow
import it.edilmilan.ge360.core.common.ClientJourneyPolicy
import it.edilmilan.ge360.core.common.ClientMind
import it.edilmilan.ge360.core.common.ClientProfile
import it.edilmilan.ge360.core.common.ClientReading
import it.edilmilan.ge360.core.common.ClientStory
import it.edilmilan.ge360.core.common.DealBoard
import it.edilmilan.ge360.core.common.Ge360Contracts
import it.edilmilan.ge360.core.common.JobsiteFlow
import it.edilmilan.ge360.core.common.ui.*
import it.edilmilan.ge360.preventivi.EstimateStore
import it.edilmilan.ge360.preventivi.SimpleEstimatePricing
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Raccoglie la storia di un cliente dagli archivi. Fuori dal thread della schermata. */
internal object ClientStoryReader {
    data class Story(val name: String, val deals: List<DealBoard.Deal>, val quotes: List<ClientStory.Quote>, val entries: List<ClientStory.Entry>,
                     val mood: ClientMind.Mood, val lastReaction: String, val mind: List<ClientMind.Seen>,
                     /** Le risposte date da Milan nel profilo, in una riga. */
                     val answers: String, val localId: Long,
                     val phone: String, val address: String, /** Prossimo passo; vuoto se non si puo' leggere. */ val next: String)

    fun read(context: Context, clientId: String): Story {
        val zone = DealReader.zone
        fun date(at: Long): LocalDate = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
        val entries = mutableListOf<ClientStory.Entry>()
        val quotes = mutableListOf<ClientStory.Quote>()
        var mood = ClientMind.Mood.UNKNOWN
        var lastReaction = ""
        var mind = emptyList<ClientMind.Seen>()
        var answers = ""
        var localId = 0L
        var phone = ""
        var address = ""
        val name = ClientStore(context).use { clients ->
            val client = clients.getByGe360Id(clientId) ?: error("Cliente non trovato")
            val profile = ClientProfile.decode(client.profile)
            val facts = clients.factualTimeline(clientId, 200)
            EstimateStore(context).use { store ->
                store.ofClient(clientId).forEach { estimate ->
                    val log = store.outcomeLog(estimate)
                    val steps = ClientStory.steps(log.steps.map { ClientStory.Step(it.first, it.second) },
                        ClientStory.Step(estimate.updatedAt, estimate.status))
                    val quote = ClientStory.Quote(estimate.ge360Id, estimate.number, estimate.title.ifBlank { estimate.workType },
                        estimate.status, estimate.finalTotal, ClientStory.since(steps), log.reason)
                    quotes += quote
                    entries += ClientStory.quoteEntries(quote, steps)
                    val sentAt = steps.firstOrNull { it.status == "Inviato" }?.at ?: estimate.updatedAt
                    entries += ClientStory.heatEntries(quote, date(sentAt), profile, profile.budget.max?.let { estimate.finalTotal > it } == true,
                        facts.mapNotNull { event -> ClientReading.decode(event.description, estimate.number)?.let {
                            ClientStory.Mark(it, event.occurredAt, date(event.occurredAt), event.description.substringAfter('\n', "")) } })
                }
            }
            val numbers = quotes.map { it.number }.toSet()
            entries += facts.mapNotNull { ClientStory.factEntry(it.occurredAt, it.kind, it.description, numbers) }
            val reacted = clients.interactions(client.id, 100)
            entries += ClientStory.moodEntries(reacted.map { ClientStory.Reacted(it.createdAt, it.signal, it.reason, it.detail) })
            mood = ClientMind.mood(reacted.sortedBy { it.createdAt }.mapNotNull { ClientMind.Reaction.of(it.reason) })
            lastReaction = reacted.sortedByDescending { it.createdAt }.firstOrNull { ClientMind.Reaction.of(it.reason) != null }?.reason.orEmpty()
            mind = clients.mind(client)
            answers = profile.summary()
            localId = client.id
            phone = client.phone.trim()
            address = client.address.trim()
            entries += ClientStory.Entry(client.createdAt, ClientStory.Kind.CONTACT, "Cliente inserito", "")
            client.fullName()
        }
        // Archivi accessori: se uno non si legge, il resto della storia si vede lo stesso.
        runCatching {
            val now = System.currentTimeMillis()
            entries += AgendaStore(context).list().filter { it.clientGe360Id == clientId && it.kind == AgendaEntry.EVENT && it.dueAt in 1..now }
                .map { ClientStory.Entry(it.dueAt, ClientStory.Kind.CONTACT, it.title, it.body) }
        }
        runCatching {
            entries += JobsiteStore(context).use { it.list() }.filter { it.clientGe360Id == clientId }
                .map { ClientStory.Entry(it.createdAt, ClientStory.Kind.CONTACT, "Cantiere aperto", it.displayTitle()) }
        }
        return Story(name, DealReader.deals(context, clientId), quotes.sortedByDescending { it.since }, ClientStory.log(entries),
            mood, lastReaction, mind, answers, localId, phone, address,
            ClientFlow.facts(context, clientId)?.let { ClientJourneyPolicy.journey(it).next }.orEmpty())
    }
}

/**
 * La scheda unica del cliente, la stessa da Clienti, preventivo e cantiere: prossimo
 * passo, «Segna com'è andata», temperatura di adesso, come ragiona, preventivi per
 * esito, documenti e registro di tutto quello che e' successo.
 * Disegno: Figma, "Clienti · Storia del cliente" e "Motore cliente".
 */
class ClientStoryActivity : BaseGeActivity() {
    private val clientId by lazy { intent.getStringExtra(Ge360Contracts.EXTRA_CLIENT_ID).orEmpty() }
    private lateinit var body: LinearLayout
    private var kind: ClientStory.Kind? = null
    private var shown = PAGE

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = geScreen()
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dp(GeSpace.XXL)) }
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    override fun onResume() { super.onResume(); load() }

    private fun load() {
        geLoad({ ClientStoryReader.read(applicationContext, clientId) }) { result ->
            body.removeAllViews()
            result.onSuccess(::render).onFailure {
                body.addView(gePageTitle("CLIENTE", "Storia") { finish() })
                body.addView(geEmptyState("Storia non disponibile", it.message ?: "Archivio non leggibile", "Riprova") { load() })
            }
        }
    }

    private fun render(story: ClientStoryReader.Story) {
        body.addView(gePageTitle("CLIENTE", story.name) { finish() })
        contacts(story)
        val totals = ClientStory.totals(story.quotes)
        body.addView(geStatRow(
            geStatTile("Accettati") { number, detail ->
                number.text = if (totals.decided == 0) "—" else "${totals.won} su ${totals.decided}"
                detail.text = if (totals.decided == 0) "nessun preventivo deciso" else "preventivi decisi"
            },
            geStatTile("Valore accettato") { number, detail ->
                number.text = SimpleEstimatePricing.money(totals.wonValue)
                detail.text = "da questo cliente"
            }
        ), geButtonParams(GeSpace.MD))

        now(story)
        mind(story)

        if (story.quotes.isEmpty()) body.addView(geEmptyState("Nessun preventivo", "Quelli intestati a questo cliente compariranno qui, divisi per esito."))
        ClientStory.Outcome.values().forEach { outcome ->
            val rows = story.quotes.filter { it.outcome == outcome }
            if (rows.isEmpty()) return@forEach
            body.addView(geSectionLabel("${outcome.label} · ${rows.size}"))
            if (outcome == ClientStory.Outcome.WAITING) waiting(rows, story)
            else rows.forEach { quote ->
                body.addView(geStatusRow(quote.work.ifBlank { "Preventivo " + quote.number }, detail(quote),
                    SimpleEstimatePricing.money(quote.total), tone(outcome)) { open(quote, story) })
            }
        }

        body.addView(geSectionLabel("Registro"))
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(geFilterRow(listOf(ALL) + ClientStory.Kind.values().map { it.label }, kind?.label ?: ALL) { label ->
            kind = ClientStory.Kind.values().firstOrNull { it.label == label }
            shown = PAGE
            log(list, story)
        })
        body.addView(list)
        log(list, story)
    }

    /** La temperatura dopo il si'. Finche' tratta c'e' quella della trattativa, piu' sotto. */
    private fun now(story: ClientStoryReader.Story) {
        body.addView(geSectionLabel("Com'è adesso"))
        body.addView(geStatusRow(story.mood.label, if (story.lastReaction.isBlank()) "Si capisce da quello che segni con «Segna com'è andata»"
            else "Ultima cosa segnata: " + story.lastReaction.replaceFirstChar { it.lowercase() }, "", story.mood.tone()))
    }

    private fun contacts(story: ClientStoryReader.Story) {
        if (story.address.isNotBlank()) body.addView(geSignatureText(story.address, GeType.BODY))
        body.addView(geCompactRow(
            geSecondaryButton("Chiama") { call(story.phone) },
            geSecondaryButton("WhatsApp") { whatsapp(story.phone) },
            geSecondaryButton("Dati") { details() }))
        if (story.next.isNotBlank()) body.addView(geStatusRow(story.next, "A che punto siamo", "", GeTone.INFO), geButtonParams())
        body.addView(gePrimaryButton("Segna com'è andata") { ClientCheckInSheet.show(this, clientId) { load() } }, geButtonParams())
        body.addView(geSecondaryButton("Cartella · Cantieri e documenti") { JobsiteFlow.folder?.invoke(this, clientId) }, geButtonParams())
    }

    private fun call(phone: String) {
        if (phone.isBlank()) return toast("Aggiungi il telefono in Dati")
        runCatching { startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(phone)))) }
            .onFailure { toast("Nessuna app per telefonare") }
    }

    private fun whatsapp(phone: String) {
        val number = ClientFlow.whatsappNumber(phone)
        if (number.isBlank()) return toast("Aggiungi il telefono in Dati")
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$number"))) }
            .onFailure { toast("Impossibile aprire WhatsApp") }
    }

    /** Rubrica, auguri, agenda, sopralluogo ed eliminazione restano nel modulo Clienti. */
    private fun details() = startActivity(Intent(this, ClientsActivity::class.java)
        .putExtra(Ge360Contracts.EXTRA_CLIENT_ID, clientId).putExtra(ClientsActivity.EXTRA_DETAILS, true))

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    /** La mentalita': tratti con le prove e che cosa fare. Quello che si e' visto una volta sola resta un indizio. */
    private fun mind(story: ClientStoryReader.Story) {
        body.addView(geSectionLabel("Come ragiona"))
        val headline = ClientMind.headline(story.mind)
        body.addView(geSignatureText(headline.ifBlank { "Ancora da capire" }, GeType.H3, true))
        if (story.answers.isNotBlank()) body.addView(geSignatureText("Dal sopralluogo: " + story.answers.replaceFirstChar { it.lowercase() }, GeType.BODY_SM))
        if (story.mind.isEmpty()) body.addView(geSignatureText(
            "Si costruisce da solo con quello che segni: in trattativa, in cantiere e quando paga.", GeType.BODY_SM))
        story.mind.forEach { seen ->
            body.addView(geStatusRow(seen.trait.label, seen.evidence(), if (seen.strong) "" else "indizio",
                if (seen.strong) GeTone.ACCENT else GeTone.NEUTRAL) {
                geBottomSheet(seen.trait.label, seen.evidence()) { box, _ ->
                    box.addView(geSectionLabel("Come comportarti"))
                    box.addView(geSignatureText(seen.trait.advice, GeType.BODY, true))
                }.show()
            })
        }
        story.mind.firstOrNull { it.strong }?.let {
            body.addView(geSignatureText("Consiglio. " + it.trait.advice, GeType.BODY_SM, true), geButtonParams())
        }
        body.addView(geSecondaryButton(if (story.answers.isBlank()) "Rispondi alle sei domande" else "Modifica le risposte") {
            ClientProfileSheet.show(this, story.localId) { load() }
        }, geButtonParams())
    }

    private fun waiting(rows: List<ClientStory.Quote>, story: ClientStoryReader.Story) {
        val today = LocalDate.now(DealReader.zone)
        // Dalla piu' calda, come in Preventivi.
        story.deals.filter { deal -> rows.any { it.estimateGe360Id == deal.estimateGe360Id } }.forEach { deal ->
            body.addView(geDealRow(deal.work.ifBlank { "Preventivo " + deal.number }, DealBoard.detail(deal, today),
                SimpleEstimatePricing.money(deal.total), deal.heat,
                onDot = { DealSheet.show(this, deal) { load() } }, onClick = { DealSheet.openStrategy(this, deal) }))
        }
    }

    private fun log(list: LinearLayout, story: ClientStoryReader.Story) {
        list.removeAllViews()
        val rows = ClientStory.log(story.entries, kind)
        if (rows.isEmpty()) { list.addView(geSignatureText("Ancora niente da mostrare.", GeType.BODY)); return }
        rows.take(shown).forEach { list.addView(row(it)) }
        if (rows.size > shown) list.addView(geSecondaryButton("Mostra altri ${minOf(PAGE, rows.size - shown)}") {
            shown += PAGE
            log(list, story)
        }, geButtonParams())
    }

    private fun row(entry: ClientStory.Entry) = geStatusRow(entry.title, entry.detail, day(entry.at),
        entry.heat?.tone() ?: entry.mood?.tone() ?: entry.outcome?.let(::tone) ?: GeTone.NEUTRAL) {
        // Nella riga ci stanno due righe di testo: qui si legge la nota intera.
        geBottomSheet(entry.title, Instant.ofEpochMilli(entry.at).atZone(DealReader.zone).format(FULL)) { box, sheet ->
            if (entry.detail.isNotBlank()) box.addView(geSignatureText(entry.detail, GeType.BODY, true))
            if (entry.estimateGe360Id.isNotBlank()) box.addView(geSecondaryButton("Apri il preventivo") {
                sheet.dismiss(); DealSheet.openEstimate(this, entry.estimateGe360Id)
            }, geButtonParams(GeSpace.MD))
        }.show()
    }

    /** Un preventivo chiuso: il suo percorso, con le temperature di allora. */
    private fun open(quote: ClientStory.Quote, story: ClientStoryReader.Story) {
        geBottomSheet(quote.work.ifBlank { "Preventivo " + quote.number }, detail(quote) + " · " + SimpleEstimatePricing.money(quote.total)) { box, sheet ->
            box.addView(gePrimaryButton("Apri il preventivo") { sheet.dismiss(); DealSheet.openEstimate(this, quote.estimateGe360Id) })
            box.addView(geSectionLabel("Com'è andata"))
            ClientStory.log(story.entries.filter { it.estimateGe360Id == quote.estimateGe360Id }).forEach {
                box.addView(geStatusRow(it.title, it.detail, day(it.at), it.heat?.tone() ?: it.outcome?.let(::tone) ?: GeTone.NEUTRAL))
            }
        }.show()
    }

    private fun detail(quote: ClientStory.Quote): String {
        val on = Instant.ofEpochMilli(quote.since).atZone(DealReader.zone).format(LONG)
        return listOf(when (quote.outcome) {
            ClientStory.Outcome.WON -> (if (quote.status == "Accettato") "" else quote.status + " · ") + "accettato il $on"
            ClientStory.Outcome.REJECTED -> "Rifiutato il $on"
            ClientStory.Outcome.EXPIRED -> "Scaduto il $on"
            else -> quote.status + " dal $on"
        }.replaceFirstChar { it.uppercase() }, "N. " + quote.number, quote.reason).filter { it.isNotBlank() }.joinToString(" · ")
    }

    private fun tone(outcome: ClientStory.Outcome): GeTone = when (outcome) {
        ClientStory.Outcome.WON -> GeTone.SUCCESS
        ClientStory.Outcome.REJECTED -> GeTone.DANGER
        else -> GeTone.NEUTRAL
    }

    private fun day(at: Long): String {
        val date = Instant.ofEpochMilli(at).atZone(DealReader.zone).toLocalDate()
        val today = LocalDate.now(DealReader.zone)
        return when {
            date == today -> "oggi"
            date == today.minusDays(1) -> "ieri"
            date.year == today.year -> date.format(SHORT)
            else -> date.format(YEAR)
        }
    }

    companion object {
        private const val ALL = "Tutto"
        private const val PAGE = 40
        private val SHORT = DateTimeFormatter.ofPattern("d MMM", Locale.ITALIAN)
        private val YEAR = DateTimeFormatter.ofPattern("d MMM yy", Locale.ITALIAN)
        private val LONG = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ITALIAN)
        private val FULL = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy, HH:mm", Locale.ITALIAN)

        fun open(context: Context, clientId: String) = context.startActivity(
            Intent(context, ClientStoryActivity::class.java).putExtra(Ge360Contracts.EXTRA_CLIENT_ID, clientId))
    }
}
