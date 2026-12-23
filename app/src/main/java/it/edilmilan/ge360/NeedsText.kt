package it.edilmilan.ge360

import it.edilmilan.ge360.SiteDayPlanner.Kind
import java.util.Locale

/**
 * «mi serve colla metro cacciavite» → tre voci: la colla da comprare, metro e
 * cacciavite da portare. Si scrive come viene: virgole, a capo, «e» oppure
 * niente. Regole pure, con test; quello che capisce male si corregge con un tocco.
 */
internal object NeedsText {
    data class Need(val name: String, val quantity: Double, val unit: String, val kind: Kind, val buy: Boolean)

    private fun words(text: String) = text.split(' ').toSet()

    /** Attrezzi: di solito ci sono gia', vanno solo portati. */
    private val tools = words("metro metri cacciavite cacciaviti giravite trapano trapani avvitatore avvitatori flex flessibile smerigliatrice " +
        "levigatrice livella livelle laser martello martelli mazzetta mazza scalpello scalpelli cazzuola cazzuole frattazzo frattazzi spatola spatole " +
        "secchio secchi mescolatore miscelatore frusta scala scale trabattello cavalletti prolunga prolunghe tagliapiastrelle seghetto sega seghe " +
        "pinza pinze tenaglia tenaglie chiave chiavi brugole aspiratore aspirapolvere demolitore tassellatore squadra staggia staggie cutter taglierino " +
        "compressore pennello pennelli rullo rulli carriola pala badile piccone faro ventosa ventose avvolgicavo idropulitrice betoniera matita")

    /** Materiali: si consumano, vanno comprati. Servono anche per capire dove comincia la voce dopo. */
    private val materials = words("colla colle stucco fugante silicone siliconi malta malte cemento sabbia ghiaia gesso rasante primer aggrappante " +
        "intonaco massetto guaina impermeabilizzante pittura idropittura smalto vernice fissativo diluente nastro teli telo viti vite tasselli tassello " +
        "chiodi fischer distanziatori cunei croci profili profilo paraspigoli lastra lastre cartongesso rete lana isolante schiuma tubo tubi raccordi " +
        "raccordo sifone rubinetto corrugato cavo cavi scatolette interruttori prese placche guanti mascherine sacchi stracci spugna spugne battiscopa " +
        "carta punta punte disco dischi lama lame batteria batterie resina acrilico marmorino")

    /** «punta trapano», «disco flex»: la parola dopo fa parte della stessa voce. */
    private val takesNext = words("punta punte disco dischi lama lame batteria batterie sacchi")
    private val joins = words("da di del della dei per a al con in x")
    private val units = mapOf("sacco" to "sacchi", "sacchi" to "sacchi", "kg" to "kg", "chili" to "kg", "m" to "m", "mt" to "m", "metri" to "m",
        "mq" to "m²", "m²" to "m²", "m2" to "m²", "l" to "l", "lt" to "l", "litri" to "l", "pz" to "pz", "pezzi" to "pz", "barre" to "barre",
        "barra" to "barre", "rotolo" to "rotoli", "rotoli" to "rotoli", "scatola" to "scatole", "scatole" to "scatole", "tubetto" to "tubetti",
        "tubetti" to "tubetti", "confezione" to "confezioni", "confezioni" to "confezioni")

    private val opening = Regex("^\\s*(?:(?:mi|ci)\\s+)?(serve|servono|manca|mancano|occorre|occorrono|portare|prendere|comprare)\\b[\\s:]*", RegexOption.IGNORE_CASE)
    private val closing = Regex("\\s+(?:per|in|a|al)\\s+(?:(?:quel|questo|il)\\s+)?cantiere\\s*[.!]?\\s*$", RegexOption.IGNORE_CASE)
    private val separators = Regex("(?<!\\d),|,(?!\\d)|[;\\n•+]|\\s+e\\s+", RegexOption.IGNORE_CASE)
    private val leading = Regex("^(\\d+(?:[.,]\\d+)?)\\s*(.*)$")
    private val trailing = Regex("^(.+?)\\s+(?:x\\s*)?(\\d+(?:[.,]\\d+)?)\\s*(\\S+)?$", RegexOption.IGNORE_CASE)

    /** Due parole che insieme sono un attrezzo solo. */
    private val pairs = words("martello-demolitore martello-tassellatore martello-pneumatico trapano-avvitatore trapano-tassellatore trapano-miscelatore " +
        "sega-cutter pistola-silicone scala-trabattello pennello-rullo nastro-carta carta-vetro teli-nylon telo-nylon tubo-corrugato rete-intonaco lana-roccia")

    private fun low(word: String) = word.lowercase(Locale.ITALIAN).trim('.', '!', '?', ':')
    private fun head(word: String) = low(word).let { it in tools || it in materials }
    /** Vero se la parola, da sola, e' un attrezzo o un materiale. */
    fun isThing(word: String) = head(word)
    fun isUnit(word: String) = low(word) in units
    private fun number(word: String) = word.replace(',', '.').toDoubleOrNull()

    /** [known]: nomi dei pacchetti di lavoro, per riconoscere gli attrezzi che Milan ha gia' chiamato per nome. */
    fun parse(text: String, known: Map<String, Kind> = emptyMap()): List<Need> {
        val verb = opening.find(text)
        val order = verb?.groupValues?.get(1)?.lowercase(Locale.ITALIAN)
        val clean = text.substring(verb?.range?.last?.plus(1) ?: 0).replace(closing, "")
        return clean.split(separators).flatMap(::pieces).mapNotNull { piece ->
            val (name, quantity, unit) = measure(piece)
            if (name.isBlank()) return@mapNotNull null
            val first = name.split(' ').map(::low).firstOrNull { it in tools || it in materials }
            val kind = known[SiteDayPlanner.normalize(name)] ?: if (first in tools) Kind.TOOL else Kind.MATERIAL
            Need(name.replaceFirstChar { it.uppercase() }, quantity, unit, kind,
                buy = when (order) { "comprare" -> true; "portare" -> false; else -> kind == Kind.MATERIAL })
        }.distinctBy { SiteDayPlanner.normalize(it.name) }
    }

    /** Senza virgole: ogni parola che e' un attrezzo o un materiale comincia una voce nuova. */
    private fun pieces(chunk: String): List<String> {
        val all = chunk.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        val out = mutableListOf<MutableList<String>>()
        all.forEachIndexed { i, word ->
            val current = out.lastOrNull()
            val before = all.getOrNull(i - 1)?.let(::low)
            val next = all.getOrNull(i + 1)
            val hasHead = current?.any { head(it) && low(it) !in units.keys } == true
            val starts = when {
                current == null -> true
                !hasHead || before in joins || "$before-${low(word)}" in pairs || before in takesNext && current.size == 1 -> false
                number(word) != null && next != null -> {
                    val after = all.getOrNull(i + 2)
                    if (low(next) in units) after != null && (head(after) || low(after) == "di") else head(next)
                }
                // «2 sacchi colla», «5 metri corrugato»: l'unita' non e' una voce.
                before != null && number(before) != null && low(word) in units -> false
                else -> head(word)
            }
            if (starts) out += mutableListOf(word) else current!! += word
        }
        return out.map { it.joinToString(" ") }
    }

    private fun measure(piece: String): Triple<String, Double, String> {
        val text = piece.trim().trim('.', '!', ':', '-').trim()
        leading.find(text)?.let { match ->
            val quantity = number(match.groupValues[1]) ?: 1.0
            val rest = match.groupValues[2].trim().split(' ').filter { it.isNotBlank() }
            val unit = rest.firstOrNull()?.let { units[low(it)] }
            if (rest.isEmpty() || quantity <= 0) return Triple("", 1.0, "pz")
            return if (unit != null && rest.size > 1) Triple(rest.drop(if (low(rest[1]) == "di") 2 else 1).joinToString(" "), quantity, unit)
            else Triple(rest.joinToString(" "), quantity, "pz")
        }
        trailing.find(text)?.let { match ->
            val quantity = number(match.groupValues[2]) ?: 0.0
            val unit = units[low(match.groupValues[3])]
            val times = Regex("\\sx\\s*\\d", RegexOption.IGNORE_CASE).containsMatchIn(text)
            // «tasselli da 8» e «viti 4 x 40» sono misure, non quantita'.
            if (quantity > 0 && unit != null) return Triple(match.groupValues[1], quantity, unit)
            if (quantity > 0 && times && match.groupValues[3].isBlank() && !match.groupValues[1].last().isDigit()) return Triple(match.groupValues[1], quantity, "pz")
        }
        return Triple(text, 1.0, "pz")
    }
}
