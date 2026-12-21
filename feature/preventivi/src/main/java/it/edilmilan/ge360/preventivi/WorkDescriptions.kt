package it.edilmilan.ge360.preventivi

/**
 * Due testi per ogni lavorazione:
 * - [short]: una riga, per le liste di scelta (si legge al volo);
 * - [long]: la descrizione completa, quella che il cliente legge nel preventivo.
 *
 * Le voci del capitolato (CAP-xx) hanno gia' la loro descrizione lunga nel
 * catalogo; qui c'e' la riga breve. Le voci del listino e quelle scritte a mano
 * prendono il testo lungo da qui, per codice o dalle parole del nome.
 * Regole pure, con test ([WorkDescriptionsTest]).
 */
object WorkDescriptions {
    private val capShort: Map<Int, String> = mapOf(
        1 to "Protezioni, zona di lavoro, carico e scarico",
        2 to "Demolizioni controllate fino al supporto sano",
        3 to "Macerie a impianto autorizzato, con formulario",
        4 to "Intonaci e murature rovinate rifatti",
        5 to "Tracce degli impianti chiuse a filo",
        6 to "Massetto rifatto o regolarizzato, in piano",
        7 to "Rasante per pareti lisce e pronte",
        8 to "Stuccatura di fori e crepe superficiali",
        9 to "Fissativo e pittura nel colore scelto",
        10 to "Muffa trattata e superficie risanata",
        11 to "Pareti, contropareti e controsoffitti in lastre",
        12 to "Verifica e preparazione del pavimento esistente",
        13 to "Pavimento flottante SPC, LVT o laminato",
        14 to "Posa piastrelle a pavimento o parete",
        15 to "Posa lastre grandi, con attrezzatura dedicata",
        16 to "Posa mosaico, fogli o tessere",
        17 to "Spigoli a 45° al posto dei profili",
        18 to "Battiscopa posato, tagli e angoli",
        19 to "Profili di raccordo e finitura",
        20 to "Guaina liquida sotto le piastrelle",
        21 to "Impermeabilizzazione della doccia, angoli compresi",
        22 to "Doccia a filo pavimento con pendenze",
        23 to "Piatto doccia costruito in opera",
        24 to "Nicchia nella doccia, impermeabilizzata",
        25 to "Vano per lavatrice e asciugatrice",
        26 to "Chiusura di una nicchia esistente",
        27 to "Muretto in mattoni per cassetta a incasso",
        28 to "Nuovo muretto in muratura",
        29 to "Controparete per impianti",
        30 to "Vano porta allargato o ristretto",
        31 to "Controtelaio per porta scorrevole",
        32 to "Via la vasca, al suo posto la doccia",
        33 to "Scalino tolto e pavimento in piano",
        34 to "Controsoffitto del bagno in lastre adatte",
        35 to "Lavori edili in cucina, da comporre",
        36 to "Ripristino di terrazze e balconi",
        37 to "Isolamento interno di una parete",
        38 to "Protezioni in più con casa abitata",
        39 to "Materiali portati a mano, senza ascensore",
        40 to "Rifiuti speciali gestiti a parte",
        41 to "Sigillature e raccordi tra materiali",
        42 to "Pulizia finale delle zone di lavoro"
    )

    private class Text(val short: String, private val body: String, val refs: List<String> = emptyList()) {
        val long: String get() = if (refs.isEmpty()) body
            else body + "\n\nRiferimenti tecnici, ove applicabili: " + refs.joinToString("; ") + "."
    }

    private val tileRefs = listOf("UNI 11493-1:2025 — piastrellature ceramiche", "UNI EN 12004-1:2017 — adesivi per piastrelle",
        "UNI EN 13888-1:2022 — stucchi per fughe")
    private val dryRefs = listOf("UNI 11424:2015 — sistemi in cartongesso su orditura metallica",
        "UNI EN 520 — lastre di gesso rivestito", "UNI EN 13963:2014 — stucchi per i giunti delle lastre")
    private val plasterRefs = listOf("UNI EN 998-1 — malte per intonaci interni ed esterni", "UNI EN 13914-2:2016 — intonaci interni")
    private val paintRefs = listOf("UNI EN 13300:2023 — pitture per pareti e soffitti interni")

    private val listTexts: Map<String, Text> = mapOf(
        "RAS-RETE-001" to Text("Rasatura armata con rete, contro le crepe",
            "Preparazione delle pareti con rimozione delle parti che non tengono e chiusura di buchi e crepe. Su tutta la " +
                "superficie si stende un rasante fibrorinforzato con rete in fibra di vetro annegata nel primo strato, poi " +
                "una seconda mano a finire. La rete tiene insieme la superficie ed evita che le crepe tornino. Alla fine " +
                "la parete è liscia, uniforme e pronta per la pittura.", plasterRefs),
        "PIT-LAV-001" to Text("Pittura lavabile, fondo e due mani",
            "Protezione di pavimenti, mobili, infissi e prese; spolveratura e stuccatura dei piccoli difetti. Si applica " +
                "un fissativo per uniformare l'assorbimento, poi due mani di pittura lavabile nel colore scelto, che si " +
                "pulisce con un panno umido senza rovinarsi. Alla fine si tolgono le protezioni e si pulisce la zona.", paintRefs),
        "PIT-BIA-001" to Text("Pittura bianca traspirante, fondo e due mani",
            "Protezione di pavimenti, mobili, infissi e prese; spolveratura e stuccatura dei piccoli difetti. Si applica " +
                "un fissativo per uniformare l'assorbimento, poi due mani di pittura bianca traspirante, stesa in modo " +
                "uniforme senza segni di rullo. Alla fine si tolgono le protezioni e si pulisce la zona.", paintRefs),
        "PAV-SPC-001" to Text("Pavimento SPC flottante, posa a incastro",
            "Controllo che il fondo sia asciutto, pulito e in piano. Si stende il materassino sottopavimento e si posano " +
                "le doghe SPC a incastro, senza colla, secondo il verso scelto, lasciando lungo le pareti lo spazio di " +
                "dilatazione previsto dal produttore. Sono compresi i tagli intorno a porte, tubi e angoli. Il pavimento è " +
                "resistente all'acqua e calpestabile subito.", listOf("UNI 11515-1:2026 — pavimenti resilienti e laminati")),
        "PAV-PIA-001" to Text("Posa piastrelle con collante adatto al formato",
            "Controllo di planarità e consistenza del fondo e tracciamento delle linee di posa. Le piastrelle si posano con " +
                "collante adatto al formato e all'ambiente, secondo lo schema scelto, con distanziatori e sistema " +
                "livellante per un piano senza scalini tra una piastrella e l'altra. Sono compresi i tagli a misura " +
                "intorno ad attacchi, porte e angoli. Le piastrelle sono escluse.", tileRefs),
        "PAV-AUT-001" to Text("Autolivellante per un fondo perfettamente in piano",
            "Pulizia e aspirazione del fondo, chiusura di crepe e buchi e stesura del primer. Si cola il massetto " +
                "autolivellante e lo si distribuisce su tutta la superficie, che si mette in piano da sola. Il fondo " +
                "diventa liscio e pronto per la posa del nuovo pavimento, rispettando i tempi di asciugatura del prodotto.", listOf("UNI EN 13813 — materiali per massetti", "UNI 11944:2024 — massetti per pavimentazioni")),
        "IMP-NAN-001" to Text("Impermeabilizzante cementizio tipo Nanoflex, con rete",
            "Pulizia del fondo e trattamento di angoli e raccordi con bandelle. Si stende un impermeabilizzante cementizio " +
                "elastico tipo Kerakoll Nanoflex in due mani, con la sua rete di rinforzo annegata nel primo strato. Lo " +
                "strato continuo, senza giunte, protegge da infiltrazioni le murature e i locali sotto.", listOf("UNI EN 14891:2017 (prodotti liquidi in esterno o piscina) — impermeabilizzanti liquidi sotto piastrella", "UNI 11493-1:2025 — piastrellature ceramiche")),
        "BAT-001" to Text("Battiscopa posato, tagli e angoli compresi",
            "Pulizia della fascia di posa lungo le pareti, taglio del battiscopa a misura e posa con collante o fissaggio " +
                "adatto. Sono compresi gli angoli interni ed esterni tagliati a regola e la sigillatura dove serve. Il " +
                "battiscopa è escluso, salvo diverso accordo."),
        "CAR-CON-001" to Text("Controsoffitto in cartongesso, pronto da pitturare",
            "Tracciamento della quota e montaggio della struttura metallica fissata al soffitto. Si avvitano le lastre in " +
                "cartongesso, si stuccano giunti e viti con nastro di rinforzo e si rasa tutta la superficie, pronta da " +
                "pitturare. Si possono predisporre i fori per faretti e aspiratore.", dryRefs),
        "CAR-MUR-001" to Text("Parete in cartongesso con pannelli OSB",
            "Tracciamento e montaggio della struttura metallica a pavimento, soffitto e pareti. La parete si chiude con " +
                "lastre in cartongesso e pannelli OSB, che la rendono più robusta e permettono di appendere carichi. Sono " +
                "comprese la stuccatura dei giunti e la rasatura, con la parete pronta da pitturare.", dryRefs),
        "TRAC-500" to Text("Chiusura tracce, intervento limitato",
            "Pulizia delle tracce lasciate dagli impianti, bloccaggio delle tubazioni e chiusura con malta cementizia fino " +
                "a filo della parete o del pavimento. Le superfici sono rifinite e pronte per intonaco, rasatura o posa. " +
                "Per poche tracce in un ambiente.", listOf("UNI EN 998-1 — malte per intonaci interni ed esterni")),
        "TRAC-900" to Text("Chiusura tracce, intervento medio-esteso",
            "Pulizia delle tracce lasciate dagli impianti, bloccaggio delle tubazioni e chiusura con malta cementizia fino " +
                "a filo della parete o del pavimento. Le superfici sono rifinite e pronte per intonaco, rasatura o posa. " +
                "Per le tracce di più ambienti.", listOf("UNI EN 998-1 — malte per intonaci interni ed esterni")),
        "TRAC-1500" to Text("Chiusura tracce, intervento esteso",
            "Pulizia delle tracce lasciate dagli impianti, bloccaggio delle tubazioni e chiusura con malta cementizia fino " +
                "a filo della parete o del pavimento. Le superfici sono rifinite e pronte per intonaco, rasatura o posa. " +
                "Per il rifacimento degli impianti di tutta la casa.", listOf("UNI EN 998-1 — malte per intonaci interni ed esterni"))
    )

    /** Per le voci scritte a mano: dalle parole del nome. L'ordine conta (la prima che combacia). */
    private val byWords: List<Pair<List<String>, Text>> = listOf(
        listOf("allestiment") to Text("Protezioni, zona di lavoro, carico e scarico",
            "Protezione con teli e cartoni di pavimenti, porte e mobili lungo il percorso di cantiere. Delimitazione della " +
                "zona di lavoro e predisposizione dei punti di carico e scarico del materiale. Le protezioni restano per " +
                "tutta la durata dei lavori e vengono tolte alla fine."),
        listOf("macerie", "ruderi") to Text("Macerie a impianto autorizzato, con formulario",
            "Insacco, carico e trasporto delle macerie a un impianto di recupero autorizzato, come previsto dal D.Lgs. " +
                "152/2006. Il materiale viaggia accompagnato dal formulario di identificazione dei rifiuti (FIR), di cui " +
                "viene consegnata copia.", listOf("D.Lgs. 152/2006 e s.m.i., Parte IV — gestione dei rifiuti")),
        listOf("smaltiment", "rifiuti") to Text("Rifiuti dei lavori smaltiti a norma",
            "Raccolta, separazione, trasporto e smaltimento a norma degli imballi, degli sfridi e di tutti i materiali di " +
                "risulta prodotti durante i lavori. Non resta niente in cantiere."),
        listOf("pulizia") to Text("Pulizia finale delle zone di lavoro",
            "A lavori finiti, pulizia accurata di pavimenti, rivestimenti, infissi e superfici delle zone di lavoro e dei " +
                "passaggi usati in cantiere. Gli ambienti si consegnano pronti da usare."),
        listOf("demoli", "rimozion") to Text("Demolizione controllata, macerie caricate",
            "Demolizione o rimozione controllata con attrezzature adatte, limitando polvere e vibrazioni, fino al supporto " +
                "sano. Le macerie vengono raccolte e caricate per lo smaltimento."),
        listOf("autolivell") to listTexts.getValue("PAV-AUT-001"),
        listOf("massett", "sottofond") to Text("Massetto rifatto o regolarizzato, in piano",
            "Preparazione del fondo, posa delle fasce di livello e getto del massetto cementizio, tirato in staggia e " +
                "frattazzato. Dove serve si formano le pendenze verso gli scarichi. Il piano resta pronto per la posa, " +
                "rispettando i tempi di asciugatura.", listOf("UNI 11944:2024 — massetti per pavimentazioni")),
        listOf("guaina", "impermeab", "nanoflex") to listTexts.getValue("IMP-NAN-001"),
        listOf("muffa") to Text("Muffa trattata e superficie risanata",
            "Rimozione delle finiture rovinate, trattamento della muffa con prodotto risanante e ripristino del fondo. Si " +
                "applicano fissativo e pittura antimuffa traspirante, adatta agli ambienti umidi.",
            listOf("UNI EN ISO 13788:2013 — rischio di condensa e muffa", "UNI EN 13300:2023 — pitture per pareti e soffitti interni")),
        listOf("rasatura armata", " rete") to listTexts.getValue("RAS-RETE-001"),
        listOf("rasatur", "stuccatur") to Text("Rasatura per pareti lisce e pronte",
            "Preparazione delle pareti con chiusura di buchi e crepe, poi rasatura in più mani e carteggiatura finale. La " +
                "superficie resta liscia, uniforme e pronta per la pittura.", plasterRefs),
        listOf("pittura estern", "pittura per estern", "pitturazione estern", "tinteggiatura estern", "pittura facciat",
            "pitturazione facciat", "tinteggiatura facciat", "pittura della facciat", "pitturazione della facciat",
            "tinteggiatura della facciat") to Text("Pittura per esterni nel colore scelto",
            "Pulizia della superficie e applicazione del fissativo adatto al fondo, poi pittura per esterni nel colore concordato.",
            listOf("UNI EN 1062-1 — pitture per murature esterne")),
        listOf("pittur", "tinteggi", "imbianc") to listTexts.getValue("PIT-BIA-001"),
        listOf("battiscop", "zoccolin") to listTexts.getValue("BAT-001"),
        listOf("controsoff") to listTexts.getValue("CAR-CON-001"),
        listOf("cartongess") to Text("Opere in cartongesso, pronte da pitturare",
            "Tracciamento e montaggio della struttura metallica, chiusura con lastre in cartongesso adatte all'ambiente, " +
                "stuccatura dei giunti con nastro e rasatura. La superficie resta pronta da pitturare.", dryRefs),
        listOf("spc", "lvt", "laminat", "parquet", "flottant") to listTexts.getValue("PAV-SPC-001"),
        listOf("piastrell", "gres", "rivestiment", "mosaic") to listTexts.getValue("PAV-PIA-001"),
        listOf("tracce") to listTexts.getValue("TRAC-500"),
        listOf("fugatur", "fughe") to Text("Fughe stuccate nel colore scelto",
            "Stuccatura delle fughe con stucco adatto all'ambiente, nel colore scelto, e pulizia dei residui dalla " +
                "superficie. Negli angoli e nei raccordi si mette il silicone antimuffa.", listOf("UNI EN 13888-1:2022 — stucchi per fughe"))
    )

    private fun capNumber(code: String): Int? = Regex("^CAP-(\\d{2})$").find(code)?.groupValues?.get(1)?.toInt()

    // Queste voci nominano un materiale ma non sono la sua posa: meglio nessun testo che uno sbagliato.
    private val notInstallation = Regex("^(?:sola |solo )?fornitura\\b(?! e posa)|\\b(?:lamatur|levigatur|smontagg|riparazion|sostituzion|lucidatur)")

    private fun byName(name: String): Text? {
        val n = name.lowercase()
        if (notInstallation.containsMatchIn(n)) return null
        return byWords.firstOrNull { (words, _) -> words.any { it in n } }?.second
    }

    /** Una riga, per le liste di scelta. Vuota se non c'e' niente da dire. */
    fun short(code: String, name: String = ""): String =
        capNumber(code)?.let { capShort[it] } ?: listTexts[code]?.short ?: byName(name)?.short ?: ""

    /** La descrizione completa per il preventivo. Vuota se non la conosciamo. */
    fun long(code: String, name: String = ""): String {
        if (capNumber(code) != null) StandardWorkCatalog.byCode(code)?.let { return it.customerDescription() }
        return listTexts[code]?.long ?: byName(name)?.long ?: ""
    }

    /** Il testo scritto resta; se manca, quello lungo. */
    fun forItem(code: String, name: String, current: String): String =
        current.takeIf { it.isNotBlank() } ?: long(code, name)
}
