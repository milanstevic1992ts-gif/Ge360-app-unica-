package it.edilmilan.ge360.preventivi

import java.util.Locale

/** Solo dati pubblici dell'offerta. Le indicazioni non aggiungono lavorazioni al contratto. */
internal object EstimateValueGuide {
    const val TITLE = "Quanto costa rifare un lavoro fatto male?"
    const val PROMISE = "Nessun anticipo. Paghi il 40% al primo avanzamento verificato, il 40% al secondo e il 20% alla consegna."
    data class Point(val title: String, val risk: String, val care: String, val proof: String, val reference: String = "", val offered: String = "")
    private data class Rule(val pattern: Regex, val point: Point)
    private fun rule(pattern: String, title: String, risk: String, care: String, proof: String, reference: String = "") =
        Rule(Regex("\\b(?:$pattern)"), Point(title, risk, care, proof, reference))

    private val rules = listOf(
        rule("impermeabilizz|guaina impermeabil|(?:rifacimento|posa|stesura) (?:della |di |di una )?(?:nuova )?guaina", "Impermeabilizzazione",
            "Un raccordo discontinuo può lasciar passare acqua. Per ripararlo potrebbe servire rimuovere il rivestimento.",
            "Curiamo la continuità della protezione nei punti previsti, dagli angoli ai raccordi.",
            "Raccordi prima della posa", "Scheda tecnica del sistema impermeabilizzante"),
        rule("doccia|vasca in doccia|nicchia doccia|(?:rifacimento|ristrutturazione) (?:complet[ao] )?(?:del )?bagno", "Zona doccia e bagno",
            "Un dislivello sbagliato vicino allo scarico può lasciare ristagni dopo ogni doccia.",
            "Quote, raccordi e punto di scarico vanno considerati insieme prima della finitura.",
            "Quote e raccordi della zona doccia"),
        rule("controsoffitt|cartongess|controparet|parete a secco|velett", "Cartongesso e controsoffitti",
            "Una volta chiuse le lastre, correggere la struttura può richiedere di riaprire la superficie finita.",
            "Scegliamo le lastre in base all’ambiente e curiamo i giunti tra i pannelli.",
            "Struttura prima della chiusura", "UNI 11424:2015 per lastre di gesso rivestito su orditura metallica non portante"),
        rule("rasatur|stuccatur|carteggiatur|levigatura pareti|fissativ", "Preparazione delle superfici",
            "Una parete può sembrare liscia e mostrare ondulazioni appena la luce arriva di lato.",
            "Una ripresa locale corregge un punto. Una rasatura estesa lavora sull’intera superficie indicata.",
            "Parete in luce laterale prima della pittura", "Scheda del rasante o dello stucco"),
        rule("pitturazion|pittura\\b|tinteggiatur|imbiancatur|idropittura|dipintur", "Pitturazione",
            "Su un fondo che assorbe in modo irregolare possono riaffiorare aloni dopo l’asciugatura.",
            "Scegliamo il ciclo in base al fondo. Il prodotto e il numero di mani incidono sull’uniformità del colore.",
            "Fondo e finitura asciutta", "UNI EN 13300:2023 per la classificazione delle pitture per pareti e soffitti interni"),
        rule("muffa|antimuffa|sanificazione pareti", "Trattamento delle superfici",
            "Se l’umidità persiste, le macchie possono ricomparire anche dopo la pittura.",
            "Il trattamento superficiale va distinto dalla risoluzione di eventuali infiltrazioni o condensa.",
            "Zone interessate prima e dopo il trattamento"),
        rule("preparazione (?:dei |del )?paviment|massett|sottofond|autolivellant|livellamento|posa su posa|preparazione per posa|aggrappant|formazione (?:delle )?pendenz", "Preparazione del fondo",
            "Un dislivello può creare un gradino alla porta o impedire una posa regolare.",
            "Valutiamo lo spessore del nuovo pavimento insieme alle soglie e alle quote esistenti.",
            "Fondo e soglie prima della posa"),
        rule("posa (?:di |del |dei |delle )?(?:piastrell|rivestiment|mosaico|gres|paviment|laminat|parquet|spc)|piastrellatur|pavimentazion|paviment[oi] (?:in )?(?:piastrell|gres|spc|laminat|resina)|posa (?:di |della )?resina|rivestimento|laminat|parquet|spc\\b", "Posa e rivestimenti",
            "Una partenza fuori squadra può lasciare tagli stretti in vista e raccordi irregolari.",
            "Valutiamo il formato e gli allineamenti rispetto a porte, spigoli e aperture prima della posa.",
            "Partenza della posa e raccordi finiti"),
        rule("tagli a 45|battiscop|fugatur|stuccatura (?:delle )?fughe|profili di finitura|sigillatur|siliconatur", "Finiture e raccordi",
            "Un bordo impreciso rimane visibile anche con un rivestimento di pregio.",
            "La precisione dei tagli e la continuità dei raccordi fanno la differenza negli angoli.",
            "Dettagli di spigoli e raccordi"),
        rule("marmorin|tadelakt|spatolat|stucco venezian|foglia (?:d.)?oro|microcement|finitur[ae] (?:metallic|decorativ)|effett[oi] (?:metall|decorativ|cement)|decorazion", "Finiture decorative",
            "Una ripresa fatta a superficie asciutta resta visibile come una macchia nella finitura.",
            "Lavoriamo ogni parete senza interruzioni, su un fondo preparato e con il campione approvato.",
            "Campione approvato e fondo prima della finitura", "Scheda del ciclo decorativo"),
        rule("port[ae] (?:intern|blindat)|posa (?:delle |di )?porte|serrament|infiss|finestr", "Porte e serramenti",
            "Un telaio fuori piombo può far strisciare l’anta o lasciare passare aria.",
            "Controlliamo piombo, quote del pavimento finito e raccordi con la parete.",
            "Telaio e raccordi prima delle finiture"),
        rule("tetto|tegol|grondai|lattoner", "Tetti e coperture",
            "Un raccordo trascurato può portare acqua lontano dal punto in cui entra.",
            "I punti delicati sono raccordi, sovrapposizioni e scarichi dell’acqua.",
            "Raccordi e scarichi prima della chiusura"),
        rule("lamatur|(?:levigatura|lucidatura) (?:del )?parquet", "Trattamento del parquet",
            "Una levigatura irregolare può lasciare segni che la vernice mette in evidenza.",
            "La grana e il ciclo di finitura si scelgono in base al legno e all’uso.",
            "Superficie prima della finitura"),
        rule("isolament|coibentazion|cappotto|insonorizzazion|lana di roccia", "Isolamento",
            "Un’interruzione dello strato isolante può ridurre il beneficio atteso.",
            "La continuità in corrispondenza dei bordi e dei passaggi è importante quanto il materiale.",
            "Isolante prima della copertura", "Scheda del sistema isolante"),
        rule("terrazz|balcon|facciat|esterni", "Superfici esterne",
            "L’acqua può raggiungere il supporto attraverso fessure e raccordi deteriorati.",
            "L’esposizione alle intemperie orienta la preparazione e la scelta dei prodotti per esterni.",
            "Punti esposti e raccordi"),
        rule("ripristin|muratur|murett|intonac|tracce|opere murarie|sistemazione delle malte|parete divisoria|tramezz|vano porta|controtelai|nicchia|porta scorrevole", "Murature e ripristini",
            "Nel punto in cui si incontrano il vecchio e il nuovo supporto possono comparire fessure.",
            "La preparazione dei bordi e la compatibilità dei materiali incidono sulla tenuta della ripresa.",
            "Supporto e raccordi prima della finitura"),
        rule("demolizion|rimozion|smontagg|scrostatur|raschiatur", "Demolizioni e rimozioni",
            "Una rimozione troppo estesa può danneggiare le parti da conservare.",
            "Definire i limiti dell’intervento aiuta a proteggere le superfici vicine.",
            "Confini dell’intervento e fondo scoperto"),
        rule("smaltiment|conferimento|materiali di risulta", "Gestione dei materiali di risulta",
            "Il solo smontaggio può lasciare macerie da allontanare a parte.",
            "Nel capitolato si distinguono le operazioni comprese, dalla raccolta al conferimento.",
            "Area liberata e documenti di conferimento applicabili"),
        rule("protezion|allestiment|appartamento abitato|trasporto manuale|trasporto difficoltoso|accesso difficoltoso", "Protezioni di cantiere",
            "Il passaggio di materiali può segnare pavimenti, scale e porte che restano in uso.",
            "Percorsi e superfici da preservare vanno individuati prima di iniziare.",
            "Aree di passaggio a inizio lavori"),
        rule("pulizia finale|pulizie finali", "Pulizia alla consegna",
            "Polvere e residui possono nascondere difetti durante la verifica finale.",
            "Una superficie pulita permette di controllare meglio bordi, fughe e finiture.",
            "Locali alla consegna"),
        rule("impianto elettric|punt[oi] luce|prese elettriche", "Predisposizioni elettriche",
            "Spostare un punto dopo la chiusura delle tracce può richiedere nuove opere murarie.",
            "La posizione delle utenze va coordinata con arredi e finiture.",
            "Percorsi prima della chiusura"),
        rule("impianto idraulic|scarichi|tubazion", "Predisposizioni idrauliche",
            "Un attacco fuori posizione può richiedere la riapertura del rivestimento.",
            "Le quote degli attacchi vanno confrontate con le dimensioni degli apparecchi scelti.",
            "Attacchi prima della copertura")
    )

    private val uncertain = Regex("\\b(?:senza|esclus\\w*|non|eventual\\w*|opzional\\w*|facoltativ\\w*|extra|alternativ\\w*|solo fornitura|da valutare|se necessari\\w*)\\b")
    private val supply = Regex("^fornitura\\b(?! e posa)")
    private val ceramic = Regex("piastrell|gres\\b|ceramic")
    fun classify(item: EstimateItem): Point? {
        if (!item.included || item.optional) return null
        val name = item.name.trim().lowercase(Locale.ITALY)
        if (uncertain.containsMatchIn(name) || supply.containsMatchIn(name)) return null
        val point = rules.mapNotNull { rule ->
            rule.pattern.find(name)?.let { it.range.first to rule.point }
        }.minByOrNull { it.first }?.second ?: return null
        return when {
            point.title == "Posa e rivestimenti" && ceramic.containsMatchIn(name) ->
                point.copy(reference = "UNI 11493-1:2025 per piastrellature ceramiche posate con adesivo o malta cementizia")
            point.title == "Pitturazione" && EstimateChapters.isOutdoor(item) ->
                point.copy(reference = "Scheda della pittura per esterni")
            else -> point
        }
    }

    /** Il bagno e gli ambienti a corpo sono una voce sola: la guida considera anche le fasi comprese nel suo testo. */
    private fun expanded(item: EstimateItem): List<EstimateItem> {
        if (RoomLump.isLump(item)) return RoomLump.parts(item)
        if (item.priceListCode != BathroomTemplate.MAIN_CODE) return listOf(item)
        val options = BathroomTemplate.decode(item.internalNote) ?: BathroomTemplate.Options()
        return listOf(item) + BathroomTemplate.voices(options).map { (title, _) -> item.copy(name = title) }
    }

    fun points(record: EstimateRecord): List<Point> {
        val selected = record.items.flatMap(::expanded).mapNotNull { item ->
            val point = classify(item) ?: return@mapNotNull null
            val name = item.name.trim()
            // "Ristrutturazione completa del bagno · Bagno" sarebbe una ripetizione.
            val room = item.room.trim().takeUnless { name.contains(it, ignoreCase = true) }.orEmpty()
            val label = listOf(name, room).filter { it.isNotBlank() }.joinToString(" · ")
            point.copy(offered = label.takeIf { it.length <= 78 && !it.contains('\n') } ?: point.title) to item.room.trim()
        }.groupBy { it.first.title }.values.map { same ->
            // La stessa lavorazione in più stanze: si nomina la lavorazione, non la prima stanza.
            val first = same.first().first
            if (same.map { it.second.lowercase() }.filter { it.isNotEmpty() }.distinct().size > 1) first.copy(offered = first.title) else first
        }.toMutableList()
        if (selected.isEmpty()) return emptyList()
        if (record.materialsIncluded.isNotBlank() || record.materialsClient.isNotBlank()) {
            selected += Point("Forniture", "Il prezzo della posa da solo non descrive il costo dei materiali.",
                when {
                    record.materialsIncluded.isBlank() -> "Le condizioni indicano le forniture a carico del cliente."
                    record.materialsClient.isBlank() -> "Le condizioni indicano i materiali compresi nel prezzo."
                    else -> "Le condizioni distinguono i materiali compresi dagli acquisti a carico del cliente."
                }, "Etichette e schede dei prodotti", offered = record.materialsIncluded.trim()
                    .takeIf { it.isNotEmpty() && it.length <= 78 && !it.contains('\n') } ?: "Forniture e condizioni")
        }
        return selected
    }

    // Una sola selezione per entrambi i formati. Prima le opere principali, poi i servizi.
    fun highlights(record: EstimateRecord): List<Point> {
        val all = points(record)
        val order = rules.map { it.point.title }
        return all.filterNot { it.title == "Forniture" }.sortedBy { order.indexOf(it.title) }.take(5) +
            all.filter { it.title == "Forniture" }
    }

    fun questions(record: EstimateRecord): List<String> {
        val topics = highlights(record).mapNotNull { point ->
            when (point.title) {
                "Impermeabilizzazione" -> "Quali superfici e raccordi sono protetti dall’acqua?"
                "Zona doccia e bagno" -> "Come vengono controllati pendenze e scarico della doccia?"
                "Cartongesso e controsoffitti" -> "Quali profili, lastre e trattamenti dei giunti sono previsti?"
                "Isolamento" -> "Quali spessori e materiali isolanti sono previsti?"
                "Pitturazione" -> "Quale pittura viene usata e quante mani sono comprese?"
                "Preparazione delle superfici" -> "La rasatura copre tutta la parete o solo le zone da riprendere?"
                "Trattamento delle superfici" -> "È prevista una verifica delle cause dell’umidità?"
                "Posa e rivestimenti" -> "La posa comprende tagli, raccordi e finiture dei bordi?"
                "Preparazione del fondo" -> "Chi verifica il livello del fondo e le altezze delle soglie?"
                "Finiture e raccordi" -> "Quali bordi e raccordi vengono rifiniti?"
                "Superfici esterne" -> "Come si proteggono le zone esposte alla pioggia?"
                "Murature e ripristini" -> "Quali ripristini e finiture sono compresi?"
                "Demolizioni e rimozioni" -> "Quali parti vengono rimosse e quali vanno conservate?"
                "Gestione dei materiali di risulta" -> "Il prezzo include trasporto e smaltimento delle macerie?"
                "Protezioni di cantiere" -> "Come vengono protetti i passaggi e le superfici esistenti?"
                "Finiture decorative" -> "È previsto un campione di colore ed effetto da approvare?"
                "Porte e serramenti" -> "Sono comprese regolazioni, coprifili e raccordi con la parete?"
                "Tetti e coperture" -> "Quali raccordi e scarichi dell’acqua sono compresi?"
                "Trattamento del parquet" -> "Quante passate e quale finitura sono comprese?"
                "Pulizia alla consegna" -> "Quali pulizie sono incluse prima della consegna?"
                "Predisposizioni elettriche" -> "Sono indicati numero e posizione dei punti elettrici?"
                "Predisposizioni idrauliche" -> "Dove vengono predisposti gli attacchi e gli scarichi?"
                else -> null
            }
        }
        return (topics.take(3) + listOf(
            "Quali materiali sono inclusi e quali restano a tuo carico?",
            "Come si concordano eventuali lavori extra?",
            "Quali preparazioni e protezioni sono previste?",
            "Cosa viene controllato insieme alla consegna?",
            "Quando sono dovuti i pagamenti?"
        )).take(5)
    }

    fun coverLine(record: EstimateRecord): String {
        val work = points(record).filterNot { it.title == "Forniture" }
        val kinds = work.map { it.title }
        val title = record.title.lowercase(Locale.ITALY)
        return when {
            kinds.size >= 3 && EstimateChapters.isWholeHome(record) ->
                "Una casa da vivere oggi, realizzata per durare nel tempo."
            "Impermeabilizzazione" in kinds && work.any { it.title == "Impermeabilizzazione" &&
                Regex("bagno|doccia|vasca", RegexOption.IGNORE_CASE).containsMatchIn(it.offered + " " + title) } ->
                "La bellezza si vede. La protezione comincia sotto il rivestimento."
            "Finiture decorative" in kinds -> "Una finitura decorativa si riconosce dal fondo, dalla luce e dalla mano."
            "Impermeabilizzazione" in kinds -> "La tenuta si gioca nei dettagli, dagli angoli ai raccordi."
            isAllOutdoor(record) -> "All’esterno contano il fondo, i raccordi e materiali adatti al sole e alla pioggia."
            "Zona doccia e bagno" in kinds -> "Un bagno comodo ogni giorno, curato fino all’ultimo raccordo."
            "Isolamento" in kinds && ("isolamento" in title && "controsoffitto" !in title || "Cartongesso e controsoffitti" !in kinds) ->
                "Il comfort della tua casa nasce dalla continuità dell’isolamento."
            "Cartongesso e controsoffitti" in kinds -> "La solidità si costruisce prima di chiudere le lastre."
            "Pitturazione" in kinds -> "Una pittura che dura comincia dalla preparazione del fondo."
            "Preparazione delle superfici" in kinds -> "La qualità della rasatura si vede anche in luce radente."
            "Posa e rivestimenti" in kinds || "Preparazione del fondo" in kinds ->
                "Una posa precisa comincia dal fondo e si riconosce dai bordi."
            "Demolizioni e rimozioni" in kinds -> "Rimuovere con precisione significa proteggere ciò che resta."
            "Porte e serramenti" in kinds -> "Una porta posata bene si apre senza sforzo, anche dopo anni."
            "Tetti e coperture" in kinds -> "Un tetto si giudica dai raccordi, il primo giorno di pioggia."
            else -> "Ogni fase del lavoro, dal primo intervento alla verifica finale."
        }
    }

    private fun isAllOutdoor(record: EstimateRecord): Boolean =
        record.items.filter { it.included && !it.optional }.let { it.isNotEmpty() && it.all(EstimateChapters::isOutdoor) }

    fun closingTitle(record: EstimateRecord): String =
        if (EstimateChapters.isNotHome(record)) "Il tuo progetto merita una scelta consapevole." else "La tua casa merita una scelta consapevole."

    fun intro(record: EstimateRecord, first: Point): String {
        if (EstimateChapters.isWholeHome(record))
            return "In una casa intera le lavorazioni dipendono una dall’altra. Ecco i punti in cui un errore costringe a rifare anche il resto."
        val names = record.items.filter { it.included && !it.optional }.joinToString(" ") { it.name + " " + it.room }.lowercase(Locale.ITALY)
        if (first.title == "Impermeabilizzazione" && !Regex("bagno|doccia|vasca").containsMatchIn(names))
            return "Quando il rivestimento è finito, la protezione sottostante non si vede più. Raccordi e bordi meritano attenzione prima della copertura."
        if (isAllOutdoor(record) && first.title in setOf("Pitturazione", "Preparazione delle superfici"))
            return "Pioggia e sole mettono alla prova la finitura. La scelta del ciclo parte dalle condizioni del fondo."
        return when (first.title) {
            "Impermeabilizzazione", "Zona doccia e bagno" -> "Due bagni possono sembrare identici. La differenza si vede quando l’acqua incontra un angolo, un raccordo o uno scarico."
            "Preparazione delle superfici", "Pitturazione" -> "Il colore si sceglie in pochi minuti. La differenza tra due pareti si vede quando la luce della finestra le colpisce di lato."
            "Isolamento" -> "Prima di coprire lo strato isolante è il momento di controllare bordi, raccordi e passaggi."
            "Cartongesso e controsoffitti" -> "Dopo l’ultima mano di pittura, quello che c’è dietro le lastre resta nascosto. È lì che comincia la qualità del lavoro."
            "Preparazione del fondo", "Posa e rivestimenti" -> "Lo stesso pavimento può dare risultati diversi. La differenza comincia dal fondo e si nota nelle soglie e nei tagli."
            else -> "Rifare una fase può significare intervenire anche su quelle successive. Ecco i punti delicati della nostra offerta."
        }
    }

    fun summary(record: EstimateRecord): String {
        val points = highlights(record)
        if (points.isEmpty()) return ""
        return buildString {
            append("\n\n").append(TITLE).append("\n").append(intro(record, points.first()))
            points.forEach {
                append("\n\n").append(it.offered).append("\n").append(it.risk).append("\n").append(it.care)
                if (it.reference.isNotEmpty()) append("\n").append(it.reference)
                append("\nDa documentare, se concordato — ").append(it.proof)
            }
            append("\n\n").append(PROMISE)
        }
    }
}
