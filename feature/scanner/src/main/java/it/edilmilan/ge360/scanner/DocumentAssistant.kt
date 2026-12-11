package it.edilmilan.ge360.scanner

import android.content.Context
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.core.common.economy.EconomicEngine
import it.edilmilan.ge360.spese.FinanceRecord
import it.edilmilan.ge360.spese.FinanceStore
import java.io.File
import java.math.BigDecimal
import java.util.UUID

/** Read-only, deterministic document answers. No model output is used as a record or calculation. */
object DocumentAssistant {
    const val MAX_SOURCES = 50
    enum class Mode { SEARCH, FIR, SUPPLIER, RESIDUAL, DIFFERENCES }
    data class Question(val mode: Mode,val term: String = "")
    data class Source(val uuid: String,val site: String,val fir: Boolean,val label: String,val detail: String)
    data class Report(val title: String,val lines: List<String>,val sources: List<Source>,
                      val sourceCount: Int,val aggregate: String?)
    fun parse(raw: String): Question? {
        val q=SmartArchivePolicy.normalize(raw.trim().trimEnd('?','.','!'))
        if(q.length !in 1..300 || q.any { it.isISOControl() }) return null
        return when {
            q in setOf("ruderi","quanti ruderi ho smaltito","smaltimenti","peso netto fir") -> Question(Mode.FIR)
            q in setOf("fatture da saldare","quali fatture restano da saldare","residui fatture") -> Question(Mode.RESIDUAL)
            q in setOf("differenze ddt","quali fatture presentano differenze rispetto ai ddt","confronto fatture ddt") -> Question(Mode.DIFFERENCES)
            q.startsWith("fornitore ") -> Question(Mode.SUPPLIER,q.removePrefix("fornitore ").trim()).takeIf { it.term.isNotBlank() }
            q.startsWith("trova ") -> Question(Mode.SEARCH,q.removePrefix("trova ").trim()).takeIf { it.term.isNotBlank() }
            else -> null
        }
    }
    fun validUuid(value: String) = runCatching { UUID.fromString(value).toString()==value }.getOrDefault(false)
    fun read(context: Context, question: Question, scope: String): Report {
        require(scope.isBlank() || JobsiteStore(context).use { it.getByGe360Id(scope)!=null }) { "Cantiere non disponibile" }
        val docs=DocumentStore(context).use { it.list() }
        val payments=if(question.mode in setOf(Mode.SUPPLIER,Mode.RESIDUAL))
            runCatching { FinanceStore(context).use { it.all() } }.getOrNull() else null
        val fir=if(question.mode==Mode.FIR) FirStore(context).use { it.list() } else emptyList()
        return answer(question,scope,docs,payments,fir) { it.pdfPath.isNotBlank() && File(it.pdfPath).isFile }
    }
    private fun money(cents: Long) = EconomicEngine.euros(cents).toPlainString()+" EUR"
    private fun docSource(d: ScannerDocument, detail: String): Source = Source(d.ge360Id,d.jobsiteId,false,
        listOf(d.type,d.documentNumber,d.documentDate,d.supplier,d.jobsiteTitle).filter { it.isNotBlank() }.joinToString(" · "),detail)
    private fun result(title: String, lines: List<String>, sources: List<Source>, facts: String?): Report =
        Report(title,lines+listOf("Letture locali non atomiche; controlla i documenti originali."),
            sources.take(MAX_SOURCES),sources.size,facts)
    internal fun answer(question: Question,scope: String,all: List<ScannerDocument>,payments: List<FinanceRecord>?,
                        firRows: List<FirRecord>,pdfExists: (ScannerDocument)->Boolean): Report {
        val visible=all.filter { SmartArchivePolicy.visible(it,scope) }
        return when(question.mode) {
            Mode.SEARCH -> {
                require(question.term.isNotBlank())
                val snapshot=SmartArchivePolicy.build(all,null,scope,0,pdfExists)
                val found=SmartArchivePolicy.filter(snapshot,question.term,SmartArchivePolicy.Filter(),MAX_SOURCES)
                Report("Ricerca documenti",listOf(found.total.toString()+" documenti corrispondenti.",
                    "Risultati testuali, non verifica del contenuto. Lettura locale non atomica."),
                    found.hits.map { docSource(it.entry.doc,it.snippet.ifBlank { "Corrispondenza nei metadati" }) },
                    found.total,"Documenti corrispondenti: "+found.total)
            }
            Mode.FIR -> {
                val scoped=firRows.filter { scope.isBlank() || it.jobsiteId==scope }
                val counts=firRows.groupingBy { FirIntelligence.identity(it.firNumber) }.eachCount()
                val eligible=scoped.filter { r ->
                    val n=FirIntelligence.identity(r.firNumber)
                    n.isNotBlank() && counts[n]==1 && FirIntelligence.totals(listOf(r)).counted==1
                }
                val totals=FirIntelligence.totals(eligible)
                val excluded=scoped.size-eligible.size
                val lines=listOf(if(eligible.isEmpty()) "Nessuna scheda FIR calcolabile: peso netto non determinato."
                    else "Peso netto registrato nelle schede FIR chiuse e coerenti: "+totals.kg.stripTrailingZeros().toPlainString()+" kg",
                    "Schede conteggiate: "+eligible.size+"/"+scoped.size+" · escluse: "+excluded,
                    "Escluse schede aperte, duplicate (anche fuori cantiere), prive di netto o incoerenti. Non è un totale ambientale certificato.")
                result("Smaltimenti registrati",lines,scoped.map { r ->
                    Source(r.ge360Id,r.jobsiteId,true,"FIR "+r.firNumber+" · "+r.jobsiteTitle+" · "+r.issueDate,
                        if(r in eligible) "Netto registrato: "+BigDecimal.valueOf(r.netWeightKg!!).toPlainString()+" kg"
                        else "Escluso dal totale")
                },if(eligible.isEmpty()) null else "Peso netto FIR chiusi calcolabili (kg): "+totals.kg.toPlainString()+"\nSchede conteggiate: "+eligible.size+"\nSchede escluse: "+excluded)
            }
            Mode.SUPPLIER -> {
                val target=SupplierIntelligence.profiles(visible).filter { p ->
                    p.aliases.any { SmartArchivePolicy.normalize(it)==SmartArchivePolicy.normalize(question.term) } ||
                        (p.vat!=null && p.vat==SupplierIntelligence.vat(question.term))
                }
                if(target.size!=1) result("Identità fornitore da verificare",
                    listOf(if(target.isEmpty()) "Nessun fornitore con nome esatto o P.IVA indicata." else
                        "Più identità corrispondenti: usa la P.IVA confermata; nessuna somma effettuata."),
                    emptyList(),null)
                else invoices(target.single().documents.filter { it.type=="FATTURA" },all,payments,pdfExists,
                    "Fatture del fornitore · "+target.single().displayName,false)
            }
            Mode.RESIDUAL -> invoices(visible.filter { it.type=="FATTURA" },all,payments,pdfExists,"Residui fatture registrate",true)
            Mode.DIFFERENCES -> {
                val snapshot=SmartArchivePolicy.build(all,null,scope,0,pdfExists)
                val byId=all.associateBy { it.ge360Id }
                val sources=mutableListOf<Source>()
                var comparable=0; var different=0; var excluded=0
                val invoices=snapshot.entries.filter { it.doc.type=="FATTURA" }
                invoices.forEach { e ->
                    val d=e.doc
                    if(!e.relation.startsWith("DDT collegati:")) {
                        excluded++; sources += docSource(d,"Collegamenti assenti o da verificare")
                    } else {
                        val report=runCatching {
                            val links=DocumentReconciliation.decode(d.ddtReconciliation) ?: error("Link assente")
                            DocumentReconciliation.compare(d,links.deliveries.map { byId[it.id] ?: error("DDT mancante") })
                        }.getOrNull()
                        if(report==null || report.unavailable) {
                            excluded++; sources += docSource(d,"Righe OCR insufficienti")
                        } else {
                            comparable++
                            val n=report.rows.count { it.difference!=DocumentReconciliation.Difference.SAME }
                            if(n>0) { different++; sources += docSource(d,"Differenze OCR rilevate: "+n) }
                        }
                    }
                }
                result("Differenze fatture / DDT",listOf(if(comparable==0) "Nessuna fattura confrontabile: differenze non determinabili."
                    else "Fatture con differenze OCR: "+different,
                    "Confrontabili: "+comparable+"/"+invoices.size+" · non confrontabili: "+excluded,
                    "Il confronto è parziale: quantità e unità esatte, non verifica di consegna o prezzo."),
                    sources,if(comparable==0) null else "Fatture con differenze OCR: "+different+"\nFatture confrontabili: "+comparable+"\nFatture non confrontabili: "+excluded)
            }
        }
    }
    private fun invoices(rows: List<ScannerDocument>,all: List<ScannerDocument>,payments: List<FinanceRecord>?,
                         pdfExists:(ScannerDocument)->Boolean,title:String,residualOnly:Boolean): Report {
        if(payments==null) return result(title,listOf("Registro Spese non disponibile. Nessun saldo calcolato."),
            rows.map { docSource(it,"Pagamento non verificabile") },null)
        var billed=0L; var paid=0L; var residual=0L; var counted=0; var excluded=0; var outstanding=0
        val sources=mutableListOf<Source>()
        rows.forEach { d ->
            val summary=runCatching {
                require(pdfExists(d))
                val p=SupplierIntelligence.profiles(listOf(d)).single()
                SupplierIntelligence.summary(p,all,payments).takeIf { it.counted==1 }
            }.getOrNull()
            val sums=summary?.let { runCatching {
                Triple(Math.addExact(billed,it.billed),Math.addExact(paid,it.linkedPaid),Math.addExact(residual,it.residual))
            }.getOrNull() }
            if(summary==null || sums==null) {
                excluded++; sources += docSource(d,"Esclusa: dati, PDF, duplicati o pagamenti da verificare")
            } else {
                billed=sums.first; paid=sums.second; residual=sums.third; counted++
                if(summary.residual>0) outstanding++
                if(!residualOnly || summary.residual>0) sources += docSource(d,
                    "Totale "+money(summary.billed)+" · uscite collegate "+money(summary.linkedPaid)+" · residuo stimato "+money(summary.residual))
            }
        }
        val lines=if(counted==0) listOf("Nessuna fattura calcolabile; saldo non determinato.","Fatture escluse: "+excluded)
        else listOf("Totale fatture calcolabili: "+money(billed),"Uscite effettive collegate: "+money(paid),
            "Residuo stimato: "+money(residual),"Fatture con residuo positivo: "+outstanding,
            "Calcolabili: "+counted+"/"+rows.size+" · escluse: "+excluded)
        return result(title,lines+listOf("Non è il debito totale né una prova bancaria: pagamenti non collegati non sono conteggiati."),
            sources,if(counted==0) null else "Fatturato calcolabile (EUR): "+money(billed)+"\nUscite collegate (EUR): "+money(paid)+
                "\nResiduo stimato (EUR): "+money(residual)+"\nFatture calcolabili: "+counted+"\nFatture escluse: "+excluded)
    }
}
