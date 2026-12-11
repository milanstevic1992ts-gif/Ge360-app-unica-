package it.edilmilan.ge360.scanner

import java.text.Normalizer
import java.time.LocalDate
import java.util.Locale
import it.edilmilan.ge360.spese.FinanceRecord
import it.edilmilan.ge360.spese.InvoicePaymentLink

/** Read-only projection. All folders refer to the same canonical document UUID. */
internal object SmartArchivePolicy {
    const val PAGE_SIZE = 50
    data class Filter(val type: String? = null, val site: String? = null, val supplier: String? = null,
                      val month: String? = null, val fir: String? = null, val issuesOnly: Boolean = false) {
        fun count() = listOf(type,site,supplier,month,fir).count { it != null } + if (issuesOnly) 1 else 0
    }
    data class Entry(val doc: ScannerDocument, val issues: List<String>, val relation: String,
                     val expense: String, val folder: String)
    data class Snapshot(val entries: List<Entry>, val drafts: Int, val financeAvailable: Boolean)
    data class Hit(val entry: Entry, val snippet: String)
    data class Results(val hits: List<Hit>, val total: Int, val issues: Int)
    fun normalize(value: String): String = Normalizer.normalize(value,Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"),"").lowercase(Locale.ROOT).replace(Regex("\\s+")," ").trim()
    fun month(d: ScannerDocument): String = runCatching { LocalDate.parse(d.documentDate).toString().take(7) }.getOrDefault("")
    fun supplier(d: ScannerDocument): String = SupplierIntelligence.key(d) ?: if(d.supplier.isNotBlank())
        "subject:"+SupplierIntelligence.name(d.supplier) else ""
    fun fir(d: ScannerDocument): String = if(d.type=="FIR" && d.documentNumber.isNotBlank())
        FirIntelligence.identity(d.documentNumber) else ""
    fun folder(d: ScannerDocument): String = if (fir(d).isNotBlank())
        "fir:"+d.jobsiteId+":"+fir(d) else "document:"+d.ge360Id
    fun visible(d: ScannerDocument, scope: String) = scope.isBlank() || scope==d.jobsiteId

    fun build(all: List<ScannerDocument>, payments: List<FinanceRecord>?, scope: String, drafts: Int,
              pdfExists: (ScannerDocument) -> Boolean): Snapshot {
        val byId = all.associateBy { it.ge360Id }
        // Duplicate checks are limited to candidates with the same type, date and number.
        val duplicateIds = all.filter { it.type in setOf("DDT","FATTURA") && it.documentNumber.isNotBlank() && it.documentDate.isNotBlank() }
            .groupBy { Triple(it.type,it.documentDate,DocumentReconciliation.number(it.documentNumber)) }
            .values.flatMap { group -> group.filter { a -> group.any { SupplierIntelligence.possibleDuplicate(a,it) } } }
            .map { it.ge360Id }.toSet()
        val decoded = all.filter { it.ddtReconciliation.isNotBlank() }.associate { it.ge360Id to
            runCatching { DocumentReconciliation.decode(it.ddtReconciliation) } }
        val invalidLinks = decoded.values.any { it.isFailure }
        val owners = mutableMapOf<String,MutableList<String>>()
        decoded.forEach { (id,result) -> result.getOrNull()?.deliveries?.forEach { link ->
            owners.getOrPut(link.id) { mutableListOf() }.add(id)
        } }
        val existingPdf = all.associate { it.ge360Id to pdfExists(it) }
        val linkedInvoices = decoded.mapValues { (id,result) ->
            val inv=byId[id]
            val links=result.getOrNull()
            inv != null && links != null && inv.type=="FATTURA" && existingPdf[id]==true && !invalidLinks &&
                id !in duplicateIds && links.invoiceFingerprint==DocumentReconciliation.fingerprint(inv) &&
                links.deliveries.all { link ->
                    val d=byId[link.id]
                    d!=null && existingPdf[link.id]==true && link.id !in duplicateIds &&
                        DocumentReconciliation.compatible(inv,d) && DocumentReconciliation.fingerprint(d)==link.fingerprint &&
                        owners[link.id]==listOf(id)
                }
        }
        val expenseById=payments?.associateBy { it.ge360Id }
        val paymentRefs=mutableMapOf<String,MutableSet<String>>()
        payments?.forEach { row -> InvoicePaymentLink.refs(row.note).forEach { ref ->
            paymentRefs.getOrPut(ref.documentId){mutableSetOf()}.add(row.ge360Id)
        } }
        val entries=all.filter { visible(it,scope) }.map { d ->
            val issues=mutableListOf<String>()
            if(existingPdf[d.ge360Id]!=true) issues += "PDF mancante"
            if(d.ge360Id in duplicateIds) issues += "Possibile duplicato"
            if(month(d).isBlank()) issues += "Data da verificare"
            if(d.type in setOf("FIR","DDT","FATTURA") && d.documentNumber.isBlank()) issues += "Numero mancante"
            if(d.type in setOf("DDT","FATTURA") && d.supplier.isBlank()) issues += "Fornitore mancante"
            if(d.ocrText.isBlank()) issues += "Testo OCR assente"
            val relation=when {
                d.ddtReconciliation.isNotBlank() && linkedInvoices[d.ge360Id]==true -> "DDT collegati: "+decoded[d.ge360Id]?.getOrNull()?.deliveries?.size
                d.ddtReconciliation.isNotBlank() -> { issues += "Collegamenti DDT da verificare"; "Riconciliazione da verificare" }
                owners[d.ge360Id]?.isNotEmpty()==true -> {
                    val refs=owners[d.ge360Id].orEmpty()
                    if(refs.size==1 && linkedInvoices[refs.first()]==true) "Fattura collegata"
                    else { issues += "Collegamenti fattura da verificare"; "Riconciliazione da verificare" }
                }
                invalidLinks && d.type=="DDT" -> { issues += "Archivio collegamenti non verificabile"; "" }
                else -> ""
            }
            val marked=paymentRefs[d.ge360Id].orEmpty()
            val expense=when {
                payments==null && (d.expenseGe360Id.isNotBlank() || d.type=="FATTURA") -> {
                    issues += "Spese non verificabili"; "Spese non disponibili"
                }
                d.expenseGe360Id.isNotBlank() && expenseById?.containsKey(d.expenseGe360Id)!=true -> {
                    issues += "Spesa collegata mancante"; "Spesa mancante"
                }
                d.type=="FATTURA" && d.expenseGe360Id.isNotBlank() && d.expenseGe360Id !in marked -> {
                    issues += "Pagamento storico da verificare"; "Spesa storica"
                }
                d.type=="FATTURA" && marked.isNotEmpty() -> "Riferimenti pagamenti: "+marked.size
                d.expenseGe360Id.isNotBlank() -> "Spesa collegata"
                else -> ""
            }
            Entry(d,issues,relation,expense,folder(d))
        }.sortedWith(compareByDescending<Entry>{month(it.doc).isNotBlank()}.thenByDescending{it.doc.documentDate}
            .thenByDescending{it.doc.createdAt}.thenByDescending{it.doc.id})
        return Snapshot(entries,drafts,payments!=null)
    }

    fun filter(snapshot: Snapshot, query: String, f: Filter, limit: Int): Results {
        val terms=normalize(query).split(' ').filter{it.isNotBlank()}.distinct()
        val hits=mutableListOf<Hit>()
        var count=0; var problems=0
        snapshot.entries.forEach { e ->
            val d=e.doc
            if((f.type!=null && d.type!=f.type) || (f.site!=null && d.jobsiteId!=f.site) ||
                (f.supplier!=null && supplier(d)!=f.supplier) || (f.month!=null && month(d)!=f.month) ||
                (f.fir!=null && e.folder!=f.fir) || (f.issuesOnly && e.issues.isEmpty())) return@forEach
            if(terms.isNotEmpty()){
                val metadata=normalize(listOf(d.type,d.documentNumber,d.documentDate,d.supplier,d.supplierVat,
                    d.category,d.jobsiteCode,d.jobsiteTitle,d.toolName,d.toolType).joinToString(" "))
                val missing=terms.filterNot { it in metadata }
                if(missing.isNotEmpty() && !missing.all { it in normalize(d.ocrText) }) return@forEach
            }
            count++; if(e.issues.isNotEmpty()) problems++
            if(hits.size<limit.coerceAtLeast(PAGE_SIZE)){
                val snippet=if(terms.isEmpty()) "" else d.ocrText.lineSequence()
                    .firstOrNull { line -> val n=normalize(line); terms.any { it in n } }
                    ?.trim()?.take(160).orEmpty()
                hits += Hit(e,snippet)
            }
        }
        return Results(hits,count,problems)
    }
}
