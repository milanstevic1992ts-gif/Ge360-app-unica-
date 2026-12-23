package it.edilmilan.ge360

import android.content.Context
import android.content.Intent
import it.edilmilan.ge360.giornata.DailyStore
import it.edilmilan.ge360.home.HomeJarvisChatView.Choice
import it.edilmilan.ge360.home.HomeJarvisChatView.Reply
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Le domande di Jarvis, una alla volta: «hai preso?», poi «chi ha lavorato?». Mai sul thread principale. */
internal class JarvisAsk(private val app: Context) {
    private sealed class Open {
        class Taken(val items: List<Errands.Item>) : Open()
        class Crew(val siteId: String, val place: String, val day: LocalDate) : Open()
    }

    @Volatile private var open: Open? = null
    /** Già chiesto in questa apertura: non si insiste. */
    private val asked = mutableSetOf<String>()

    /** La prossima domanda, o null se non c'è niente da chiedere. */
    fun next(): Reply? {
        val today = SiteDayStore.today()
        open = null
        val items = if (!asked.add("taken")) emptyList() else Errands.open(ErrandStore.list(app, today), today)
        Errands.question(items, today)?.let { question ->
            open = Open.Taken(items)
            return Reply(question, listOf(Choice("Sì, tutto") { settle(Errands.Answer(items, emptyList())) }, Choice("Non ancora") { settle(Errands.Answer(emptyList(), items)) }))
        }
        if (ZonedDateTime.now(SiteDayStore.ZONE).hour < AFTERNOON) return null
        val (siteId, place) = JarvisDay.withoutCrew(app, today).firstOrNull { asked.add(it.first) } ?: return null
        open = Open.Crew(siteId, place, today)
        val usual = usual(siteId, today)
        return Reply(DayBrief.crewQuestion(listOf(place)).orEmpty(), listOfNotNull(
            usual.takeIf { it.isNotEmpty() }?.let { rows -> Choice("Come l'ultima volta: " + CrewSay.said(rows)) { then(present(siteId, place, today, rows)) } },
            Choice("Oggi nessuno") { then(Reply("Va bene, $place resta senza presenze.")) },
            Choice("Apri la giornata") {
                app.startActivity(CloseDayActivity.launch(app, siteId, today).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                Reply("Ti apro la giornata di $place.")
            }))
    }

    /** La frase è la risposta alla domanda aperta, oppure dice da sola chi ha lavorato. Null: è un'altra cosa. */
    fun answer(text: String): Reply? {
        val now = open
        if (now is Open.Taken) Errands.answer(text, now.items)?.let { return settle(it) }
        val people = people()
        val crew = CrewSay.parse(text, people, now is Open.Crew)
        if (crew.isEmpty()) return null
        val rows = people.filter { it.id in crew }.map { it to crew.getValue(it.id) }
        // «…in via Giulia» vale più della domanda aperta. Il nome del cliente non conta: può essere anche un operaio.
        val records = ErrandStore.sites(app)
        val named = FieldOrder.siteIn(text, records.map { FieldOrder.Site(it.ge360Id, ErrandStore.label(it), listOf(it.address, it.code)) })
        val day = if ("ieri" in FieldOrder.keysOf(text)) SiteDayStore.today().minusDays(1) else SiteDayStore.today()
        if (named.size == 1) return then(present(named.single().id, named.single().label, day, rows))
        if (named.isEmpty() && now is Open.Crew) return then(present(now.siteId, now.place, day, rows))
        return Reply("In quale cantiere?", (if (named.isEmpty()) records.map { it.ge360Id to ErrandStore.label(it) } else named.map { it.id to it.label }).take(MAX_CHOICES)
            .map { (id, place) -> Choice(place) { then(present(id, place, day, rows)) } })
    }

    private fun settle(answer: Errands.Answer): Reply {
        // Una voce tolta nel frattempo non ferma le altre.
        answer.done.forEach { runCatching { ErrandStore.setDone(app, it, true) } }
        val next = if (answer.left.isEmpty()) null else ErrandStore.later(app, answer.left)
        JarvisDay.dismiss(app)
        val day = when (next) { null -> ""; SiteDayStore.today().plusDays(1) -> "domani"; else -> "il " + next.format(DateTimeFormatter.ofPattern("d MMMM", Locale.ITALIAN)) }
        return then(Reply(Errands.said(answer, day)))
    }

    /** Dopo una risposta passa alla domanda dopo, se c'è. */
    private fun then(reply: Reply): Reply {
        val following = runCatching { next() }.getOrNull() ?: return reply
        return Reply(reply.text + "\n" + following.text, reply.actions + following.actions, reply.undo)
    }

    private fun people(): List<CrewSay.Person> = DailyStore(app).use { store -> store.ensurePersonnelCatalog(); store.personnel(activeOnly = true) }
        .map { CrewSay.Person(it.ge360Id, it.name, it.name.trim().startsWith("Milan", true)) }

    private fun present(siteId: String, place: String, day: LocalDate, rows: List<Pair<CrewSay.Person, Double>>): Reply {
        val job = ErrandStore.sites(app).firstOrNull { it.ge360Id == siteId } ?: return Reply("Quel cantiere non è più aperto.")
        val now = JobsiteDayStore.people(app, siteId, day).associateBy { it.record.ge360Id }
        val works = SiteDayStore.sites(app).first.firstOrNull { it.id == siteId }?.let { JobsiteToday.dayWorks(it, day) }
        val saved = mutableListOf<Pair<CrewSay.Person, Double>>()
        val problems = mutableListOf<String>()
        rows.forEach { (person, hours) ->
            val current = now[person.id]
            when {
                current == null -> problems += "${person.name} non è tra gli operatori attivi"
                current.timer -> problems += "${person.name} ha già le ore del timer"
                !current.rated -> problems += "di ${person.name} manca la paga giornaliera"
                // Il lavoro si scrive solo quando oggi ce n'è uno solo: non si indovina.
                else -> runCatching { JobsiteDayStore.setPresence(app, job, current.record, day, hours, works?.all.orEmpty(), works?.today?.singleOrNull()?.takeIf { current.hours == null }) }
                    .onSuccess { saved += person to hours }.onFailure { problems += "${person.name}: ${it.message ?: "non salvato"}" }
            }
        }
        val text = listOfNotNull(saved.takeIf { it.isNotEmpty() }?.let { "$place: ${CrewSay.said(it)}." }, problems.takeIf { it.isNotEmpty() }?.joinToString("; ", "Non segnato: ", ".")).joinToString(" ")
        return Reply(text, undo = if (saved.isEmpty()) null else ({ saved.forEach { (person, _) -> now[person.id]?.let { JobsiteDayStore.setPresence(app, job, it.record, day, it.hours ?: 0.0) } } }))
    }

    /** Chi c'era l'ultima volta su questo cantiere, nelle ultime due settimane; se no chi era previsto oggi. */
    private fun usual(siteId: String, today: LocalDate): List<Pair<CrewSay.Person, Double>> {
        val people = people().associateBy { it.id }
        val past = DailyStore(app).use { it.sessionsForJobsite(siteId) }.filter { !it.isRunning() && it.workDate < today.toString() && it.workDate >= today.minusDays(RECENT_DAYS).toString() }
        val last = past.maxOfOrNull { it.workDate }
        val rows = past.filter { it.workDate == last }.groupBy { it.personnelId }.mapNotNull { (id, own) -> people[id]?.let { it to if (own.sumOf { s -> s.durationMinutes() } <= HALF_MINUTES) JobsiteToday.HALF else JobsiteToday.FULL } }
        return rows.ifEmpty { JobsiteDayStore.people(app, siteId, today).filter { it.planned }.mapNotNull { p -> people[p.record.ge360Id]?.let { it to JobsiteToday.FULL } } }
    }

    private companion object {
        const val AFTERNOON = 15
        const val RECENT_DAYS = 14L
        const val HALF_MINUTES = 300L
        const val MAX_CHOICES = 8
    }
}
