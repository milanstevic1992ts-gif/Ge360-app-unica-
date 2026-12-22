package it.edilmilan.ge360

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import it.edilmilan.ge360.agenda.AgendaEntry
import it.edilmilan.ge360.agenda.AgendaReminderScheduler
import it.edilmilan.ge360.agenda.AgendaStore
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.clienti.ClientProfileSheet
import it.edilmilan.ge360.clienti.ClientBackupManager
import it.edilmilan.ge360.clienti.ClientCheckInSheet
import it.edilmilan.ge360.clienti.ClientStore
import it.edilmilan.ge360.clienti.ClientsActivity
import it.edilmilan.ge360.core.common.ClientFlow
import it.edilmilan.ge360.core.common.ClientJourneyPolicy
import it.edilmilan.ge360.core.common.ClientMind
import it.edilmilan.ge360.core.common.ClientOutlook
import it.edilmilan.ge360.core.common.ClientProfile
import it.edilmilan.ge360.core.common.ClientReading
import it.edilmilan.ge360.core.common.ClientStory
import it.edilmilan.ge360.core.common.DealBoard
import it.edilmilan.ge360.core.common.FollowUpStrategy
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
                     val phone: String, val address: String, /** Prossimo passo; vuoto se non si puo' leggere. */ val next: String,
                     val person: ClientOutlook.Person, val jobs: List<ClientOutlook.Job>, /** Preventivo → cantiere. */ val quoteJobs: Map<String, String>,
                     val contacts: Int, val chance: ClientOutlook.Chance?, /** Titoli gia' in agenda. */ val planned: Set<String>,
                     /** Falso = qualche archivio non si legge: si dice, invece di mostrare zero. */ val complete: Boolean)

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
        var person = ClientOutlook.Person()
        var contacts = 0
        var complete = true
        val quoteJobs = mutableMapOf<String, String>()
        val quoteTypes = mutableMapOf<String, String>()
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
                    quoteTypes[estimate.ge360Id] = estimate.workType
                    if (estimate.jobsiteId.isNotBlank()) quoteJobs[estimate.ge360Id] = estimate.jobsiteId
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
            answers = (listOf(profile.summary()).filter { it.isNotBlank() } + profile.remember()).joinToString("\n")
            val known = reacted.sortedBy { it.createdAt }.mapNotNull { row -> ClientMind.Reaction.of(row.reason)?.let { row.createdAt to it } }
            val (who, days) = ClientOutlookReader.person(client, facts, known, mind)
            person = who
            contacts = days
            localId = client.id
            phone = client.phone.trim()
            address = client.address.trim()
            entries += ClientStory.Entry(client.createdAt, ClientStory.Kind.CONTACT, "Cliente inserito", "")
            client.fullName()
        }
        // Archivi accessori: se uno non si legge, il resto della storia si vede lo stesso.
        val planned = mutableSetOf<String>()
        runCatching {
            val now = System.currentTimeMillis()
            val agenda = AgendaStore(context).list().filter { it.clientGe360Id == clientId }
            entries += agenda.filter { it.kind == AgendaEntry.EVENT && it.dueAt in 1..now }
                .map { ClientStory.Entry(it.dueAt, ClientStory.Kind.CONTACT, it.title, it.body) }
            person = person.copy(promises = ClientOutlookReader.promises(agenda))
            planned += agenda.filter { !it.completed }.map { it.title }
        }.onFailure { complete = false }
        val jobs = runCatching {
            val own = JobsiteStore(context).use { it.list() }.filter { it.clientGe360Id == clientId }
            entries += own.map { ClientStory.Entry(it.createdAt, ClientStory.Kind.CONTACT, "Cantiere aperto", it.displayTitle()) }
            ClientOutlookReader.jobs(context, own)
        }.onFailure { complete = false }.getOrDefault(emptyList())
        val waiting = quotes.filter { it.outcome == ClientStory.Outcome.WAITING }.maxByOrNull { it.since }
        val chance = waiting?.let { quote -> runCatching {
            ClientOutlook.chance(ClientOutlookReader.similar(context, quoteTypes[quote.estimateGe360Id].orEmpty(), setOf(quote.estimateGe360Id)))
        }.onFailure { complete = false }.getOrNull() }
        return Story(name, DealReader.deals(context, clientId), quotes.sortedByDescending { it.since }, ClientStory.log(entries),
            mood, lastReaction, mind, answers, localId, phone, address,
            ClientFlow.facts(context, clientId)?.let { ClientJourneyPolicy.journey(it).next }.orEmpty(),
            person, jobs, quoteJobs, contacts, chance, planned, complete)
    }
}

/**
 * La scheda unica del cliente, la stessa da Clienti, preventivo e cantiere. Adesso:
 * prossima mossa e che cosa puo' succedere. Andamento: grafici. Consigli: breve e lungo
 * periodo, con il perche'. Storia: preventivi per esito, documenti e registro.
 * Disegno: Figma, "Clienti · Storia del cliente" e "Motore cliente".
 */
class ClientStoryActivity : BaseGeActivity() {
    private val clientId by lazy { intent.getStringExtra(Ge360Contracts.EXTRA_CLIENT_ID).orEmpty() }
    private lateinit var body: LinearLayout
    private var kind: ClientStory.Kind? = null
    private var shown = PAGE
    private lateinit var scroll: ScrollView
    private var page = NOW
    /** Preventivo o cantiere da cui si e' arrivati, e cantiere scelto. */
    private val focus by lazy { intent.getStringExtra(EXTRA_FOCUS).orEmpty() }
    private var picked = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = geScreen()
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dp(GeSpace.XXL)) }
        scroll = ScrollView(this).apply { addView(body) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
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
        body.addView(geTabRow(PAGES, page) { value ->
            page = value
            body.removeAllViews()
            render(story)
            scroll.scrollTo(0, 0)
        }, geButtonParams())
        if (!story.complete) body.addView(geSignatureText("Alcuni archivi non si leggono: qui può mancare qualcosa.", GeType.BODY_SM, true), geButtonParams())
        when (page) {
            NOW -> { contacts(story); arrivedFrom(story); promises(story); choose(story); outlook(story); now(story); trading(story) }
            TREND -> { choose(story); trend(story) }
            ADVICE -> { choose(story); advice(story); mind(story) }
            else -> history(story)
        }
    }

    /** Il cantiere di cui si parla: quello da cui si arriva, poi quello scelto, poi il primo aperto. */
    private fun job(story: ClientStoryReader.Story): ClientOutlook.Job? {
        val wanted = picked.ifBlank { story.quoteJobs[focus] ?: focus }
        return story.jobs.firstOrNull { it.id == wanted } ?: story.jobs.firstOrNull()
    }

    private fun choose(story: ClientStoryReader.Story) {
        if (story.jobs.size < 2) return
        // Due cantieri possono avere lo stesso nome: il numero li tiene distinti.
        val names = story.jobs.mapIndexed { index, job -> "${index + 1}. ${job.title}" }
        body.addView(geFilterRow(names, names[story.jobs.indexOf(job(story)).coerceAtLeast(0)]) { name ->
            picked = story.jobs[names.indexOf(name)].id
            body.removeAllViews()
            render(story)
        })
    }

    private fun arrivedFrom(story: ClientStoryReader.Story) {
        val quote = story.quotes.firstOrNull { it.estimateGe360Id == focus } ?: return
        body.addView(geSectionLabel("Preventivo da cui arrivi"))
        body.addView(geStatusRow(quote.work.ifBlank { "Preventivo " + quote.number }, detail(quote),
            SimpleEstimatePricing.money(quote.total), tone(quote.outcome)) { open(quote, story) })
    }

    private fun outlook(story: ClientStoryReader.Story) {
        val risks = ClientOutlook.risks(today(), story.person, job(story))
        val move = risks.firstOrNull { it.move.isNotBlank() }
        val next = move?.move ?: story.next
        if (next.isNotBlank()) {
            body.addView(geSectionLabel(if (move == null) "A che punto siamo" else "Prossima mossa"))
            body.addView(geStatusRow(next, move?.title.orEmpty(), "", move?.level?.let(::tone) ?: GeTone.INFO))
        }
        body.addView(geSectionLabel("Cosa può succedere"))
        if (risks.isEmpty()) body.addView(geSignatureText("Nessun segnale di rischio nei dati registrati.", GeType.BODY))
        risks.forEach { risk ->
            body.addView(geStatusRow(risk.title, risk.because, "", tone(risk.level), if (risk.contested) ({ resolve() }) else null))
            if (risk.contested) body.addView(geSecondaryButton("Segna risolta") { resolve() }, geButtonParams())
        }
        story.chance?.let {
            body.addView(geSectionLabel("Probabilità che accetti"))
            body.addView(geStatusRow(it.title(), it.because(), "", if (it.enough) GeTone.INFO else GeTone.NEUTRAL))
        }
    }

    /** Le promesse ancora da mantenere: da qui si chiudono, e contano fra quelle mantenute. */
    private fun promises(story: ClientStoryReader.Story) {
        val open = story.person.promises.filter { it.doneOn == null }.sortedBy { it.due }
        if (open.isEmpty()) return
        body.addView(geSectionLabel("Gli hai promesso"))
        open.forEach { promise ->
            val late = promise.due.isBefore(today())
            body.addView(geStatusRow(promise.text.replaceFirstChar { it.uppercase() },
                (if (late) "Era per il " else "Entro il ") + promise.due.format(LONG), "Fatto?", if (late) GeTone.DANGER else GeTone.INFO) { keep(promise) })
        }
    }

    private fun keep(promise: ClientOutlook.Promise) {
        geBottomSheet(promise.text.replaceFirstChar { it.uppercase() }, "Promessa per il " + promise.due.format(LONG)) { box, sheet ->
            var saving = false
            box.addView(gePrimaryButton("Fatto") {
                if (!saving) {
                    saving = true
                    geLoad({ AgendaStore(applicationContext).setCompleted(promise.id, true); AgendaReminderScheduler.reschedule(applicationContext) }) { result ->
                        saving = false
                        result.onSuccess { sheet.dismiss(); toast("Promessa mantenuta"); load() }.onFailure { toast("Non salvato: " + (it.message ?: "riprova")) }
                    }
                }
            }, geButtonParams())
        }.show()
    }

    /** Una contestazione resta aperta finche' non lo dici tu, con come l'hai sistemata. */
    private fun resolve() {
        geBottomSheet("Contestazione risolta", "Resta nella storia del cliente con la data di oggi") { box, sheet ->
            val how = geInput("Come l'hai risolta?", singleLine = false)
            box.addView(how)
            var saving = false
            box.addView(gePrimaryButton("Segna risolta") {
                val text = how.text.toString().trim()
                if (text.isEmpty()) how.error = "Scrivi in due parole come l'hai sistemata"
                else if (!saving) {
                    saving = true
                    geLoad({ ClientStore(applicationContext).use { it.resolveContest(clientId, text) } }) { result ->
                        saving = false
                        result.onSuccess { sheet.dismiss(); ClientBackupManager.performSoon(this); toast("Segnata come risolta"); load() }
                            .onFailure { toast("Non salvato: " + (it.message ?: "riprova")) }
                    }
                }
            }, geButtonParams())
        }.show()
    }

    private fun trading(story: ClientStoryReader.Story) {
        val rows = story.quotes.filter { it.outcome == ClientStory.Outcome.WAITING }
        if (rows.isEmpty()) return
        body.addView(geSectionLabel("In attesa · ${rows.size}"))
        waiting(rows, story)
    }

    private fun trend(story: ClientStoryReader.Story) {
        val (kept, judged) = ClientOutlook.kept(story.person.promises, today())
        body.addView(geStatRow(
            geStatTile("Promesse") { number, detail ->
                number.text = if (judged == 0) "—" else "$kept su $judged"
                detail.text = if (judged == 0) "nessuna ancora da giudicare" else "mantenute in tempo"
            },
            geStatTile("Contatti") { number, detail ->
                number.text = story.contacts.toString()
                detail.text = story.person.lastContact?.let { "ultimo il " + it.format(SHORT) } ?: "giorni segnati"
            }
        ), geButtonParams(GeSpace.MD))
        fun points(level: (ClientStory.Entry) -> Int?) = ClientOutlook.points(story.entries.sortedBy { it.at }
            .map { Instant.ofEpochMilli(it.at).atZone(DealReader.zone).toLocalDate() to level(it) })
        val moods = points { entry -> entry.mood?.let(ClientOutlook::level) }
        val heats = points { entry -> entry.heat?.let(ClientOutlook::level) }
        if (moods.size < 2 && heats.size < 2) {
            body.addView(geSectionLabel("Umore nel tempo"))
            body.addView(geSignatureText("Servono almeno due giorni segnati con «Segna com'è andata».", GeType.BODY))
        }
        chart("Umore nel tempo", ClientOutlook.MOOD_LEVELS, moods)
        chart("Temperatura della trattativa", ClientOutlook.HEAT_LEVELS, heats)

        job(story)?.let { job ->
            body.addView(geSectionLabel("Soldi · " + job.title))
            val total = job.total
            if (total == null || total <= 0) body.addView(geSignatureText("Manca il preventivo accettato collegato a questo cantiere.", GeType.BODY))
            else {
                fun bar(label: String, cents: Long) = GeBar(label, cents.toFloat() / maxOf(total, job.paid), LiveRules.euro(cents))
                body.addView(geBarList(listOf(bar("Concordato, con gli extra confermati", total), bar("Incassato", job.paid), bar("Da incassare", total - job.paid))))
                job.margin?.let { body.addView(geSignatureText("Margine stimato: ${LiveRules.euro(it)}. Le ore della squadra non sono comprese.", GeType.BODY_SM), geButtonParams()) }
            }
        }
        val topics = ClientOutlook.topics(story.mind)
        if (topics.isNotEmpty()) {
            body.addView(geSectionLabel("Di cosa parla più spesso"))
            body.addView(geBarList(topics.map { (name, times) ->
                GeBar(name, times.toFloat() / topics.first().second, if (times == 1) "1 volta" else "$times volte") }))
        }
    }

    private fun chart(title: String, levels: List<String>, points: List<ClientOutlook.Point>) {
        if (points.size < 2) return
        body.addView(geSectionLabel(title))
        body.addView(GeLevelChart(this, levels, points.map { it.level to if (it.on == today()) "Oggi" else it.on.format(AXIS) }), geButtonParams())
    }

    private fun advice(story: ClientStoryReader.Story) {
        val job = job(story)
        val short = ClientOutlook.short(today(), story.person, job)
        body.addView(geSectionLabel(if (job?.open == true) "Breve periodo · fino alla consegna" else "Breve periodo"))
        if (short.isEmpty()) body.addView(geSignatureText("Ancora niente: rispondi alle domande del sopralluogo o segna un contatto.", GeType.BODY))
        short.forEach { body.addView(geStatusRow(it.text, it.because, "", GeTone.ACCENT) { plan(story, it) }) }
        val lost = story.quotes.filter { it.outcome == ClientStory.Outcome.REJECTED || it.outcome == ClientStory.Outcome.EXPIRED }.map {
            ClientOutlook.Lost(it.work.ifBlank { "il preventivo " + it.number }, detail(it),
                Instant.ofEpochMilli(it.since).atZone(DealReader.zone).toLocalDate())
        }
        val long = ClientOutlook.long(today(), story.person, job?.end, lost)
        body.addView(geSectionLabel("Lungo periodo"))
        if (long.isEmpty()) body.addView(geSignatureText("Arrivano con la fine dei lavori e con quello che si ripete.", GeType.BODY))
        long.forEach { row ->
            val done = title(story, row) in story.planned
            body.addView(geStatusRow(row.text, row.because, if (done) "in agenda" else row.on?.format(SHORT).orEmpty(), GeTone.INFO) { plan(story, row) })
        }
        body.addView(geSignatureText(ClientOutlook.basis(story.contacts, story.jobs.size), GeType.BODY_SM), geButtonParams())
    }

    private fun title(story: ClientStoryReader.Story, row: ClientOutlook.Advice) = story.name + ": " + row.text

    /** Un consiglio serve se diventa un impegno: un tocco lo mette in agenda. */
    private fun plan(story: ClientStoryReader.Story, row: ClientOutlook.Advice) {
        val title = title(story, row)
        val on = row.on ?: FollowUpStrategy.weekday(today().plusDays(1))
        geBottomSheet(row.text, row.because) { box, sheet ->
            if (title in story.planned) { box.addView(geSignatureText("È già in agenda.", GeType.BODY, true)); return@geBottomSheet }
            var saving = false
            box.addView(gePrimaryButton("Metti in agenda · " + on.format(LONG)) {
                if (!saving) {
                    saving = true
                    geLoad({ ClientFlow.saveFollowUp(this, ClientFlow.FollowUp(clientId, title, row.because,
                        on.atTime(9, 0).atZone(DealReader.zone).toInstant().toEpochMilli())) }) { result ->
                        saving = false
                        result.onSuccess { sheet.dismiss(); toast("In agenda"); load() }.onFailure { toast("Non salvato: " + (it.message ?: "riprova")) }
                    }
                }
            }, geButtonParams())
        }.show()
    }

    private fun today(): LocalDate = LocalDate.now(DealReader.zone)

    private fun tone(level: ClientOutlook.Level): GeTone = when (level) {
        ClientOutlook.Level.HIGH -> GeTone.DANGER
        ClientOutlook.Level.WATCH -> GeTone.ACCENT
        ClientOutlook.Level.GOOD -> GeTone.SUCCESS
    }

    private fun history(story: ClientStoryReader.Story) {
        body.addView(geSecondaryButton("Cartella · Cantieri e documenti") { JobsiteFlow.folder?.invoke(this, clientId) }, geButtonParams())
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
        body.addView(gePrimaryButton("Segna com'è andata") { ClientCheckInSheet.show(this, clientId) { load() } }, geButtonParams())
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
        body.addView(geSecondaryButton(if (story.answers.isBlank()) "Rispondi alle domande del sopralluogo" else "Modifica le risposte") {
            ClientProfileSheet.show(this, story.localId) { ClientBackupManager.performSoon(this); load() }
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
        private const val EXTRA_FOCUS = "it.edilmilan.ge360.extra.CLIENT_FOCUS"
        private const val NOW = "Adesso"
        private const val TREND = "Andamento"
        private const val ADVICE = "Consigli"
        private val PAGES = listOf(NOW, TREND, ADVICE, "Storia")
        private val AXIS = DateTimeFormatter.ofPattern("d/M", Locale.ITALIAN)
        private val SHORT = DateTimeFormatter.ofPattern("d MMM", Locale.ITALIAN)
        private val YEAR = DateTimeFormatter.ofPattern("d MMM yy", Locale.ITALIAN)
        private val LONG = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ITALIAN)
        private val FULL = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy, HH:mm", Locale.ITALIAN)

        fun open(context: Context, clientId: String, focus: String = "") = context.startActivity(
            Intent(context, ClientStoryActivity::class.java).putExtra(Ge360Contracts.EXTRA_CLIENT_ID, clientId)
                .putExtra(EXTRA_FOCUS, focus))
    }
}
