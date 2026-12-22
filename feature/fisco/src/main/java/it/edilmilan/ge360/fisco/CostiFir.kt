package it.edilmilan.ge360.fisco

import it.edilmilan.ge360.scanner.ScannerDocument
import it.edilmilan.ge360.spese.FinanceRecord
import it.edilmilan.ge360.spese.FinanceScope
import it.edilmilan.ge360.spese.FinanceType
import java.math.BigDecimal
import java.time.LocalDate

internal object CostiFir {
    data class Voce(val doc: ScannerDocument, val cents: Long?, val stato: String) {
        val id get() = doc.ge360Id
        val numero get() = doc.documentNumber.trim().uppercase().filter { it.isLetterOrDigit() }
        val etichetta get() = listOf("FIR " + doc.documentNumber, doc.documentDate,
            doc.jobsiteCode, doc.jobsiteTitle, doc.supplier, cents?.let { FatturaXml.euro(it) }.orEmpty(), stato)
            .filter { it.isNotBlank() }.joinToString(" · ")
    }

    private fun centesimi(v: Double?) = v?.takeIf { it.isFinite() && it > 0 && it < 1e10 }?.let {
        runCatching { BigDecimal.valueOf(it).movePointRight(2).longValueExact() }.getOrNull()
    }

    fun elenco(docs: List<ScannerDocument>, movimenti: List<FinanceRecord>): List<Voce> {
        val spese = movimenti.associateBy { it.ge360Id }
        val usi = docs.filter { it.expenseGe360Id.isNotBlank() }.groupingBy { it.expenseGe360Id }.eachCount()
        val voci = docs.filter { it.type == "FIR" }.map { d ->
            val spesa = spese[d.expenseGe360Id]
            val costo = centesimi(d.totalAmount)
            val pagato = centesimi(spesa?.amount)
            val errore = when {
                d.ge360Id.isBlank() || d.documentNumber.none { it.isLetterOrDigit() } -> "Completa numero FIR"
                runCatching { LocalDate.parse(d.documentDate) }.isFailure -> "Completa la data"
                d.status == ScannerDocument.STATUS_NO_EXPENSE -> "Senza costo proprio"
                d.expenseGe360Id.isBlank() && d.status == ScannerDocument.STATUS_EXPENSE_CREATED -> "Verifica collegamento"
                d.expenseGe360Id.isBlank() && costo != null -> return@map Voce(d,costo,"Da documento")
                d.expenseGe360Id.isBlank() -> "Inserisci il costo"
                spesa == null || pagato == null -> "Spesa da verificare"
                spesa.type != FinanceType.EXPENSE || spesa.scope != FinanceScope.BUSINESS -> "Verifica uscita aziendale"
                usi[d.expenseGe360Id] != 1 -> "Spesa collegata più volte"
                spesa.jobsiteId != d.jobsiteId -> "Cantiere diverso in Spese"
                d.totalAmount != null && costo != pagato -> "Costo diverso in Spese"
                else -> return@map Voce(d,pagato,"Già in Spese")
            }
            Voce(d,null,errore)
        }
        val numeri = voci.groupingBy { it.numero }.eachCount()
        return voci.map { if ((numeri[it.numero] ?: 0) > 1) it.copy(cents=null, stato="Numero FIR duplicato") else it }
    }

    fun verifica(totale: Long, richiesti: Collection<String>, voci: List<Voce>): FatturaXml.Esito {
        val ids = richiesti.toSet()
        val selezione = voci.filter { it.id in ids }
        if (ids.isEmpty() || ids.size != richiesti.size || selezione.size != ids.size ||
            selezione.any { it.cents == null } || selezione.map { it.id }.toSet() != ids)
            return FatturaXml.Esito(false,"FIR mancanti, duplicati o da verificare")
        val somma = selezione.sumOf { it.cents!! }
        return FatturaXml.Esito(totale == somma,
            "${ids.size} FIR · somma ${FatturaXml.euro(somma)} · differenza ${FatturaXml.euro(totale-somma)}")
    }
}
