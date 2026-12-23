package it.edilmilan.ge360

import java.text.Normalizer
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/**
 * «cantiere via Roma portare il martello demolitore» detto in fretta: quale cantiere, cosa fare, quali cose.
 *
 * Capisce prima con regole e confronto approssimato, senza modello e senza rete, come fanno gli assistenti di casa
 * (Home Assistant): quello che non è chiaro resta a ULTRON. Senza Android, con test.
 */
internal object FieldOrder {
    enum class Action { ADD, REMOVE, DONE, SHOW }
    enum class Shelf { BRING, BUY, ANY, TODO }

    data class Site(val id: String, val label: String, val names: List<String>)

    /**
     * [sites] uno solo: è lui. Più di uno: si chiede quale. Vuoto: non detto, oppure [siteUnknown] se detto ma non trovato.
     * [words] sono le cose così come dette, per cercarle tra quelle in lista.
     */
    data class Order(val action: Action, val shelf: Shelf, val sites: List<Site>, val siteUnknown: Boolean, val words: String,
                     val needs: List<NeedsText.Need>, val title: String, val due: LocalDate?, val everything: Boolean = false)

    private data class Word(val raw: String, val key: String)

    private val roads = set("via viale piazza piazzale corso largo vicolo strada riva androna")
    private val links = set("in da dal dalla dai per a al alla allo di del della il lo la i gli le nel nella sul sulla presso x")
    private val generic = set("bagno bagni cucina casa appartamento terrazza terrazzo balcone camera salotto ristrutturazione rifacimento lavori lavoro cantiere " +
        "condominio villa negozio ufficio pavimento pavimenti pittura tinteggiatura facciata completo nuovo trieste famiglia signor signora sig studio") + roads + links
    private val remove = set("togli togliere toglimi leva levare levami cancella cancellare cancellami elimina eliminare rimuovi rimuovere depenna depennare")
    private val done = set("portato portata portati portate comprato comprata comprati comprate preso presa presi prese caricato caricata caricati caricate " +
        "consegnato arrivato arrivata arrivati arrivate fatto fatta fatti fatte")
    private val buy = set("compro compriamo compra comprare comprami ordina ordinare acquistare acquista manca mancano finita finiti finite")
    private val bring = set("porto prendo prendiamo porta portare portami portiamo prendi prendere prendimi carica caricare")
    private val need = set("serve servono occorre occorrono serviva servivano")
    private val lead = set("devi puoi ricordami ricorda ricordati ricordare promemoria devo dobbiamo bisogna segna segnare segnami aggiungi aggiungere annota appunta scrivi metti " +
        "mettere mettimi andare vado passare passo jarvis ok ehi allora senti poi anche ancora mi ci li subito urgente favore piacere per lista")
    private val asks = set("cosa che quali quale lista elenco dimmi leggimi leggi mostrami mostra vedere")
    private val wonder = set("quanto quanta quanti quante perche come quando chi")
    /** Lavori d'altro tipo: un messaggio o un conto non sono cose da mettere in lista. */
    private val elsewhere = set("messaggio messaggi mail email whatsapp preventivo preventivi fattura fatture spesa spese pagamento incasso")
    private val doing = set("chiama avvisa controlla misura pulisci monta smonta finisci sistema chiudi apri verifica fissa richiama")
    private val notVerbs = set("mare lavare secchiere cantiere cantieri barriere lamiere cerniere saracinesche braciere solaio paniere bicchiere collare raschiare")
    private val articles = set("il lo la i gli le un uno una l")
    private val numbers = listOf("zero", "uno", "due", "tre", "quattro", "cinque", "sei", "sette", "otto", "nove", "dieci", "undici", "dodici", "tredici", "quattordici",
        "quindici", "sedici", "diciassette", "diciotto", "diciannove", "venti").withIndex().drop(2).associate { it.value to it.index } +
        mapOf("trenta" to 30, "quaranta" to 40, "cinquanta" to 50, "cento" to 100)
    private val weekdays = mapOf("lunedi" to DayOfWeek.MONDAY, "martedi" to DayOfWeek.TUESDAY, "mercoledi" to DayOfWeek.WEDNESDAY, "giovedi" to DayOfWeek.THURSDAY,
        "venerdi" to DayOfWeek.FRIDAY, "sabato" to DayOfWeek.SATURDAY, "domenica" to DayOfWeek.SUNDAY)

    fun parse(spoken: String, sites: List<Site>, known: Map<String, SiteDayPlanner.Kind>, today: LocalDate): List<Order> {
        val all = words(spoken.replace(forget, "ricordami ").replace(note, "segna "))
        if (all.isEmpty() || all.size > 40 || fold(all.first().key) == "ultron" || wonder.any { w -> all.any { it.key == w } }) return emptyList()
        if (all.any { it.key in elsewhere }) return emptyList()
        if ("non" in keys(all) && keys(all).any { it in done }) return emptyList()

        val whole = keys(all)
        // «ricordati che domani devo portare…» non è una domanda, «cosa devo portare» sì.
        val asking = whole.dropWhile { it in setOf("jarvis", "ok", "ehi", "allora", "senti", "e", "mi", "ma") }.firstOrNull() in asks ||
            "cosa" in whole.take(4) && whole.none { it.startsWith("ricord") || it.startsWith("segna") }
        if (asking && whole.any { it in buy || it in bring || it in need || it == "fare" || it == "lista" || it == "elenco" }) {
            val place = findSite(all, sites)
            val (due, rest) = findDay(place.rest, today)
            val shelf = when {
                keys(rest).any { it == "fare" } -> Shelf.TODO
                keys(rest).any { it in buy } -> Shelf.BUY
                keys(rest).any { it in bring } -> Shelf.BRING
                else -> Shelf.ANY
            }
            // «cosa devo fare oggi» senza cantiere è un'altra domanda.
            if (shelf == Shelf.TODO && place.found.isEmpty() && !place.unknown) return emptyList()
            return listOf(Order(Action.SHOW, shelf, place.found, place.unknown, "", emptyList(), "", due))
        }
        var last: Pair<Place, LocalDate?>? = null
        val orders = parts(all).map { part ->
            val found = findSite(part, sites)
            if (found.mixed) return emptyList()
            val (day, rest) = findDay(found.rest, today)
            // «e comprare la pittura»: stesso cantiere e stesso giorno di prima, se non ne dice altri.
            val same = last?.takeIf { found.found.isEmpty() && !found.unknown }
            val place = same?.first ?: found
            val due = day ?: same?.second
            last = place to due
            order(rest.dropLastWhile { it.key == "e" || it.key == "poi" || it.key == "," }, place, known, due, place.found.isNotEmpty() || place.unknown)
        }
        // Un pezzo non capito: meglio passare tutta la frase che farne metà.
        return if (orders.isEmpty() || orders.any { it == null }) emptyList() else orders.filterNotNull()
    }

    private fun order(clause: List<Word>, place: Place, known: Map<String, SiteDayPlanner.Kind>, due: LocalDate?, said: Boolean): Order? {
        val keys = keys(clause)
        val negative = keys.windowed(2).any { (a, b) -> a == "non" && (b in need || b in bring || b in buy || b == "mi") }
        // «portare via le macerie» è un lavoro, non una cosa da portare.
        val away = keys.windowed(2).any { (a, b) -> a in setOf("portare", "porta") && b == "via" }
        val explicitTodo = away || keys.windowed(2).any { it == listOf("da", "fare") }
        val action = when {
            negative || keys.any { it in remove } -> Action.REMOVE
            !explicitTodo && keys.any { it in done } -> Action.DONE
            else -> Action.ADD
        }
        val asked = keys.any { it in lead }
        var shelf = when {
            explicitTodo -> Shelf.TODO
            keys.any { it in buy } || keys.windowed(2).any { it[0] == "finito" && it[1] in articles } -> Shelf.BUY
            keys.any { it in bring } -> Shelf.BRING
            keys.any { it in need } || keys.windowed(2).any { it[0] == "ci" && it[1] in setOf("vuole", "vogliono") } -> Shelf.ANY
            else -> null
        }
        val verbs = buy + bring + need + remove + done + setOf("non", "finito", "vuole", "vogliono")
        val things = clause.dropWhile { it.key in lead || it.key in links || it.key in articles }.filterNot { it.key in verbs || again.matches(it.key) }
        val clean = things.dropWhile { it.key in lead || it.key in links || it.key in articles || it.key in setOf("gia", "ho", "abbiamo", "piu", "e", "che") }
            .dropLastWhile { it.key in links || it.key in articles || it.key in setOf("gia", "piu", "lista", "ho", "e") }
        val spoken = clean.joinToString(" ") { it.raw }.replace("' ", "'")
        val everything = action != Action.ADD && clean.any { it.key == "tutto" || it.key == "tutte" || it.key == "tutti" } && clean.size <= 2
        if (clean.isEmpty()) return null

        val needs = if (away) emptyList() else things(clean, known, shelf)
        if (shelf == null && action == Action.ADD) {
            val first = clean.first().key
            val work = infinitive(first) || first in doing
            shelf = when {
                !work && needs.isNotEmpty() && needs.all { recognised(it.name, known) } -> Shelf.ANY
                work && (said || asked) -> Shelf.TODO
                said && clean.size > 1 && keys.any { k -> listOf("ricord", "segna", "annota", "appunta", "aggiung", "promemoria").any { k.startsWith(it) } } -> Shelf.TODO
                asked && keys.any { it == "ricordami" || it == "promemoria" || it == "ricordati" } -> Shelf.TODO
                else -> return null
            }
        }
        // Senza sapere il cantiere, una riga da togliere si cerca ovunque; una da aggiungere no: si chiede.
        if (shelf == Shelf.TODO || shelf == null) {
            val title = clause.dropWhile { it.key in lead || it.key in links || it.key in articles }.let { list ->
                if (explicitTodo) list.filterIndexed { i, w -> !(w.key == "fare" && list.getOrNull(i - 1)?.key == "da" || w.key == "da" && list.getOrNull(i + 1)?.key == "fare") } else list
            }.dropWhile { it.key == "che" }.let { list -> if (explicitTodo && !away && list.firstOrNull()?.key == "fare") list.drop(1) else list }
                .dropWhile { it.key in lead || it.key in links || it.key in articles }.dropLastWhile { it.key in links }.joinToString(" ") { it.raw }.replace("' ", "'")
            if (action == Action.ADD) return if (title.length < 3) null
                else Order(action, Shelf.TODO, place.found, place.unknown, spoken, emptyList(), title.replaceFirstChar { it.titlecase(Locale.ITALIAN) }, due)
            return Order(action, Shelf.ANY, place.found, place.unknown, spoken, needs, "", due, everything)
        }
        if (needs.isEmpty() && !everything) return null
        return Order(action, shelf, place.found, place.unknown, spoken, needs, "", due, everything)
    }

    // --- cantiere -----------------------------------------------------------------------------------------------------

    /** [mixed]: due cantieri diversi nello stesso pezzo, non si sa quale cosa va dove. */
    private class Place(val found: List<Site>, val unknown: Boolean, val rest: List<Word>, val mixed: Boolean = false)

    /** Conta le parole che distinguono un cantiere dagli altri: «Roma» vale, «bagno» no. Un nome storpiato vale quasi uguale. */
    private fun findSite(all: List<Word>, sites: List<Site>): Place {
        val names = sites.associateWith { site -> site.names.flatMap { name -> words(name).map { it.key } }.distinct() }
        val common = names.values.flatten().groupingBy { it }.eachCount()
        val marker = all.indexOfFirst { it.key == "cantiere" || it.key in roads }
        val task = all.any { infinitive(it.key) && it.key !in bring && it.key !in buy && it.key !in remove } || all.any { it.key in doing }

        fun hits(site: Site): Pair<Double, Set<Int>> {
            var score = 0.0
            val used = mutableSetOf<Int>()
            all.forEachIndexed { i, word ->
                if (word.key.length < 3 || word.key in verbsAndDays || NeedsText.isThing(word.key)) return@forEachIndexed
                val close = all.subList((i - 2).coerceAtLeast(0), i).any { it.key == "cantiere" || it.key in roads } || all.getOrNull(i - 1)?.key in links
                // «chiamare Marco»: Marco è chi si chiama, non il cantiere.
                if (task && !close && i > 1) return@forEachIndexed
                val best = names.getValue(site).maxOfOrNull { name ->
                    val like = likeness(word.key, name)
                    if (like == 0.0) 0.0 else if (name in generic) (if (i > 0 && all[i - 1].key == "cantiere") 0.3 * like else 0.0) else like / common.getValue(name).coerceAtMost(3).let { if (it == 1) 1.0 else 0.9 }.let { 1 / it }
                } ?: 0.0
                if (best > 0) { score += best; used += i }
            }
            if (used.isNotEmpty()) all.forEachIndexed { i, word ->
                if (word.key.toIntOrNull() != null && word.key in names.getValue(site) && used.any { kotlin.math.abs(it - i) <= 2 }) { score += 0.5; used += i }
            }
            return score to used
        }

        val scored = sites.map { it to hits(it) }.filter { it.second.first > 0 }.sortedByDescending { it.second.first }
        if (scored.isEmpty()) {
            if (marker < 0) return Place(emptyList(), false, all)
            // «cantiere Bianchi» che non esiste: si toglie il nome e si chiede quale.
            val from = marker
            var to = from + 1
            while (to < all.size && to <= from + 3 && all[to].key !in verbsAndDays && !infinitive(all[to].key) && !NeedsText.isThing(all[to].key) && all[to].key !in articles) to++
            return Place(emptyList(), true, all.filterIndexed { i, _ -> i !in from until to }.let { trimLinks(it, from) })
        }
        val top = scored.first().second.first
        val close = scored.takeWhile { it.second.first >= top - 0.1 }
        val used = close.flatMap { it.second.second }.toMutableSet()
        val mixed = close.size > 1 && close.drop(1).any { it.second.second.intersect(close.first().second.second).isEmpty() }
        val own = close.flatMap { names.getValue(it.first) }.toSet()
        // Via «via», «cantiere», «in» prima del nome, e il numero civico dopo.
        used.toList().forEach { start ->
            var i = start - 1
            while (i >= 0 && (all[i].key == "cantiere" || all[i].key in roads || all[i].key in links || all[i].key == "casa" || i in used ||
                all[i].key in own || all.getOrNull(i - 1)?.key in roads)) used += i--
            i = start + 1
            while (i < all.size && all[i].key.toIntOrNull() != null && all.getOrNull(i + 1)?.let { it.key in verbsAndDays || infinitive(it.key) || it.key in links } != false) used += i++
        }
        if (marker >= 0 && all[marker].key == "cantiere") used += marker
        return Place(close.map { it.first }, false, all.filterIndexed { i, _ -> i !in used }, mixed)
    }

    private fun trimLinks(all: List<Word>, at: Int): List<Word> {
        var end = at
        while (end > 0 && all.getOrNull(end - 1)?.key in links) end--
        return all.filterIndexed { i, _ -> i !in end until at }
    }

    private val forget = Regex("\\bnon (?:mi )?(?:far(?:mi)? )?dimentic\\w+(?: di)?\\b", RegexOption.IGNORE_CASE)
    private val note = Regex("\\bprendi(?:ti)? (?:nota|appunto)\\b", RegexOption.IGNORE_CASE)
    /** «… e portarli domani»: ripete le cose già dette. */
    private val again = Regex("(?:port|prend|compr|caric)[ae]r(?:l[oaie]|mel[oaie])")
    private val verbsAndDays = remove + done + buy + bring + need + lead + asks + doing + weekdays.keys + setOf("oggi", "domani", "dopodomani", "domattina", "fare", "non", "gia")

    // --- giorno -------------------------------------------------------------------------------------------------------

    private fun findDay(all: List<Word>, today: LocalDate): Pair<LocalDate?, List<Word>> {
        val at = all.indexOfFirst { it.key in weekdays || it.key in setOf("oggi", "domani", "dopodomani", "domattina") }
        if (at < 0) return null to all
        val due = when (all[at].key) {
            "oggi" -> today
            "domani", "domattina" -> today.plusDays(1)
            "dopodomani" -> today.plusDays(2)
            else -> today.with(TemporalAdjusters.next(weekdays.getValue(all[at].key)))
        }
        var from = at
        while (from > 0 && all[from - 1].key in setOf("per", "entro", "di", "a", "x")) from--
        val to = if (all.getOrNull(at + 1)?.key in setOf("mattina", "sera", "pomeriggio", "prossimo")) at + 2 else at + 1
        return due to all.filterIndexed { i, _ -> i !in from until to }
    }

    // --- cose ---------------------------------------------------------------------------------------------------------

    /** «domani in via Roma devo portare colla devo comprare pittura per via Giulia»: due ordini, ognuno col suo cantiere. */
    private fun parts(all: List<Word>): List<List<Word>> {
        val cuts = mutableListOf(0)
        var verb = false
        fun place(i: Int) = all[i].key == "cantiere" || all[i].key in roads
        all.forEachIndexed { i, word ->
            val before = all.getOrNull(i - 1)?.key
            val strong = word.key in buy || word.key in bring || word.key in remove || word.key in done || word.key in need
            val work = infinitive(word.key) && word.key !in lead && (before == "e" || before == "," || before == "poi" || before in lead)
            val more = word.key in setOf("aggiungi", "aggiungere", "metti", "segna") && (before == "e" || before == "," || before == "poi")
            if (!strong && !work && !more) return@forEachIndexed
            if (verb && before != "non") {
                var at = i
                fun back() { while (at > cuts.last() + 1 && (all[at - 1].key in lead || all[at - 1].key in setOf("e", ",", "poi", "non") || all[at - 1].key in links)) at-- }
                back()
                // «… via Giulia comprare»: la via è del pezzo nuovo solo se quello di prima ha già la sua.
                val named = (at - 1 downTo maxOf(cuts.last() + 1, at - 5)).firstOrNull(::place)
                if (named != null && (cuts.last() until named - 3).any(::place)) { at = named; if (all[at - 1].key == "cantiere") at--; back() }
                if (at > cuts.last()) cuts += at
            }
            verb = true
        }
        return cuts.mapIndexed { n, from -> all.subList(from, cuts.getOrNull(n + 1) ?: all.size) }
            .map { part -> part.dropWhile { it.key == "e" || it.key == "," || it.key == "poi" } }.filter { it.isNotEmpty() }
    }

    private fun things(clean: List<Word>, known: Map<String, SiteDayPlanner.Kind>, shelf: Shelf?): List<NeedsText.Need> {
        // «una scatola di viti» è una quantità anche senza numero.
        val text = clean.filterNot { it.key in articles }.let { list -> list.flatMapIndexed { i, w ->
            val before = list.getOrNull(i - 1)?.key
            if (NeedsText.isUnit(w.key) && list.getOrNull(i + 1)?.key == "di" && before !in numbers && before?.toDoubleOrNull() == null) listOf(Word("1", "1"), w) else listOf(w) } }
            .joinToString(" ") { numbers[it.key]?.toString() ?: it.raw }
        val verb = when (shelf) { Shelf.BUY -> "comprare "; Shelf.BRING -> "portare "; else -> "" }
        return NeedsText.parse(verb + text, known).map { found ->
            val name = found.name.split(' ').dropWhile { fold(it) in links || fold(it) in lead }.joinToString(" ").replaceFirstChar { it.uppercase() }
            // «martello demolitor»: se somiglia a un nome che c'è già, è quello.
            // «il demolitore» è il martello demolitore; «la colla» invece può essere tante cose.
            val same = known.keys.filter { likeness(plain(it), plain(name)) >= 0.86 }.maxByOrNull { likeness(plain(it), plain(name)) }
                ?: known.keys.filter { known[it] == SiteDayPlanner.Kind.TOOL && ' ' in it && plain(it.substringAfterLast(' ')) == plain(name) }.singleOrNull()
            found.copy(name = same?.replaceFirstChar { it.uppercase() } ?: name, kind = same?.let { known[it] } ?: found.kind)
        }.filter { it.name.length > 1 }
    }

    private fun recognised(name: String, known: Map<String, SiteDayPlanner.Kind>) =
        SiteDayPlanner.normalize(name) in known || name.split(' ').any { NeedsText.isThing(plain(it)) }

    /** La riga in lista di cui sta parlando: «demolitore» trova «Martello demolitore». Più di una quando non si capisce. */
    fun <T> pick(spoken: String, rows: List<T>, name: (T) -> String): List<T> {
        val wanted = words(spoken).map { it.key }.filterNot { it in articles || it in links || it.length < 3 }
        if (wanted.isEmpty()) return emptyList()
        val scored = rows.map { row ->
            val parts = words(name(row)).map { it.key }.filter { it.length >= 3 }
            row to wanted.sumOf { w -> parts.maxOfOrNull { likeness(w, it) } ?: 0.0 } / wanted.size + if (parts.size == wanted.size) 0.05 else 0.0
        }.filter { it.second >= 0.6 }.sortedByDescending { it.second }
        return scored.takeWhile { it.second >= scored.first().second - 0.04 }.map { it.first }
    }

    // --- parole -------------------------------------------------------------------------------------------------------

    fun keysOf(text: String): List<String> = keys(words(text))
    fun numberOf(word: String): Int? = numbers[word]

    /** Il cantiere nominato in una frase che non è un ordine, e niente altro. */
    fun siteIn(spoken: String, sites: List<Site>): List<Site> = findSite(words(spoken), sites).found

    private fun set(text: String) = text.split(' ').filter { it.isNotBlank() }.toSet()
    private fun keys(all: List<Word>) = all.map { it.key }

    /** «l'idraulico» sono due parole; la virgola resta, perché divide le cose. */
    private fun words(text: String): List<Word> = text.replace('’', '\'').replace(Regex("(?<=[A-Za-zÀ-ÿ])'(?=[A-Za-zÀ-ÿ])"), "' ")
        .replace(Regex("(?<!\\d)([,;:])|([,;:])(?!\\d)"), " , ").replace(Regex("[?!«»\"()]|\\.(?!\\d)"), " ").trim().split(Regex("\\s+"))
        .filter { it.isNotBlank() }.map { Word(it, plain(it)) }.filter { it.key.isNotEmpty() || it.raw == "," }.map { if (it.raw == ",") Word(",", ",") else it }

    private fun plain(word: String): String = Normalizer.normalize(word.lowercase(Locale.ITALIAN), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").replace(Regex("[^a-z0-9., ²x-]"), "").trim(',', '.', '-')

    private fun infinitive(key: String) = key.length > 5 && key.takeLast(3) in setOf("are", "ere", "ire") && key !in notVerbs && !NeedsText.isThing(key)

    /** Come suona: doppie, h e lettere straniere non contano. Trieste è piena di nomi che la dettatura scrive a modo suo. */
    private fun fold(key: String): String = plain(key).replace("h", "").replace('k', 'c').replace('j', 'i').replace('y', 'i').replace('w', 'v').replace("cs", "x")
        .replace("sc", "s").replace("ic$".toRegex(), "ich").replace(Regex("(.)\\1+"), "$1")

    /** 1 uguale, 0 diverso. Le parole corte devono essere uguali: «Roma» non è «Rosa». */
    fun likeness(one: String, two: String): Double {
        if (one == two) return 1.0
        val a = fold(one); val b = fold(two)
        if (a == b) return 0.97
        val long = maxOf(a.length, b.length)
        if (long < 5 || kotlin.math.abs(a.length - b.length) > 2 || a.any { it.isDigit() } || b.any { it.isDigit() }) return 0.0
        val like = 1.0 - distance(a, b).toDouble() / long
        return if (like >= if (long < 7) 0.8 else 0.75) like else 0.0
    }

    private fun distance(a: String, b: String): Int {
        var row = IntArray(b.length + 1) { it }
        a.forEachIndexed { i, x ->
            val next = IntArray(b.length + 1); next[0] = i + 1
            b.forEachIndexed { j, y -> next[j + 1] = minOf(next[j] + 1, row[j + 1] + 1, row[j] + if (x == y) 0 else 1) }
            row = next
        }
        return row[b.length]
    }
}
