package it.edilmilan.ge360.preventivi

import java.util.UUID

/**
 * Modello della terrazza: ogni lavorazione e' una voce separata, a misura, con
 * il suo prezzo. Testi concordati con Milan il 21/12/2026.
 *
 * Scelte:
 * - strada A (demolizione: piastrelle, massetto, nuovo massetto, guaina) oppure
 *   strada B (posa su posa); con la guaina il Nanoflex non serve, quindi e' solo in B;
 * - pareti: niente, rasatura normale oppure rasatura armata (una o l'altra),
 *   poi fissativo e pittura;
 * - allestimento e smaltimenti (macerie e rifiuti) a corpo, attivi di default;
 * - ogni voce si toglie; "Altra lavorazione" per quelle fuori standard.
 *
 * Regole pure con test ([TerraceTemplateTest]).
 */
object TerraceTemplate {
    const val PREFIX = "TERRAZZA-"
    const val ROOM = "Terrazza"
    const val TITLE = "Rifacimento della terrazza"
    private const val NOTE_MARKER = "[GE360_TERRAZZA]"

    enum class Path { DEMOLISH, OVERLAY }
    enum class Walls { NONE, NORMAL, ARMED }
    /** Da quale misura prende la quantita' la voce. */
    enum class Measure(val unit: String) { FLOOR("m²"), SKIRTING("m"), WALLS("m²"), BODY("corpo") }

    /** Lavorazione fuori standard scritta a mano ("Altra lavorazione"). */
    data class Extra(val id: String, val title: String, val text: String, val unit: String, val quantity: Double, val price: Double)
    const val EXTRA_CODE = PREFIX + "ALTRO"

    data class Options(val path: Path = Path.DEMOLISH, val walls: Walls = Walls.NONE)
    data class Voice(val key: String, val title: String, private val body: String, val measure: Measure) {
        val code: String get() = PREFIX + key
        /** Il testo per il cliente, con i riferimenti tecnici e di legge dove ci sono. */
        val text: String get() = refsFor(key).let { refs ->
            if (refs.isEmpty()) body else body + "\n\nRiferimenti tecnici, ove applicabili: " + refs.joinToString("; ") + "."
        }
        /** Il gruppo con cui la voce compare nel preventivo. */
        val group: String get() = when {
            key == "S1" -> "Cantiere"
            key.startsWith("S") -> "Smaltimenti"
            key.startsWith("D") -> "Pareti"
            else -> "Pavimento"
        }
    }

    private fun refsFor(key: String): List<String> = when (key) {
        "S1" -> listOf("D.Lgs. 81/2008 e s.m.i. — salute e sicurezza sul lavoro")
        "S2", "S3" -> listOf("D.Lgs. 152/2006 e s.m.i., Parte IV — gestione dei rifiuti")
        "A3" -> listOf("UNI 11944:2024 — massetti per pavimentazioni")
        "B3" -> listOf("UNI 11493-1:2025 — piastrellature ceramiche")
        "C1" -> listOf("UNI EN 14891:2017 — impermeabilizzanti liquidi sotto piastrella")
        "C2" -> listOf("UNI 11493-1:2025 — piastrellature ceramiche", "UNI EN 12004-1:2017 — adesivi per piastrelle")
        "C3" -> listOf("UNI EN 13888-1:2022 — stucchi per fughe")
        "D1", "D2" -> listOf("UNI EN 998-1 — malte per intonaci interni ed esterni")
        "D4" -> listOf("UNI EN 1062-1 — pitture per murature esterne")
        else -> emptyList()
    }

    private val setup = Voice("S1", "Allestimento del cantiere",
        "Protezione con teli e cartoni dei pavimenti e delle parti lungo il percorso dall'ingresso alla terrazza. " +
            "Delimitazione della zona di lavoro e predisposizione dei punti di carico e scarico del materiale. Le " +
            "protezioni restano per tutta la durata dei lavori e vengono tolte alla fine.", Measure.BODY)
    private val disposal = listOf(
        Voice("S2", "Smaltimento e trasporto delle macerie secondo legge",
            "Insacco, carico e trasporto delle macerie delle demolizioni a un impianto di recupero autorizzato, come " +
                "previsto dal D.Lgs. 152/2006. Il materiale viaggia accompagnato dal formulario di identificazione dei " +
                "rifiuti (FIR), di cui viene consegnata copia.", Measure.BODY),
        Voice("S3", "Smaltimento dei rifiuti delle lavorazioni",
            "Raccolta, separazione, trasporto e smaltimento a norma degli imballi, degli sfridi e di tutti i materiali di " +
                "risulta prodotti durante i lavori. Non resta niente in cantiere.", Measure.BODY)
    )

    private val demolish = listOf(
        Voice("A1", "Rimozione delle piastrelle esistenti",
            "Rimozione del pavimento esistente con attrezzature adatte, fino al massetto. Le macerie vengono raccolte e caricate.",
            Measure.FLOOR),
        Voice("A2", "Demolizione del massetto",
            "Demolizione del massetto esistente fino al solaio. Si tolgono le parti incoerenti e si pulisce il fondo, che " +
                "resta pronto per i lavori successivi.", Measure.FLOOR),
        Voice("A3", "Rifacimento del massetto",
            "Nuovo massetto cementizio su tutta la superficie, con le pendenze verso gli scarichi perché l'acqua non " +
                "ristagni. Il piano resta tirato in staggia e pronto per la guaina.", Measure.FLOOR),
        Voice("A4", "Rifacimento della guaina",
            "Posa della nuova guaina impermeabile su tutta la superficie, con risvolti sulle pareti e raccordi agli " +
                "scarichi. La terrazza è protetta dalle infiltrazioni verso i locali sotto.", Measure.FLOOR)
    )

    private val overlay = listOf(
        Voice("B1", "Rimozione delle piastrelle che suonano a vuoto",
            "Si battono tutte le piastrelle. Quelle che suonano a vuoto o sono poco aderenti si tolgono, insieme al " +
                "collante che non tiene.", Measure.FLOOR),
        Voice("B2", "Raschiatura delle vecchie piastrelle",
            "Raschiatura meccanica di tutta la superficie, per togliere lo smalto superficiale e creare l'abrasione che " +
                "serve all'aggrappo del nuovo strato.", Measure.FLOOR),
        Voice("B3", "Livellamento della superficie",
            "I vuoti lasciati dalle piastrelle rimosse si riempiono con malta tipo Geolite. Poi si livella tutta la " +
                "superficie, fino a un piano uniforme e pronto per la posa.", Measure.FLOOR),
        Voice("B4", "Applicazione dell'aggrappante",
            "Su tutta la superficie si stende un aggrappante. Così il nuovo strato ha un'adesione chimica, oltre a quella " +
                "meccanica data dalla raschiatura.", Measure.FLOOR),
        Voice("C1", "Impermeabilizzazione cementizia con rete",
            "Si stende un impermeabilizzante cementizio elastico tipo Kerakoll Nanoflex, in due mani, con la sua apposita " +
                "rete di rinforzo annegata nel primo strato. Sono compresi i raccordi su angoli, pareti e scarichi.",
            Measure.FLOOR)
    )

    private val floorCommon = listOf(
        Voice("C2", "Posa delle piastrelle",
            "Posa delle nuove piastrelle con collante adatto all'esterno e al formato, secondo lo schema scelto, con i " +
                "tagli a misura. Le piastrelle sono escluse.", Measure.FLOOR),
        Voice("C3", "Fugatura delle piastrelle",
            "Stuccatura delle fughe con stucco per esterni nel colore scelto e pulizia dei residui dalla superficie.",
            Measure.FLOOR),
        Voice("C4", "Posa del battiscopa",
            "Posa del battiscopa lungo le pareti, con tagli e angoli, e sigillatura del raccordo con il pavimento.",
            Measure.SKIRTING)
    )

    private val normalSkim = Voice("D1", "Rasatura",
        "Rasatura delle pareti per regolarizzarle, con la superficie pronta da pitturare.", Measure.WALLS)
    private val armedSkim = Voice("D2", "Rasatura armata",
        "Rete in fibra di vetro su tutta la superficie, annegata in un rasante speciale fibrorinforzato: un doppio " +
            "rinforzo che rende la parete più resistente ed evita crepe future.", Measure.WALLS)
    private val wallFinish = listOf(
        Voice("D3", "Fissativo",
            "Applicazione del fissativo, che consolida il fondo e uniforma l'assorbimento prima della pittura.", Measure.WALLS),
        Voice("D4", "Pittura",
            "Pittura per esterni nel colore scelto dal cliente dalla palette.", Measure.WALLS)
    )

    /** Tutte le voci possibili per le scelte fatte, nell'ordine di cantiere. */
    fun voices(o: Options): List<Voice> = buildList {
        add(setup)
        addAll(if (o.path == Path.DEMOLISH) demolish else overlay)
        addAll(floorCommon)
        when (o.walls) {
            Walls.NONE -> Unit
            Walls.NORMAL -> { add(normalSkim); addAll(wallFinish) }
            Walls.ARMED -> { add(armedSkim); addAll(wallFinish) }
        }
        addAll(disposal)
    }

    fun intro(o: Options): String =
        if (o.path == Path.DEMOLISH) "Rifacimento completo con demolizione del pavimento e del massetto."
        else "Posa su posa: le nuove piastrelle si posano sulle vecchie, preparate per l'aggrappo."

    fun description(o: Options, skip: Set<String> = emptySet(), extras: List<Extra> = emptyList()): String = buildString {
        append(intro(o)).append(" Ogni lavorazione è una voce separata, con il suo prezzo.")
        val all = voices(o).filterNot { it.key in skip }.map { listOf(it.group, it.title, it.measure.unit, it.text) } +
            extras.map { listOf("Lavorazioni fuori standard", it.title, it.unit, it.text) }
        var lastGroup = ""
        all.forEachIndexed { i, (group, title, unit, text) ->
            if (group != lastGroup && group != "Cantiere") append("\n\n").append(group.uppercase())
            lastGroup = group
            append("\n\n").append(i + 1).append(". ").append(title).append(" (").append(unit).append(")")
            if (text.isNotBlank()) append(".\n").append(text)
        }
    }

    /** Le lavorazioni fuori standard gia' nel preventivo. */
    fun extrasOf(items: List<EstimateItem>): List<Extra> = items.filter { it.priceListCode == EXTRA_CODE }.map {
        Extra(it.ge360Id, it.name, it.description, it.unit, it.quantity, it.unitPrice)
    }

    fun encode(o: Options): String = "$NOTE_MARKER path=${o.path.name};walls=${o.walls.name}"

    fun decode(items: List<EstimateItem>): Options? {
        val line = items.asSequence().filter(::isTemplateItem).flatMap { it.internalNote.lineSequence() }
            .firstOrNull { it.startsWith(NOTE_MARKER) } ?: return null
        val map = line.removePrefix(NOTE_MARKER).trim().split(';').mapNotNull {
            val p = it.split('=', limit = 2); if (p.size == 2) p[0].trim() to p[1].trim() else null
        }.toMap()
        return Options(
            Path.values().firstOrNull { it.name == map["path"] } ?: Path.DEMOLISH,
            Walls.values().firstOrNull { it.name == map["walls"] } ?: Walls.NONE
        )
    }

    fun isTemplateItem(item: EstimateItem): Boolean = item.priceListCode.startsWith(PREFIX)

    /**
     * Le voci del preventivo: una per lavorazione scelta, quantita' dalla sua
     * misura (terrazza, battiscopa, pareti), prezzo al m²/m (0 = da mettere).
     */
    fun items(
        o: Options,
        quantities: Map<Measure, Double>,
        prices: Map<String, Double>,
        skip: Set<String> = emptySet(),
        existing: List<EstimateItem> = emptyList(),
        extras: List<Extra> = emptyList()
    ): List<EstimateItem> {
        val byCode = existing.filter { isTemplateItem(it) && it.priceListCode != EXTRA_CODE }.associateBy { it.priceListCode }
        val extraById = existing.filter { it.priceListCode == EXTRA_CODE }.associateBy { it.ge360Id }
        val extraItems = extras.filter { it.title.isNotBlank() }.map { x ->
            (extraById[x.id]?.copy() ?: EstimateItem(ge360Id = x.id.ifBlank { UUID.randomUUID().toString() })).apply {
                priceListCode = EXTRA_CODE
                section = ROOM; room = ROOM; category = "Terrazza · fuori standard"
                name = x.title.trim(); description = x.text.trim()
                unit = x.unit.ifBlank { "corpo" }
                priceMode = if (unit == "corpo") "body" else "unit"
                quantity = if (unit == "corpo") 1.0 else x.quantity.coerceAtLeast(0.0)
                unitPrice = x.price.coerceAtLeast(0.0)
                included = true; optional = false
            }
        }
        return voices(o).filterNot { it.key in skip }.mapIndexed { i, v ->
            (byCode[v.code]?.copy() ?: EstimateItem(ge360Id = UUID.randomUUID().toString())).apply {
                priceListCode = v.code
                section = ROOM; room = ROOM; category = "Terrazza · " + v.group
                name = v.title
                description = v.text
                quantity = if (v.measure == Measure.BODY) 1.0 else (quantities[v.measure] ?: 0.0).coerceAtLeast(0.0)
                unit = v.measure.unit; priceMode = if (v.measure == Measure.BODY) "body" else "unit"
                unitPrice = (prices[v.key] ?: 0.0).coerceAtLeast(0.0)
                included = true; optional = false
                val kept = internalNote.lineSequence().filterNot { it.startsWith(NOTE_MARKER) }.filter { it.isNotBlank() }.toList()
                internalNote = (if (i == 0) kept + encode(o) else kept).joinToString("\n")
            }
        } + extraItems
    }

    /** Toglie le voci della terrazza di prima e mette le nuove; il resto resta com'e'. */
    fun apply(record: EstimateRecord, o: Options, quantities: Map<Measure, Double>, prices: Map<String, Double>,
              skip: Set<String> = emptySet(), extras: List<Extra> = emptyList()) {
        val fresh = items(o, quantities, prices, skip, record.items, extras)
        val keep = record.items.filterNot(::isTemplateItem)
        record.items.clear()
        record.items.addAll(keep + fresh)
    }
}
