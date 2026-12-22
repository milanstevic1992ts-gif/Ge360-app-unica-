package it.edilmilan.ge360.preventivi

import java.util.Locale

/**
 * Riferimenti normativi e tecnici citati sotto ogni lavorazione del preventivo.
 * La norma si sceglie dal titolo della lavorazione: si cita solo
 * quando la lavorazione è davvero presente nel capitolato.
 */
internal data class EstimateNorm(val key: String, val label: String, val text: String)

internal object EstimateNorms {
    private val NORMS = listOf(
        EstimateNorm("impianto_elettrico", "Riferimenti applicabili", "D.M. 37/2008; norma CEI 64-8; dichiarazione di conformità a cura di impresa abilitata."),
        EstimateNorm("impianto_idraulico", "Riferimenti applicabili", "D.M. 37/2008; intervento eseguito da impresa abilitata con dichiarazione di conformità."),
        EstimateNorm("controsoffitto", "Norme tecniche UNI / EN", "UNI 11424:2015; UNI EN 520:2009; UNI EN 13964:2014; UNI EN 14195:2015."),
        EstimateNorm("cartongesso", "Norme tecniche UNI / EN", "UNI 11424:2015; UNI EN 520:2009; UNI EN 14195:2015."),
        EstimateNorm("impermeabilizzazione", "Criteri di esecuzione", "Schede del sistema impermeabilizzante per la destinazione prevista, inclusi raccordi e tempi di posa."),
        EstimateNorm("autolivellante", "Norme tecniche UNI / EN", "UNI EN 13813 (materiali per massetti); schede tecniche del prodotto autolivellante."),
        EstimateNorm("massetto", "Norme tecniche UNI / EN", "UNI EN 13813 (materiali per massetti); schede tecniche dei prodotti."),
        EstimateNorm("pavimento_spc", "Criteri di esecuzione", "UNI EN 14041 (rivestimenti resilienti e laminati); istruzioni di posa del produttore."),
        EstimateNorm("piastrelle", "Norme tecniche UNI / EN", "UNI 11493-1:2025 (criteri per posa delle piastrellature ceramiche); UNI EN 12004-1:2017 (adesivi)."),
        EstimateNorm("smaltimento", "Riferimenti applicabili", "D.Lgs. 152/2006, artt. 188, 193 e 212; disposizioni RENTRI se applicabili."),
        EstimateNorm("movimentazione", "Riferimenti applicabili", "D.Lgs. 81/2008, artt. 168 (movimentazione manuale dei carichi) e 71 (uso delle attrezzature di lavoro)."),
        EstimateNorm("demolizione", "Riferimenti applicabili", "D.Lgs. 81/2008, artt. 150-153, per le attività di demolizione cui risultino applicabili."),
        EstimateNorm("allestimento", "Riferimenti applicabili", "D.Lgs. 81/2008, artt. 95 e 96 (nelle condizioni di applicabilità del Titolo IV)."),
        EstimateNorm("pitturazione", "Norma tecnica / materiali", "UNI EN 13300:2023 per la classificazione delle pitture per interni; schede tecniche dei prodotti."),
        EstimateNorm("pitturazione_esterna", "Norma tecnica / materiali", "UNI EN 1062-1 per la classificazione delle pitture per esterni; schede tecniche dei prodotti."),
        EstimateNorm("decorative", "Criteri di esecuzione", "Schede tecniche e ciclo applicativo del produttore della finitura decorativa; campione di colore ed effetto approvato prima dell'esecuzione."),
        EstimateNorm("serramenti", "Criteri di esecuzione", "Istruzioni di posa del produttore di porte e serramenti; UNI 11673-1 per la posa dei serramenti esterni, ove applicabile."),
        EstimateNorm("coperture", "Riferimenti applicabili", "D.Lgs. 81/2008, Titolo IV, Capo II, per i lavori in quota; istruzioni dei produttori dei materiali di copertura."),
        EstimateNorm("isolamento", "Criteri di esecuzione", "Schede tecniche e istruzioni di posa del sistema isolante previsto."),
        EstimateNorm("rasatura", "Criteri di esecuzione", "Schede tecniche dei rasanti e delle reti di armatura impiegate; UNI EN 13300:2023 per le pitture di finitura."),
        EstimateNorm("opere_murarie", "Criteri tecnici / impianti", "Schede tecniche dei materiali impiegati. Per eventuali modifiche impiantistiche, escluse salvo accordo, si applica il D.M. 37/2008."),
        EstimateNorm("preparazione", "Criteri di esecuzione", "Indicazioni tecniche dei produttori di malte, rasanti, primer e prodotti di finitura; D.Lgs. 81/2008 per la sicurezza delle lavorazioni."),
        EstimateNorm("finiture", "Tutela contrattuale", "Artt. 1667-1668 del Codice civile per le garanzie dell'appalto, ove applicabili.")
    ).associateBy { it.key }

    val UNI_KEYS = setOf("controsoffitto", "cartongesso", "autolivellante", "massetto",
        "pavimento_spc", "piastrelle", "pitturazione", "pitturazione_esterna", "rasatura", "bagno")

    /** Parole chiave → norma. L'ordine conta: le voci più specifiche vengono prima. */
    private val RULES: List<Pair<List<String>, String>> = listOf(
        listOf("elettric", "interruttor", "punto luce", "punti luce") to "impianto_elettrico",
        listOf("idraulic", "scarico", "scarichi", "rubinett", "geberit", "tubazion", "sanitari nuovi") to "impianto_idraulico",
        listOf("controsoffitt") to "controsoffitto",
        listOf("cartongess", "parete a secco", "veletta", "cassonetto", "contropareti", "controparete") to "cartongesso",
        listOf("impermeabil", "guaina", "mapelastic") to "impermeabilizzazione",
        listOf("autolivell") to "autolivellante",
        listOf("massett", "sottofondo") to "massetto",
        listOf("spc", "lvt", "laminat", "parquet flottante", "vinilic") to "pavimento_spc",
        listOf("piastrell", "rivestiment", "gres", "ceramic", "fugatur", "mosaico") to "piastrelle",
        listOf("smaltiment", "macerie", "discarica", "conferiment", "rifiuti") to "smaltimento",
        listOf("saliscale", "movimentazion", "trasporto ai piani", "carico e scarico") to "movimentazione",
        listOf("demoli", "smontaggio", "rimozione", "scrostatur") to "demolizione",
        listOf("allestiment", "protezion") to "allestimento",
        listOf("pittur", "tinteggi", "imbiancat", "antimuffa") to "pitturazione",
        listOf("rasatur", "stuccatur", "carteggiat") to "rasatura",
        listOf("tracce", "muratur", "murari", "intonac", "murett", "malte", "tramezz", "parete divisoria", "nicchia", "ripristin") to "opere_murarie",
        listOf("preparazione", "primer", "fondi", "aggrappant", "fissativ", "pendenz", "livellament", "resina") to "preparazione",
        listOf("pulizia", "finitur", "siliconatur") to "finiture"
    )

    /** Il bagno a corpo comprende più lavorazioni: si citano solo le norme di quelle comprese. */
    private fun bathroom(item: EstimateItem): EstimateNorm {
        val options = BathroomTemplate.decode(item.internalNote) ?: BathroomTemplate.Options()
        val refs = mutableListOf("UNI 11493-1:2025 (posa delle piastrellature ceramiche)", "UNI EN 12004-1:2017 (adesivi)",
            "UNI EN 13300:2023 (pitture per interni)", "D.Lgs. 152/2006, Parte IV (gestione dei rifiuti)")
        if (options.plumbing || options.electrical) refs += "D.M. 37/2008 (impianti)"
        if (options.electrical) refs += "CEI 64-8 (impianto elettrico)"
        return EstimateNorm("bagno", "Riferimenti applicabili", refs.joinToString("; ") + ".")
    }

    /** Ambiente a corpo: le norme dei lavori compresi, una volta ciascuna. */
    private fun roomLump(item: EstimateItem): EstimateNorm? {
        val texts = RoomLump.parts(item).filterNot(RoomLump::isLump).mapNotNull(::forItem).map { it.text.trim().removeSuffix(".") }.distinct()
        return if (texts.isEmpty()) null else EstimateNorm("ambiente", "Riferimenti applicabili", texts.joinToString("; ") + ".")
    }

    /** Le chiavi delle norme usate: in un ambiente a corpo sono quelle di ogni lavoro compreso. */
    fun keysFor(item: EstimateItem): Set<String> =
        if (RoomLump.isLump(item)) RoomLump.parts(item).filterNot(RoomLump::isLump).mapNotNull { forItem(it)?.key }.toSet()
        else setOfNotNull(forItem(item)?.key)

    fun forItem(item: EstimateItem): EstimateNorm? {
        if (RoomLump.isLump(item)) return roomLump(item)
        if (item.priceListCode == BathroomTemplate.MAIN_CODE) return bathroom(item)
        // Prima il nome della voce (più affidabile), poi la descrizione.
        fun match(text: String): String? {
            val t = text.lowercase(Locale.ITALY)
            return RULES.firstOrNull { (words, _) -> words.any { it in t } }?.second
        }
        val name = item.name.lowercase(Locale.ITALY)
        val point = EstimateValueGuide.classify(item)
        val key = when (point?.title) {
            "Demolizioni e rimozioni" -> "demolizione"
            "Gestione dei materiali di risulta" -> "smaltimento"
            "Impermeabilizzazione" -> "impermeabilizzazione"
            "Pitturazione" -> if (point.reference.startsWith("UNI")) "pitturazione" else "pitturazione_esterna"
            "Finiture decorative" -> "decorative"
            "Porte e serramenti" -> "serramenti"
            "Tetti e coperture" -> "coperture"
            "Isolamento" -> "isolamento"
            "Trattamento del parquet" -> "preparazione"
            "Preparazione delle superfici" -> if (EstimateChapters.isOutdoor(item)) "preparazione" else "rasatura"
            "Protezioni di cantiere" -> "allestimento"
            "Posa e rivestimenti" -> if (point.reference.isNotEmpty()) "piastrelle" else
                if (match(name) == "pavimento_spc") "pavimento_spc" else "preparazione"
            else -> match(name) ?: return null
        }
        return NORMS[key]
    }
}
