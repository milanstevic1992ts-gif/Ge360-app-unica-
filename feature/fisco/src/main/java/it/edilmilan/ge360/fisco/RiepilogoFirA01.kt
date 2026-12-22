package it.edilmilan.ge360.fisco

import it.edilmilan.ge360.scanner.ScannerDocument
import it.edilmilan.ge360.spese.FinanceRecord
import java.time.LocalDate

/** Proiezione locale di prova. Nessuna scrittura su archivi, cassa o rete. */
internal object RiepilogoFirA01 {
    data class Legame(val documento: String, val revisione: Long, val importo: Long)
    data class Quota(val documento: String, val cantiere: String, val spesa: String?,
                     val centesimi: Long, val revisione: Long)
    data class Risultato(val totale: Long, val quote: List<Quota>, val differenza: Long) {
        val corrisponde get() = differenza == 0L
    }

    fun prepara(fattura: FatturaXml, legami: List<Legame>, archivio: List<ScannerDocument>,
                movimenti: List<FinanceRecord>): Risultato {
        require(!fattura.vendita && fattura.bolle.isEmpty()) { "Richiesto acquisto senza DDT" }
        require(legami.isNotEmpty() && legami.map { it.documento }.distinct().size == legami.size) {
            "Collegamenti FIR assenti o duplicati"
        }
        val voci = CostiFir.elenco(archivio, movimenti).groupBy { it.id }
        val quote = legami.sortedBy { it.documento }.map { link ->
            val voce = requireNotNull(voci[link.documento]?.singleOrNull()) { "FIR assente o ambiguo" }
            val doc = voce.doc
            require(doc.jobsiteId.isNotBlank() && doc.updatedAt == link.revisione &&
                voce.cents == link.importo && LocalDate.parse(doc.documentDate) <= LocalDate.parse(fattura.data)) {
                "Ricontrollare cantiere, data, revisione e costo del FIR"
            }
            Quota(doc.ge360Id, doc.jobsiteId, doc.expenseGe360Id.takeIf { it.isNotBlank() },
                link.importo, link.revisione)
        }
        val totaleFir = quote.fold(0L) { acc, q -> Math.addExact(acc,q.centesimi) }
        return Risultato(fattura.totale,quote,fattura.totale - totaleFir)
    }
}
