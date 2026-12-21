package it.edilmilan.ge360

import it.edilmilan.ge360.core.common.WorkCalendar
import java.time.LocalDate
import java.util.Locale

/**
 * Passo 3 — "Il giorno di cantiere": cosa si fa e cosa serve, fase per fase.
 *
 * Regole pure, senza Android, con i loro test ([SiteDayPlannerTest]):
 * - quali fasi cadono in un giorno, per ogni cantiere ([phasesOn]);
 * - il carico per quel giorno ([load]): attrezzi e materiali dei pacchetti delle
 *   fasi, piu' quello che Milan ha gia' segnato per il cantiere (attrezzi da
 *   portare, richieste di materiale), con lo stato del furgone;
 * - la lista "da comprare", il testo da condividere, la notifica delle 18.
 *
 * Una fase e' il gruppo di voci della checklist con lo stesso nome di fase
 * (es. "Posa") che ha una data su quel giorno. La lista e' un aiuto, non un
 * ordine: niente viene inventato, e una fase senza pacchetto lo dice.
 */
object SiteDayPlanner {

    enum class Kind { TOOL, MATERIAL }

    /** Stati del carico: sono gli stessi della modalita' furgone, salvati sugli attrezzi del cantiere. */
    enum class State(val label: String, val resourceStatus: String) {
        TO_LOAD("Da caricare", "Da portare"),
        LOADED("Caricato", "In furgone"),
        MISSING("Manca", "Mancante"),
        TO_BUY("Da comprare", "Da comprare"),
        ON_SITE("Già in cantiere", "In cantiere")
    }

    const val TASK_TODO = "Da fare"
    const val TASK_IN_PROGRESS = "In corso"
    const val TASK_DONE = "Fatto"
    const val TASK_NOT_NEEDED = "Non necessario"

    data class Task(
        val id: String,
        val phase: String,
        val title: String,
        val detail: String = "",
        val status: String = TASK_TODO,
        val packId: String = "",
        val photoRequired: Boolean = false,
        val documentRequired: Boolean = false,
        val start: LocalDate? = null,
        val end: LocalDate? = null,
        val order: Int = 0
    ) {
        val done: Boolean get() = status == TASK_DONE
        val counts: Boolean get() = status != TASK_NOT_NEEDED
    }

    data class Site(val id: String, val code: String, val title: String, val client: String, val tasks: List<Task>)

    data class PackItem(val kind: Kind, val name: String, val unit: String = "pz", val quantity: Double = 1.0, val note: String = "")

    /** Attrezzo o materiale gia' segnato sul cantiere (archivio Attrezzi). */
    data class Resource(val id: Long, val kind: Kind, val name: String, val quantity: Double, val unit: String,
                        val status: String, val note: String = "")

    /** Richiesta di materiale aperta per il cantiere (archivio Attrezzi → Richieste). */
    data class Request(val id: Long, val kind: Kind, val name: String, val quantity: Double, val unit: String,
                       val status: String, val note: String = "")

    data class Line(
        val siteId: String,
        val siteTitle: String,
        /** Fase a cui serve; vuota per le cose segnate sul cantiere ma non legate a una fase. */
        val phase: String,
        val kind: Kind,
        val name: String,
        val quantity: Double?,
        val unit: String,
        val note: String,
        val state: State,
        /** Riga dell'archivio Attrezzi da aggiornare; null se non e' ancora mai stata toccata. */
        val resourceId: Long?,
        /** Altri cantieri dove serve lo stesso attrezzo lo stesso giorno. */
        val alsoAt: List<String> = emptyList()
    ) {
        val key: String get() = key(siteId, kind, name)
        val quantityLabel: String get() = quantity?.let { number(it) + " " + unit }.orEmpty()
    }

    data class PhaseDay(
        val site: Site,
        val phase: String,
        val tasks: List<Task>,
        val first: LocalDate,
        val last: LocalDate,
        val dayIndex: Int,
        val dayCount: Int
    ) {
        val done: Boolean get() = tasks.all { it.done }
        val packIds: List<String> get() = tasks.map { it.packId }.filter { it.isNotBlank() }.distinct()
        val title: String get() = if (tasks.size == 1) tasks.first().title else phase
        val dayLabel: String get() = "giorno $dayIndex di $dayCount"
        val photosRequired: Int get() = tasks.count { it.photoRequired && !it.done }
    }

    data class PhaseLoad(val day: PhaseDay, val lines: List<Line>, val noPack: Boolean)

    data class SiteLoad(val site: Site, val phases: List<PhaseLoad>, val other: List<Line>) {
        val lines: List<Line> get() = phases.flatMap { it.lines } + other
    }

    data class Load(val day: LocalDate, val sites: List<SiteLoad>, val undated: List<Site>) {
        val lines: List<Line> get() = sites.flatMap { it.lines }
        /** Quello che va messo sul furgone: le cose gia' in cantiere non contano. */
        val total: Int get() = lines.count { it.state != State.ON_SITE }
        val loaded: Int get() = lines.count { it.state == State.LOADED }
        val missing: Int get() = lines.count { it.state == State.MISSING }
        val toBuy: List<Line> get() = lines.filter { it.state == State.TO_BUY }
        val empty: Boolean get() = sites.isEmpty()
    }

    // ------------------------------------------------------------------
    // Fasi di un giorno
    // ------------------------------------------------------------------

    private fun weekend(day: LocalDate) = WorkCalendar.weekend(day)

    /**
     * La voce cade in [day] se il giorno sta tra inizio e fine. Sabato e domenica
     * contano solo se sono proprio la data d'inizio o di fine: una fase da venerdi'
     * a lunedi' non manda nessuno in cantiere nel weekend.
     */
    fun covers(task: Task, day: LocalDate): Boolean {
        val from = task.start ?: return false
        val to = task.end?.takeIf { !it.isBefore(from) } ?: from
        if (day.isBefore(from) || day.isAfter(to)) return false
        // Natale, Pasqua e ferie: nessuno in cantiere, anche se la data cade proprio li'.
        if (WorkCalendar.closureAt(day) != null) return false
        return !weekend(day) || day == from || day == to
    }

    /** Giorni lavorativi da [from] a [to] compresi (almeno 1). */
    fun workdays(from: LocalDate, to: LocalDate): Int {
        if (to.isBefore(from)) return 1
        var count = 0
        var day = from
        while (!day.isAfter(to)) {
            if (WorkCalendar.closureAt(day) == null && (!weekend(day) || day == from || day == to)) count++
            day = day.plusDays(1)
        }
        return maxOf(1, count)
    }

    /** Le fasi del cantiere in [day], nell'ordine della checklist. */
    fun phasesOn(site: Site, day: LocalDate): List<PhaseDay> =
        site.tasks.filter { it.counts && covers(it, day) }
            .sortedBy { it.order }
            .groupBy { it.phase.trim().ifBlank { "Lavorazioni" } }
            .map { (phase, tasks) ->
                val first = tasks.mapNotNull { it.start }.min()
                val last = tasks.mapNotNull { it.end ?: it.start }.max()
                PhaseDay(site, phase, tasks, first, last,
                    workdays(first, day).coerceAtMost(workdays(first, last)), workdays(first, last))
            }

    /** Siti con fasi da fare in [day] (le fasi gia' tutte fatte non si caricano). */
    fun activeOn(sites: List<Site>, day: LocalDate): List<PhaseDay> =
        sites.flatMap { phasesOn(it, day) }.filterNot { it.done }

    /** La prossima fase datata dopo [day] sullo stesso cantiere, per "apri la successiva". */
    fun nextPhase(site: Site, day: LocalDate): PhaseDay? =
        site.tasks.filter { it.counts && !it.done && it.start != null && it.start.isAfter(day) }
            .minByOrNull { it.start!! }
            ?.let { first -> phasesOn(site, first.start!!).firstOrNull { !it.done } }

    // ------------------------------------------------------------------
    // Il carico
    // ------------------------------------------------------------------

    private val openRequest = setOf("Richiesto", "Approvato", "Disponibile", "Comprato")
    private val requestToBuy = setOf("Richiesto", "Approvato")

    fun normalize(name: String): String = name.trim().lowercase(Locale.ITALIAN).replace(Regex("\\s+"), " ")

    fun key(siteId: String, kind: Kind, name: String): String = siteId + "|" + kind.name + "|" + normalize(name)

    /** Stato del carico letto dallo stato di un attrezzo del cantiere. */
    fun stateOf(resourceStatus: String): State = when (resourceStatus.trim()) {
        "In furgone" -> State.LOADED
        "Mancante" -> State.MISSING
        "Da comprare" -> State.TO_BUY
        "In cantiere", "Consegnato" -> State.ON_SITE
        else -> State.TO_LOAD // Da portare, Comprato (ancora da caricare), Rientrato
    }

    /**
     * Il carico per [day].
     *
     * Per ogni fase: le voci dei pacchetti, una volta sola per cantiere. Lo stato
     * viene dall'attrezzo gia' segnato sul cantiere con lo stesso nome; se non c'e',
     * da una richiesta di materiale aperta (da comprare); altrimenti "da caricare".
     * In fondo, per ogni cantiere, le altre cose gia' segnate e le richieste aperte.
     * [hidden] sono le righe che Milan ha tolto dalla lista per quel cantiere.
     */
    fun load(
        day: LocalDate,
        sites: List<Site>,
        packs: Map<String, List<PackItem>>,
        resources: Map<String, List<Resource>>,
        requests: Map<String, List<Request>>,
        hidden: Set<String> = emptySet()
    ): Load {
        val loads = sites.mapNotNull { site ->
            val phases = phasesOn(site, day).filterNot { it.done }
            if (phases.isEmpty()) return@mapNotNull null
            val res = resources[site.id].orEmpty().associateBy { key(site.id, it.kind, it.name) }
            val req = requests[site.id].orEmpty().filter { it.status.trim() in openRequest && it.name.isNotBlank() }
                .associateBy { key(site.id, it.kind, it.name) }
            val seen = mutableSetOf<String>()
            fun line(phase: String, kind: Kind, name: String, quantity: Double?, unit: String, note: String): Line? {
                val k = key(site.id, kind, name)
                if (k in hidden || !seen.add(k)) return null
                val r = res[k]
                val q = req[k]
                val state = when {
                    r != null -> stateOf(r.status)
                    q != null -> if (q.status.trim() in requestToBuy) State.TO_BUY else State.TO_LOAD
                    else -> State.TO_LOAD
                }
                val qty = r?.quantity?.takeIf { it > 0 } ?: q?.quantity?.takeIf { it > 0 }
                    ?: quantity?.takeIf { kind == Kind.MATERIAL && it > 0 }
                return Line(site.id, site.title, phase, kind, (r?.name ?: name).trim(), qty,
                    (r?.unit ?: q?.unit ?: unit).ifBlank { "pz" }, (r?.note?.ifBlank { null } ?: note).trim(), state, r?.id)
            }
            val phaseLoads = phases.map { phase ->
                val items = phase.packIds.flatMap { packs[it].orEmpty() }
                val lines = items.mapNotNull { line(phase.phase, it.kind, it.name, it.quantity, it.unit, it.note) }
                PhaseLoad(phase, lines.sortedBy { it.kind }, noPack = phase.packIds.none { packs[it].orEmpty().isNotEmpty() })
            }
            val other = buildList {
                res.values.filter { stateOf(it.status) != State.ON_SITE && it.name.isNotBlank() }.forEach {
                    line("", it.kind, it.name, it.quantity, it.unit, it.note)?.let { l -> add(l) }
                }
                req.values.forEach { line("", it.kind, it.name, it.quantity, it.unit, it.note)?.let { l -> add(l) } }
            }.sortedWith(compareBy<Line> { it.kind }.thenBy { normalize(it.name) })
            SiteLoad(site, phaseLoads, other)
        }
        // Lo stesso attrezzo in due cantieri lo stesso giorno: va detto su entrambe le righe.
        val toolSites = loads.flatMap { s -> s.lines.filter { it.kind == Kind.TOOL && it.state != State.ON_SITE }
            .map { normalize(it.name) to s.site.title } }
            .groupBy({ it.first }, { it.second })
        fun mark(l: Line) = if (l.kind != Kind.TOOL || l.state == State.ON_SITE) l
            else l.copy(alsoAt = toolSites[normalize(l.name)].orEmpty().distinct().filter { it != l.siteTitle })
        val marked = loads.map { s -> s.copy(phases = s.phases.map { p -> p.copy(lines = p.lines.map(::mark)) }, other = s.other.map(::mark)) }
        val undated = sites.filter { site -> site.tasks.any { it.counts && !it.done } && site.tasks.none { it.start != null } }
        return Load(day, marked, undated)
    }

    // ------------------------------------------------------------------
    // Testi
    // ------------------------------------------------------------------

    /** "Domani: Bagno Rossetti (posa) e Cucina Verdi (demolizione)". Null se domani non c'e' niente. */
    fun notificationTitle(load: Load): String? {
        if (load.empty) return null
        val names = load.sites.map { s -> s.site.title + " (" + s.phases.joinToString(", ") { it.day.phase.lowercase(Locale.ITALIAN) } + ")" }
        return "Domani: " + when (names.size) {
            1 -> names.first()
            2 -> names.joinToString(" e ")
            else -> names.take(2).joinToString(", ") + " e altri ${names.size - 2}"
        }
    }

    fun notificationText(load: Load): String {
        val toLoad = load.total - load.loaded
        val parts = listOfNotNull(
            if (toLoad > 0) (if (toLoad == 1) "1 cosa da caricare" else "$toLoad cose da caricare") else "tutto caricato",
            load.toBuy.size.takeIf { it > 0 }?.let { "$it da comprare" },
            load.missing.takeIf { it > 0 }?.let { "$it mancanti" }
        )
        return parts.joinToString(" · ")
    }

    /** Lista da mandare su WhatsApp a un collaboratore, o da tenere in tasca. */
    fun shareText(load: Load, dayLabel: String): String = buildString {
        append("Carico di ").append(dayLabel).append('\n')
        load.sites.forEach { s ->
            append('\n').append(s.site.title.uppercase(Locale.ITALIAN)).append('\n')
            s.phases.forEach { p ->
                append("· ").append(p.day.phase).append(" (").append(p.day.dayLabel).append(")\n")
                p.lines.filter { it.state != State.ON_SITE }.forEach { appendLine(it) }
            }
            if (s.other.isNotEmpty()) {
                append("· Altro per il cantiere\n")
                s.other.forEach { appendLine(it) }
            }
        }
        if (load.toBuy.isNotEmpty()) {
            append("\nDA COMPRARE\n")
            load.toBuy.forEach { append("☐ ").append(it.name).append(it.quantityLabel.let { q -> if (q.isBlank()) "" else " · $q" })
                .append(" · ").append(it.siteTitle).append('\n') }
        }
    }.trimEnd()

    private fun StringBuilder.appendLine(l: Line) {
        append(if (l.state == State.LOADED) "  ☑ " else "  ☐ ").append(l.name)
        if (l.quantityLabel.isNotBlank()) append(" · ").append(l.quantityLabel)
        if (l.state == State.MISSING || l.state == State.TO_BUY) append(" (").append(l.state.label.lowercase(Locale.ITALIAN)).append(')')
        append('\n')
    }

    fun number(value: Double): String =
        java.math.BigDecimal.valueOf(value).setScale(2, java.math.RoundingMode.HALF_UP)
            .stripTrailingZeros().toPlainString().replace('.', ',')
}
