package it.edilmilan.ge360.preventivi

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Ambiente a corpo: si scelgono piu' lavorazioni per una stanza e il prezzo e' uno
 * solo per tutte, non uno per lavoro.
 *
 * Nel preventivo e' una voce sola, come il bagno a corpo ([BathroomTemplate]): la
 * descrizione elenca tutti i lavori compresi, il prezzo e' unico. Allestimento del
 * cantiere e smaltimento dei rifiuti sono compresi di default e si possono togliere;
 * se si toglie lo smaltimento, la nota lo dice al cliente.
 *
 * Le scelte restano nella nota interna (una riga sola), cosi' riaprendo la voce si
 * ritrova tutto e in cantiere ogni lavoro torna una voce con la sua fase.
 * Regole pure, con test ([RoomLumpTest]).
 */
object RoomLump {
    const val CODE = "AMBIENTE-CORPO"
    const val TITLE = "Lavori a corpo"
    const val CATEGORY = "Ambiente a corpo"
    const val SETUP_TITLE = "Allestimento e protezione del cantiere"
    const val WASTE_TITLE = "Smaltimento dei rifiuti secondo normativa"
    const val CLEANING_TITLE = "Pulizia finale delle aree di lavoro"
    private const val SETUP_CODE = "CAP-01"
    private const val WASTE_CODE = "CAP-03"
    private const val CLEANING_CODE = "CAP-42"
    private const val NOTE_MARKER = "[AMBIENTE A CORPO]"
    private const val REFERENCES = "Riferimenti tecnici, ove applicabili:"
    private const val FALLBACK_TEXT = "Lavorazione eseguita come concordato in sopralluogo."

    /** Questi lavori si accendono con gli interruttori, non dalla lista. */
    val SWITCH_CODES = setOf(SETUP_CODE, WASTE_CODE, CLEANING_CODE)

    /** Un lavoro compreso. [text] solo per i lavori scritti a mano con una loro descrizione. */
    data class Work(val code: String, val title: String, val text: String = "") {
        val key: String get() = code.ifBlank { "libero:" + QuickEstimateInput.normalized(title.trim()) }
    }

    data class Spec(
        val works: List<Work> = emptyList(),
        val setup: Boolean = true,
        val waste: Boolean = true,
        val cleaning: Boolean = false,
        /** m² della stanza scritti a mano, solo per il confronto con il listino ([LumpPriceCheck]). */
        val roomArea: Double = 0.0
    )

    fun isLump(item: EstimateItem): Boolean = item.priceListCode == CODE

    /** Si puo' proporre dentro un ambiente a corpo: non un altro lavoro gia' "tutto compreso". */
    fun offerable(code: String): Boolean = code !in SWITCH_CODES && code != CODE && BathroomTemplate.offerable(code) &&
        !code.startsWith("ROOM") && !code.startsWith("BAGNO-")

    /** Allestimento, smaltimento e pulizia scelti dalla lista accendono il loro interruttore; niente doppioni. */
    fun normalized(spec: Spec): Spec {
        val codes = spec.works.map { it.code }.toSet()
        return Spec(
            works = spec.works.map { it.copy(title = it.title.trim(), text = it.text.trim()) }
                .filter { it.title.isNotEmpty() && it.code !in SWITCH_CODES }.distinctBy { it.key },
            setup = spec.setup || SETUP_CODE in codes,
            waste = spec.waste || WASTE_CODE in codes,
            cleaning = spec.cleaning || CLEANING_CODE in codes,
            roomArea = spec.roomArea.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
        )
    }

    /** Tutto quello che e' compreso, nell'ordine in cui si fa in cantiere. */
    fun voices(spec: Spec): List<Work> {
        val s = normalized(spec)
        return buildList {
            if (s.setup) add(Work(SETUP_CODE, SETUP_TITLE))
            addAll(s.works.sortedBy { EstimatePaymentPlan.phaseIndex(it.title) })
            if (s.waste) add(Work(WASTE_CODE, WASTE_TITLE))
            if (s.cleaning) add(Work(CLEANING_CODE, CLEANING_TITLE))
        }
    }

    /** Cosa e' compreso e cosa no tra i servizi, detto chiaro sotto l'elenco. */
    fun note(spec: Spec): String {
        val s = normalized(spec)
        val included = listOfNotNull("l'allestimento del cantiere".takeIf { s.setup },
            "lo smaltimento dei rifiuti".takeIf { s.waste }, "la pulizia finale".takeIf { s.cleaning })
        val services = when {
            included.isEmpty() -> ""
            included.size > 1 -> ", compresi " + included.dropLast(1).joinToString(", ") + " e " + included.last()
            s.cleaning -> ", compresa " + included.single()
            else -> ", compreso " + included.single()
        }
        return "Il prezzo è unico, a corpo, per tutti i lavori elencati$services." +
            if (s.waste) "" else " Lo smaltimento dei rifiuti non è compreso."
    }

    fun description(spec: Spec): String {
        val references = linkedSetOf<String>()
        return buildString {
            append("Lavori a corpo, comprensivi di tutte le voci elencate.")
            voices(spec).forEachIndexed { i, work ->
                val (refs, text) = WorkDescriptions.forItem(work.code, work.title, work.text).lines()
                    .map { it.trim() }.filter { it.isNotEmpty() }.partition { it.startsWith(REFERENCES) }
                refs.forEach { line ->
                    references += line.removePrefix(REFERENCES).trim().removeSuffix(".").split("; ").map { it.trim() }.filter { it.isNotEmpty() }
                }
                append("\n\n").append(i + 1).append(". ").append(work.title).append(".\n")
                append(text.joinToString("\n").ifBlank { FALLBACK_TEXT })
            }
            append("\n\n").append(note(spec))
            if (references.isNotEmpty()) append("\n\n").append(REFERENCES).append(' ').append(references.joinToString("; ")).append('.')
        }
    }

    /** Sempre su una riga: la nota interna puo' avere altre righe (rilievo, prezzo da definire). */
    fun encode(spec: Spec): String {
        val s = normalized(spec)
        return "$NOTE_MARKER " + toJson(s).toString()
    }

    fun toJson(spec: Spec): JSONObject = JSONObject()
        .put("setup", spec.setup).put("waste", spec.waste).put("cleaning", spec.cleaning)
        .apply { if (spec.roomArea.isFinite() && spec.roomArea > 0.0) put("area", spec.roomArea) }
        .put("works", JSONArray(spec.works.map { w ->
            JSONObject().put("c", w.code).put("t", w.title).apply { if (w.text.isNotBlank()) put("d", w.text) }
        }))

    fun fromJson(o: JSONObject): Spec {
        val array = o.optJSONArray("works") ?: JSONArray()
        return Spec(
            works = (0 until array.length()).map { i ->
                array.getJSONObject(i).let { Work(it.optString("c"), it.getString("t"), it.optString("d")) }
            },
            setup = o.optBoolean("setup", true), waste = o.optBoolean("waste", true), cleaning = o.optBoolean("cleaning", false),
            roomArea = o.optDouble("area", 0.0)
        )
    }

    fun decode(note: String): Spec? = runCatching {
        note.lineSequence().firstOrNull { it.startsWith(NOTE_MARKER) }
            ?.let { fromJson(JSONObject(it.removePrefix(NOTE_MARKER).trim())) }
    }.getOrNull()

    /**
     * La voce del preventivo. Senza prezzo resta "da definire" e il preventivo in bozza.
     * [existing] e' la voce che si sta modificando: id e altre note restano sue.
     */
    fun item(spec: Spec, room: String, price: Double?, existing: EstimateItem? = null): EstimateItem {
        val clean = normalized(spec)
        require(clean.works.isNotEmpty()) { "Spunta almeno un lavoro" }
        val amount = price?.takeIf { it > 0.0 } ?: 0.0
        require(amount.isFinite() && amount <= SimpleEstimatePricing.MAX_VALUE) { "Prezzo non valido" }
        return (existing?.copy() ?: EstimateItem(ge360Id = UUID.randomUUID().toString())).apply {
            priceListCode = CODE
            category = CATEGORY
            name = TITLE
            this.room = room.trim()
            description = description(clean)
            quantity = 1.0
            unit = "corpo"
            priceMode = "body"
            unitPrice = amount
            included = true
            optional = false
            val others = internalNote.lineSequence().filterNot { it.startsWith(NOTE_MARKER) || it.isBlank() }.joinToString("\n")
            internalNote = SimpleEstimatePricing.withMarker(
                listOf(encode(clean), others).filter { it.isNotBlank() }.joinToString("\n"), amount <= 0.0)
            total = calculateItemTotal(this)
        }
    }

    /** I lavori compresi come voci singole, senza prezzo: per norme, guida e fasi di cantiere. */
    fun parts(item: EstimateItem): List<EstimateItem> {
        if (!isLump(item)) return listOf(item)
        val spec = decode(item.internalNote) ?: return listOf(item)
        return voices(spec).map { w ->
            item.copy(id = 0, ge360Id = "", priceListCode = w.code, name = w.title, category = "",
                description = WorkDescriptions.forItem(w.code, w.title, w.text), unitPrice = 0.0, total = 0.0, internalNote = "")
        }.ifEmpty { listOf(item) }
    }

    /**
     * I m² di ogni lavoro compreso, quando la voce nasce dal rilievo: servono a materiali e
     * durata in cantiere, il cliente non li vede. Zero se non c'e' il rilievo. Stesso ordine di [parts].
     */
    fun areas(item: EstimateItem): List<Double> {
        val surfaces = SurveyEstimateLinks.surfacesOfItem(item).filter { it.unit == SurveyEstimateContract.UNIT_AREA }
        return parts(item).map { work ->
            SurveyEstimateContract.round2(SurfaceWorkRules.refsFor(work.priceListCode, work.name, surfaces) { it.surface }.sumOf { it.quantity })
        }
    }

    /** Nelle liste dell'app: "Cucina · 6 lavori a corpo". */
    fun listTitle(item: EstimateItem): String {
        if (!isLump(item)) return item.name
        val n = decode(item.internalNote)?.works?.size ?: return item.name
        val works = if (n == 1) "1 lavoro a corpo" else "$n lavori a corpo"
        return if (item.room.isBlank()) works else "${item.room.trim()} · $works"
    }

    /** I nomi dei lavori compresi, su una riga. */
    fun workNames(item: EstimateItem): String =
        decode(item.internalNote)?.works.orEmpty().joinToString(", ") { it.title }
}
