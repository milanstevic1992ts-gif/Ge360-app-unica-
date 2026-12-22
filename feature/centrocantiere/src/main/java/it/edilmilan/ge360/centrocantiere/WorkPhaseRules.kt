package it.edilmilan.ge360.centrocantiere

import it.edilmilan.ge360.preventivi.BathroomTemplate
import it.edilmilan.ge360.preventivi.EstimateItem
import it.edilmilan.ge360.preventivi.RoomLump
import java.util.Locale

/**
 * Da una voce del preventivo alle voci di cantiere: in che fase si fa e quale
 * pacchetto di attrezzi serve.
 *
 * Conta il NOME della lavorazione, mai la descrizione: i testi lunghi per il
 * cliente nominano di tutto (la pitturazione parla di "prese e interruttori") e
 * porterebbero la voce nella fase sbagliata. Il bagno a corpo e' una voce sola
 * nel preventivo ma in cantiere diventa le sue fasi. Regole pure, con test.
 */
object WorkPhaseRules {
    const val SETUP = "Allestimento"
    const val CLEANING = "Pulizia"
    const val CLIENT_TRADES = "Intervento dell'idraulico e dell'elettricista"

    private data class Rule(val pattern: Regex, val phase: String, val pack: String, val photo: Boolean = false, val document: Boolean = false)
    private fun rule(pattern: String, phase: String, pack: String, photo: Boolean = false, document: Boolean = false) =
        Rule(Regex(pattern), phase, pack, photo, document)

    /** L'ordine conta: la prima che combacia. Le azioni vengono prima dei materiali. */
    private val rules = listOf(
        rule("allestiment|protezion|appartamento abitato", SETUP, "protezioni"),
        rule("pulizia|rifiuti delle lavorazioni", CLEANING, ""),
        rule("demoli|rimozion|smont|scrostat|raschiat", "Demolizione", "demolizioni", photo = true),
        rule("smaltiment|macerie|rifiut|materiali di risulta|conferiment", "Smaltimento", "demolizioni", document = true),
        rule("porta scorrevole|controtelai", "Ripristini", "porta_scorr", photo = true),
        rule("tracc|sistemazione delle malte|ripristin|muratur|murett|tramezz|intonac|massett|sottofond|autolivell|livellament|" +
            "aggrappant|vano porta|pendenz|scalino|preparazione (?:dei |del )?paviment|posa su posa|in sovrapposizione", "Ripristini", "muratura"),
        rule("idraulic|\\bscaric|tubaz|sanitari|rubinett|elettric|interrutt|punt[oi] luce|\\bprese\\b", "Impianti", "tracce", photo = true),
        rule("impermeabil|guaina|bandella|nanoflex", "Impermeabilizzazione", "impermeabilizzazione", photo = true),
        rule("controsoff", "Cartongesso", "controsoffitto", photo = true),
        rule("cartong|velett|controparet", "Cartongesso", "cartongesso", photo = true),
        rule("battiscop|\\bspc\\b|\\blvt\\b|laminat|parquet", "Posa", "spc"),
        rule("piastrell|rivestiment|gres|fugat|\\bfughe\\b|mosaic|pavimentazion|posa pav|tagli a 45", "Posa", "piastrelle"),
        rule("rasatur|stucc|cartegg", "Finiture", "rasatura"),
        rule("pittur|tintegg|imbianc|fissativ|muffa|marmorin|tadelakt|spatolat|foglia oro|finitur|sigillatur", "Finiture", "pittura")
    )

    fun classify(title: String, detail: String = "", category: String = ""): WorkflowTaskTemplate {
        val hit = sequenceOf(title, category).map { it.lowercase(Locale.ITALY) }
            .firstNotNullOfOrNull { text -> rules.firstOrNull { it.pattern.containsMatchIn(text) } }
        return if (hit == null) WorkflowTaskTemplate("Lavorazioni", title, detail)
            else WorkflowTaskTemplate(hit.phase, title, detail, hit.pack, hit.photo, hit.document)
    }

    /** Le voci di cantiere di una voce del preventivo: di solito una, le fasi per il bagno e per gli ambienti a corpo. */
    fun tasks(item: EstimateItem): List<WorkflowTaskTemplate> {
        if (RoomLump.isLump(item)) return RoomLump.parts(item).map { classify(titleOf(it), it.description, it.category) }
        if (item.priceListCode != BathroomTemplate.MAIN_CODE) return listOf(classify(titleOf(item), item.description, item.category))
        val options = BathroomTemplate.decode(item.internalNote) ?: BathroomTemplate.Options()
        val voices = BathroomTemplate.voices(options).map { (title, text) -> classify(title, text) }
        if (options.plumbing && options.electrical) return voices
        // Gli impianti fatti da altri non sono lavoro nostro, ma prima delle chiusure bisogna aspettarli.
        val who = listOfNotNull(if (!options.plumbing) "dell'idraulico" else null, if (!options.electrical) "dell'elettricista" else null)
        val wait = WorkflowTaskTemplate("Impianti", if (who.size == 2) CLIENT_TRADES else "Intervento " + who.single(),
            "A cura del cliente, escluso dal preventivo. Concorda il giorno prima di chiudere le tracce.")
        val at = voices.indexOfFirst { it.phase == "Ripristini" }.takeIf { it >= 0 } ?: voices.size
        return voices.take(at) + wait + voices.drop(at)
    }

    /** Lavoro di altri (idraulico, elettricista del cliente): si programma ma non conta nell'avanzamento. */
    fun isOthersWork(task: WorkflowTaskTemplate): Boolean = task.phase == "Impianti" && task.workPackId.isBlank() &&
        task.title.startsWith("Intervento dell")

    /** Giorni minimi di una fase del bagno a corpo, dove non ci sono m². Stima, si corregge in Piano lavorazioni. */
    fun bathroomDays(phase: String): Int = when (phase) {
        "Demolizione", "Impianti", "Ripristini", "Finiture" -> 2
        "Posa" -> 4
        else -> 0
    }

    /** Peso di ogni fase nel valore del bagno o di un ambiente a corpo (stima, modificabile in Avanzamento e SAL). */
    private val share = mapOf(SETUP to 3, "Demolizione" to 18, "Smaltimento" to 9, "Impianti" to 20, "Ripristini" to 17,
        "Posa" to 33, "Finiture" to 14, CLEANING to 6, "Cartongesso" to 20, "Impermeabilizzazione" to 8, "Lavorazioni" to 14)

    /** Divide il valore di una voce tra le sue voci di cantiere. */
    fun values(item: EstimateItem): List<Pair<WorkflowTaskTemplate, Double>> {
        val own = tasks(item).filterNot(::isOthersWork)
        if (own.size == 1) return listOf(own.single() to item.total)
        val perPhase = own.groupingBy { it.phase }.eachCount()
        val raw = own.map { (share[it.phase] ?: 5).toDouble() / perPhase.getValue(it.phase) }
        val sum = raw.sum()
        return own.mapIndexed { i, task -> task to item.total * raw[i] / sum }
    }

    private fun titleOf(item: EstimateItem) = item.name.trim().ifBlank { item.description.trim().take(90).ifBlank { "Lavorazione da preventivo" } }
}
