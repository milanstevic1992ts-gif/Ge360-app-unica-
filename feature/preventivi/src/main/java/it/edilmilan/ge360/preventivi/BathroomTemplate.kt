package it.edilmilan.ge360.preventivi

import java.util.UUID

/**
 * Modello unico del bagno (sostituisce le vecchie versioni): un solo lavoro a
 * corpo, tutto compreso, con le voci descritte per esteso, piu' gli opzionali
 * fuori dal totale. Testi concordati con Milan il 21/12/2026.
 *
 * Scelte:
 * - vasca oppure piatto doccia da togliere (una sola);
 * - lavori idraulici ed elettrici: di default esclusi, si accendono su necessita';
 * - opzionali: impermeabilizzazione, muretto per cassetta a incasso, muretti,
 *   controsoffitto, trasporto difficoltoso, ognuno con il suo prezzo.
 *
 * Le scelte restano scritte nella voce principale (nota interna), cosi' riaprendo
 * il modello si ritrova tutto com'era. Regole pure con test ([BathroomTemplateTest]).
 */
object BathroomTemplate {
    const val MAIN_CODE = "BAGNO-COMPLETO"
    const val OPTIONAL_PREFIX = "BAGNO-OPZ-"
    const val ROOM = "Bagno"
    const val TITLE = "Ristrutturazione completa del bagno"
    private const val NOTE_MARKER = "[GE360_BAGNO]"

    /** Le vecchie versioni del bagno a listino: non si propongono piu' nei preventivi nuovi. */
    val RETIRED_CODES = setOf("BAG-PIC-001", "BAG-GRA-001", "BAG-STD-001")

    fun offerable(code: String): Boolean = code !in RETIRED_CODES

    enum class WetArea { BATH, SHOWER }

    data class Options(val wetArea: WetArea = WetArea.BATH, val plumbing: Boolean = false, val electrical: Boolean = false)

    data class Optional(val key: String, val title: String, val description: String) {
        val code: String get() = OPTIONAL_PREFIX + key
    }

    val optionals: List<Optional> = listOf(
        Optional("IMPERM", "Impermeabilizzazione della zona doccia",
            "Prima della posa, sul fondo e sulle pareti della doccia si stende una guaina liquida impermeabilizzante, " +
                "in due mani incrociate. Negli angoli, nei raccordi a pavimento e intorno a scarichi e attacchi si mettono " +
                "bandelle e collari. Protegge le murature e gli ambienti sotto da infiltrazioni nel tempo."),
        Optional("CASSETTA", "Muretto di chiusura per cassetta a incasso",
            "Costruzione del muretto in mattoni pieni a chiusura della cassetta di scarico a incasso, già posata " +
                "dall'idraulico, con malta cementizia. Il muretto è finito a piombo e pronto per il rivestimento. " +
                "La fornitura e la posa della cassetta sono escluse."),
        Optional("MURETTI", "Costruzione di muretti",
            "Muretti e mensole in mattoni pieni per nicchie, ripiani o per nascondere le tubazioni, a misura, con malta " +
                "cementizia. Sono finiti a piombo e pronti per il rivestimento."),
        Optional("CONTROSOFFITTO", "Controsoffitto",
            "Controsoffitto in cartongesso idrorepellente su struttura metallica, con stuccatura dei giunti e rasatura, " +
                "pronto da pitturare. Si possono predisporre i fori per i faretti e per l'aspiratore."),
        Optional("TRASPORTO", "Trasporto difficoltoso",
            "Movimentazione a mano di materiali e macerie quando l'accesso è difficile: ascensore assente o non " +
                "utilizzabile, piani alti, scale strette, zona a traffico limitato o scarico lontano dal portone. Copre il " +
                "tempo e il personale in più per salire e scendere il materiale.")
    )

    private fun wetTitle(o: Options) = if (o.wetArea == WetArea.BATH) "vasca da bagno" else "piatto doccia"

    private fun wetRemoval(o: Options) = if (o.wetArea == WetArea.BATH)
        "Si rimuove la vasca, con il pannello di chiusura e la muratura o il rivestimento di contorno, tagliandola o " +
            "smontandola se serve per farla uscire."
    else "Si rimuove il piatto doccia con il suo sottofondo, il box o le pareti doccia e i profili; il piano resta " +
        "pronto per il nuovo massetto o il nuovo piatto."

    /** Le voci del lavoro a corpo, nell'ordine di cantiere. */
    fun voices(o: Options): List<Pair<String, String>> = buildList {
        add("Allestimento del cantiere" to
            "Protezione con teli e cartoni di pavimenti, porte e mobili lungo il percorso dall'ingresso al bagno. " +
            "Delimitazione della zona di lavoro e predisposizione dei punti di carico e scarico del materiale. Le " +
            "protezioni restano per tutta la durata dei lavori e vengono tolte alla fine.")
        add("Smontaggio di sanitari, accessori e ${wetTitle(o)}" to
            "Si chiude l'acqua e si scollegano rubinetterie e scarichi. Su tutti gli attacchi di acqua calda e fredda si " +
            "mettono tappi di sicurezza, e gli scarichi rimasti aperti si chiudono con tappi provvisori contro odori e " +
            "detriti. Poi si smontano vaso, bidet, lavabo, rubinetterie, specchi e accessori. ${wetRemoval(o)} Gli " +
            "elementi da tenere vengono smontati con cura e messi da parte; gli altri si caricano per lo smaltimento. " +
            "Così l'impianto resta in sicurezza per tutti i giorni di cantiere.")
        add("Demolizioni" to
            "Rimozione dei rivestimenti a parete e del pavimento esistente, con il relativo sottofondo dove serve, fino ad " +
            "arrivare al supporto sano. Le demolizioni si fanno con attrezzature adatte, limitando polvere e vibrazioni. " +
            "È compreso il carico delle macerie.")
        add("Smaltimento e trasporto delle macerie secondo legge" to
            "Insacco, carico e trasporto delle macerie delle demolizioni a un impianto di recupero autorizzato, come " +
            "previsto dal D.Lgs. 152/2006. Il materiale viaggia accompagnato dal formulario di identificazione dei " +
            "rifiuti (FIR), di cui viene consegnata copia.")
        if (o.plumbing) add("Impianto idraulico" to
            "Rifacimento dell'impianto idraulico del bagno sottotraccia, con tubazioni multistrato per l'acqua calda e " +
            "fredda e tubazioni in polipropilene per gli scarichi. Sono compresi gli attacchi per vaso, bidet, lavabo e " +
            (if (o.wetArea == WetArea.BATH) "vasca" else "doccia") + ", con raccordi, collettori e prova di tenuta prima " +
            "della chiusura delle tracce. A fine lavori si montano e si collegano i sanitari e le rubinetterie forniti " +
            "dal cliente.")
        if (o.electrical) add("Impianto elettrico" to
            "Rifacimento dell'impianto elettrico del bagno sottotraccia, con nuove linee, scatole e frutti per i punti " +
            "luce, le prese e l'aspiratore, secondo le distanze di sicurezza previste per i locali da bagno. A fine " +
            "lavori viene rilasciata la dichiarazione di conformità dell'impianto dall'impresa abilitata che lo " +
            "esegue. Le placche sono comprese nella serie standard; quelle di serie diverse sono a parte.")
        add((if (o.plumbing) "Chiusura delle tracce dopo il rifacimento dell'impianto idraulico"
            else "Chiusura delle tracce dopo l'intervento dell'idraulico") to
            "Quando l'idraulico ha finito i nuovi impianti, si chiudono tutte le tracce a pavimento e a parete con malta " +
            "cementizia. Le tubazioni vengono protette e bloccate, e le superfici sono rifinite a filo, pronte per " +
            "massetto e intonaci.")
        add("Sistemazione delle malte" to
            "Ripristino delle pareti dopo le demolizioni: riempimento dei vuoti, ricostruzione degli spigoli e " +
            "regolarizzazione degli intonaci con malte adatte. Le superfici restano piane e pronte per la posa.")
        add("Sistemazione del massetto" to
            "Ripristino e livellamento del sottofondo dove è rovinato o non in piano, con le pendenze corrette verso gli " +
            "scarichi. Il piano resta pronto per la posa del nuovo pavimento.")
        add("Posa delle piastrelle a pavimento" to
            "Posa di piastrelle in gres porcellanato o ceramica sul massetto preparato, con collante cementizio adatto al " +
            "formato. La posa segue lo schema scelto, con distanziatori e sistema autolivellante per un piano perfetto. " +
            "Sono compresi le pendenze verso gli scarichi e i tagli a misura. Le piastrelle sono escluse.")
        add("Posa delle piastrelle a parete" to
            "Posa del rivestimento in ceramica o gres sulle pareti preparate, fino all'altezza concordata, con collante " +
            "adatto al formato e partenza a livello. Sono compresi l'allineamento delle fughe con il pavimento, i tagli " +
            "intorno ad attacchi, scarichi e nicchie e i profili angolari dove servono. Le piastrelle sono escluse.")
        add("Fugatura delle piastrelle" to
            "Stuccatura delle fughe di pavimento e rivestimento con stucco cementizio o epossidico, nel colore scelto, " +
            "con pulizia dei residui dalla superficie. Negli angoli e nei raccordi con i sanitari si mette il silicone " +
            "sanitario antimuffa, per una chiusura impermeabile.")
        add("Rasatura e carteggiatura" to
            "Rasatura delle pareti e del soffitto rimasti senza piastrelle, in più mani, con carteggiatura finale per una " +
            "superficie liscia e uniforme, pronta da pitturare.")
        add("Pittura antimuffa" to
            "Applicazione di un fondo e di due mani di pittura antimuffa traspirante, adatta agli ambienti umidi, su pareti " +
            "e soffitto non rivestiti. Il colore è a scelta del cliente.")
        add("Pulizia finale" to
            "A lavori finiti, pulizia accurata di sanitari, rivestimenti, pavimenti, vetri e superfici del bagno, e della " +
            "zona di passaggio usata in cantiere. Si consegna il bagno pronto da usare.")
        add("Smaltimento dei rifiuti delle lavorazioni" to
            "Raccolta, separazione, trasporto e smaltimento a norma degli imballi, degli sfridi e di tutti i materiali di " +
            "risulta prodotti durante i lavori. In casa non resta niente.")
    }

    /** Nota sotto il prezzo: cambia da sola con idraulico ed elettricista. */
    fun exclusionNote(o: Options): String {
        val trades = listOfNotNull(if (!o.plumbing) "dell'idraulico" else null, if (!o.electrical) "dell'elettricista" else null)
        val excluded = buildList {
            if (trades.isNotEmpty()) add("gli interventi " + trades.joinToString(" e "))
            add("la fornitura di piastrelle e sanitari")
            add("la cassetta di scarico")
        }
        val list = if (excluded.size == 1) excluded.first()
            else excluded.dropLast(1).joinToString(", ") + " e " + excluded.last()
        return "Allestimento, smaltimenti, trasporti e pulizia sono compresi nel prezzo. Sono esclusi $list."
    }

    fun description(o: Options): String = buildString {
        append("Lavori a corpo, comprensivi di tutte le voci elencate.")
        voices(o).forEachIndexed { i, (title, text) ->
            append("\n\n").append(i + 1).append(". ").append(title).append(".\n").append(text)
        }
        append("\n\n").append(exclusionNote(o))
    }

    fun encode(o: Options): String = "$NOTE_MARKER wet=${o.wetArea.name};idr=${if (o.plumbing) 1 else 0};ele=${if (o.electrical) 1 else 0}"

    /** Le scelte salvate nella voce principale, per riaprire il modello com'era. */
    fun decode(note: String): Options? {
        val line = note.lineSequence().firstOrNull { it.startsWith(NOTE_MARKER) } ?: return null
        val map = line.removePrefix(NOTE_MARKER).trim().split(';').mapNotNull {
            val parts = it.split('=', limit = 2); if (parts.size == 2) parts[0].trim() to parts[1].trim() else null
        }.toMap()
        return Options(if (map["wet"] == WetArea.SHOWER.name) WetArea.SHOWER else WetArea.BATH, map["idr"] == "1", map["ele"] == "1")
    }

    fun isTemplateItem(item: EstimateItem): Boolean =
        item.priceListCode == MAIN_CODE || item.priceListCode.startsWith(OPTIONAL_PREFIX)

    /**
     * Le voci da mettere nel preventivo: il bagno a corpo (prezzo 0 = da mettere)
     * e gli opzionali scelti, fuori dal totale. [existing] sono le voci gia' nel
     * preventivo: si tengono id e note, si sostituisce il resto.
     */
    fun items(o: Options, price: Double, chosen: Map<String, Double>, existing: List<EstimateItem> = emptyList()): List<EstimateItem> {
        val byCode = existing.filter(::isTemplateItem).associateBy { it.priceListCode }
        val main = (byCode[MAIN_CODE]?.copy() ?: EstimateItem(ge360Id = UUID.randomUUID().toString())).apply {
            priceListCode = MAIN_CODE
            section = ROOM; room = ROOM; category = "Bagno a corpo"
            name = TITLE
            description = description(o)
            quantity = 1.0; unit = "corpo"; priceMode = "body"
            unitPrice = price.coerceAtLeast(0.0)
            included = true; optional = false
            internalNote = (internalNote.lineSequence().filterNot { it.startsWith(NOTE_MARKER) }.toList() + encode(o))
                .filter { it.isNotBlank() }.joinToString("\n")
        }
        val extras = optionals.filter { it.key in chosen }.map { opt ->
            (byCode[opt.code]?.copy() ?: EstimateItem(ge360Id = UUID.randomUUID().toString())).apply {
                priceListCode = opt.code
                section = ROOM; room = ROOM; category = "Bagno · opzionali"
                name = opt.title
                description = opt.description
                quantity = 1.0; unit = "corpo"; priceMode = "body"
                unitPrice = (chosen[opt.key] ?: 0.0).coerceAtLeast(0.0)
                included = true; optional = true
            }
        }
        return listOf(main) + extras
    }

    /** Applica il modello: toglie le voci del modello di prima e mette le nuove, il resto resta com'e'. */
    fun apply(record: EstimateRecord, o: Options, price: Double, chosen: Map<String, Double>) {
        val fresh = items(o, price, chosen, record.items)
        val keep = record.items.filterNot(::isTemplateItem)
        record.items.clear()
        record.items.addAll(fresh + keep)
    }
}
