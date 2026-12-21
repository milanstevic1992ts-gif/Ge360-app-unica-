package it.edilmilan.ge360.preventivi

import java.util.Locale

/** Guida visibile al cliente. Non modifica prezzi, descrizioni o condizioni. */
internal object EstimateValueGuide {
    const val TITLE = "Cosa valutare nel preventivo"
    const val INTRO = "Per confrontare due offerte, verifica che riguardino gli stessi ambienti e le stesse lavorazioni. I dettagli e i limiti di ogni voce sono nel capitolato."

    data class Point(val title: String, val benefit: String, val check: String)
    private class Rule(pattern: String, val point: Point) {
        val matches = Regex("\\b(?:$pattern)")
    }

    // Si usa il titolo effettivo, anche dopo modifiche manuali. Una citazione
    // nelle note, in una descrizione o in una categoria non è una voce offerta.
    private val rules = listOf(
        Rule("protezion|allestimento e protezione", Point("Protezioni di cantiere",
            "Coprire gli elementi esistenti aiuta a limitare sporco e danni durante i lavori.",
            "Quali pavimenti, arredi e passaggi comuni vengono protetti?")),
        Rule("smaltiment|conferimento", Point("Gestione dei materiali di risulta",
            "Rimuovere i materiali e portarli a destinazione sono operazioni distinte. Il loro costo può incidere sul confronto.",
            "Sono indicati carico, trasporto, conferimento e limiti di quantità?")),
        Rule("demolizion|rimozion|smontagg|scrostatur", Point("Demolizioni e rimozioni",
            "La quantità e il tipo di elementi da rimuovere incidono sulle ore di lavoro prima della ricostruzione.",
            "Quali strati vengono rimossi e quali parti restano in opera?")),
        Rule("impermeabilizz|guaina impermeabil", Point("Impermeabilizzazione",
            "La protezione dall’acqua sotto il rivestimento è una fase distinta dalla posa delle piastrelle. A lavoro finito resta nascosta.",
            "Quali superfici sono trattate e come sono gestiti angoli, scarichi e passaggi dei tubi?")),
        Rule("massett[io]\\b|sottofond|autolivellant|preparazione (dei pavimenti|pavimento)", Point("Preparazione del fondo",
            "Le condizioni della base incidono sulla regolarità della nuova pavimentazione e sulle quote finite.",
            "Il prezzo considera i dislivelli, le soglie e i raccordi con i locali adiacenti?")),
        Rule("controsoffitt|cartongess|controparete", Point("Cartongesso e controsoffitti",
            "A parità di superficie, struttura, numero di lastre e finitura dei giunti possono cambiare il lavoro necessario.",
            "Sono specificati il tipo di lastra, la struttura e il livello di finitura prima della pittura?")),
        Rule("rasatur|stuccatur|carteggiatur", Point("Preparazione delle superfici",
            "Una ripresa localizzata e una rasatura completa hanno costi diversi. La regolarità della superficie si nota soprattutto con luce laterale.",
            "La lavorazione riguarda tutta la parete o soltanto le zone danneggiate?")),
        Rule("pitturazion|pittura\\b|tinteggiatur|imbiancatur", Point("Pitturazione",
            "Su superfici della stessa misura, il ciclo di pittura e il numero di mani incidono sul lavoro e sulla copertura.",
            "Sono precisati fondo, tipo di pittura, numero di mani e superfici comprese?")),
        Rule("posa (?:di |del |dei |delle )?(?:piastrell|rivestiment|mosaico|gres|paviment|laminat|parquet|spc)", Point("Posa e rivestimenti",
            "Formato, schema di posa e tagli attorno a spigoli e aperture incidono sui tempi anche a parità di metri quadrati.",
            "Quali tagli, profili e raccordi rientrano nella posa? La fornitura è indicata separatamente?")),
        Rule("pulizia finale", Point("Pulizia alla consegna",
            "La rimozione dei residui di cantiere e la pulizia approfondita degli ambienti hanno estensioni diverse.",
            "Quali locali e superfici vengono puliti prima della consegna?"))
    )
    private val uncertain = Regex("\\b(?:senza|esclus\\w*|non|eventual\\w*|opzional\\w*|facoltativ\\w*|extra|alternativ\\w*|solo fornitura|da valutare|se necessari\\w*)\\b")
    private val supply = Regex("^fornitura\\b(?! e posa)")
    private fun classify(item: EstimateItem): Point? {
        if (!item.included || item.optional) return null
        val name = item.name.trim().lowercase(Locale.ITALY)
        if (uncertain.containsMatchIn(name) || supply.containsMatchIn(name)) return null
        // Il primo intervento prevale sul materiale citato (es. rimozione cartongesso).
        return rules.mapNotNull { rule ->
            rule.matches.find(name)?.let { it.range.first to rule.point }
        }.minByOrNull { it.first }?.second
    }

    fun points(record: EstimateRecord): List<Point> {
        val selected = record.items.mapNotNull(::classify).distinct().toMutableList()
        if (selected.isEmpty()) return emptyList()
        if (record.materialsIncluded.isNotBlank() || record.materialsClient.isNotBlank()) {
            val location = when {
                record.materialsIncluded.isBlank() -> "Le condizioni indicano le forniture a carico del cliente."
                record.materialsClient.isBlank() -> "Le condizioni indicano i materiali compresi nel prezzo."
                else -> "Le condizioni distinguono i materiali compresi dalle forniture a carico del cliente."
            }
            selected += Point("Forniture", location, "Nel confronto hai considerato anche gli acquisti a tuo carico?")
        }
        return selected
    }

    fun summary(record: EstimateRecord): String {
        val points = points(record)
        if (points.isEmpty()) return ""
        return buildString {
            append("\n\n").append(TITLE.uppercase(Locale.ITALY)).append("\n").append(INTRO)
            points.forEach { append("\n\n").append(it.title).append("\n").append(it.benefit).append("\n").append(it.check) }
        }
    }
}
