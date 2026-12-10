package it.edilmilan.ge360.scanner

import java.text.Normalizer
import java.util.Locale

/** Deterministic evidence, not calibrated probability. No provider, storage or economic side effects. */
internal object DocumentClassificationEngine {
    enum class State { RECOGNIZED, UNCERTAIN, MIXED }
    data class Decision(val type: String, val state: State, val reasons: List<String>,
                        val weighingOnly: Boolean = false, val creditNote: Boolean = false) {
        fun summary(): String = when (state) {
            State.RECOGNIZED -> "Tipo suggerito: " + if (weighingOnly) "FIR · tagliando pesa" else type
            State.UNCERTAIN -> if (creditNote) "Nota di credito: verifica separatamente" else
                if (weighingOnly) "Tagliando pesa senza FIR identificato" else "Tipo non determinato: scegli manualmente"
            State.MIXED -> "Fascicolo misto: acquisisci i documenti separatamente"
        } + if (reasons.isEmpty()) "" else "\n" + reasons.joinToString(" · ")
    }

    private val invoiceHeader = Regex("^(?:FATTURA(?:\\s+(?:IMMEDIATA|DIFFERITA|ELETTRONICA|ACCOMPAGNATORIA|COMMERCIALE))?|INVOICE)(?:\\s*[:#-]?\\s*(?:N(?:R|UMERO)?\\.?\\s*)?\\d[\\w/.-]*|\\s*[:#-]?\\s*)$")
    private val invoiceFull = Regex("^(?:FATTURA|INVOICE)\\s+(?:N(?:R|UMERO)?\\.?\\s*[:#-]?\\s*)?[A-Z]{0,5}\\d[\\w/.-]*(?:\\s+.*)?$")
    private val ddtShort = Regex("^D\\s*\\.?\\s*D\\s*\\.?\\s*T\\.?(?:\\s*[:#-]?\\s*(?:N(?:R|UMERO)?\\.?\\s*)?[A-Z]{0,5}\\d[\\w/.-]*)?\\s*$")
    private val ddtFull = Regex("^DOCUMENTO\\s+DI\\s+TRASPORTO(?:\\s+.*)?$")
    private val receiptHeader = Regex("^(?:SCONTRINO(?:\\s+FISCALE)?|DOCUMENTO\\s+COMMERCIALE)(?:\\s+.*)?$")
    private val fiscalReceipt = Regex("^RICEVUTA(?:\\s+FISCALE|\\s+DI\\s+PAGAMENTO)?(?:\\s*[:#-]?\\s*(?:N\\.?\\s*)?\\d[\\w/.-]*)?\\s*$")
    private val credit = Regex("^(?:NOTA\\s+DI\\s+CREDITO|CREDIT\\s+NOTE)(?:\\s+.*)?$")
    private val firTitle = Regex("^(?:(?:INTEGRAZIONE|SEGUITO)\\s+)?(?:FORMULARIO\\s+(?:DI\\s+IDENTIFICAZIONE|RIFIUTI)|FIR\\s*[:#-]?\\s*[A-Z]{5}.*)(?:\\s+.*)?$")
    private fun normalize(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").uppercase(Locale.ROOT).replace('\u00A0', ' ')
    private fun containsAll(text: String, vararg labels: String) = labels.all { it in text }

    private data class Evidence(val types: Set<String>, val reasons: List<String>, val weighing: Boolean,
                                val firNumber: String?, val creditNote: Boolean)
    private fun inspect(raw: String): Evidence {
        val normalized = normalize(raw)
        val lines = normalized.lineSequence().map { it.trim().replace(Regex("[\\t ]+"), " ") }
            .filter { it.isNotBlank() }.toList()
        val header = lines.take(24)
        val types = linkedSetOf<String>()
        val reasons = mutableListOf<String>()
        val hasCredit = header.any { credit.matches(it) }
        val invoiceTitle = header.any { invoiceHeader.matches(it) || invoiceFull.matches(it) }
        val invoiceStructure = containsAll(normalized, "IMPONIBILE", "IVA") &&
            Regex("\\b(?:TOTALE\\s+(?:FATTURA|DOCUMENTO)|TOT\\.?\\s+DOCUMENTO|IMPORTO\\s+TOTALE)\\b").containsMatchIn(normalized) &&
            ("FATTURA" in normalized || "INVOICE" in normalized)
        val invoice = !hasCredit && (invoiceTitle || invoiceStructure)
        if (invoice) { types += "FATTURA"; reasons += if (invoiceTitle) "intestazione fattura" else "struttura imponibile/IVA/totale" }
        val fir = FirOcrClassifier.detect(raw)
        val explicitFir = header.any { firTitle.matches(it) }
        val wasteStructure = "CODICE EER" in normalized &&
            listOf("PRODUTTORE", "TRASPORTATORE", "DESTINATARIO", "CARATTERISTICHE DEL RIFIUTO").count { it in normalized } >= 2
        val weighing = Regex("\\b(?:PESO\\s+NETT[O0]|PESO\\s+(?:DI\\s+)?ENTRATA|PESO\\s+(?:DI\\s+)?USCITA|TAGLIANDO\\s+(?:DI\\s+|DELLA\\s+)?PESA)\\b")
            .containsMatchIn(normalized) || (Regex("\\b(?:PESO\\s+)?LORDO\\b").containsMatchIn(normalized) &&
                Regex("\\b(?:PESO\\s+)?TARA\\b").containsMatchIn(normalized))
        val confirmedFir = explicitFir || (wasteStructure && fir != null) || (fir?.number != null && weighing && !invoice && !hasCredit)
        if (confirmedFir) { types += "FIR"; reasons += if (explicitFir || wasteStructure) "struttura formulario rifiuti" else "numero FIR e pesata" }
        val explicitDdt = header.any { ddtFull.matches(it) }
        val shortDdt = header.any { ddtShort.matches(it) }
        val transportStructure = listOf("CAUSALE TRASPORTO", "DESTINAZIONE MERCE", "ASPETTO DEI BENI", "VETTORE", "DATA TRASPORTO").count { it in normalized } >= 2
        // References to DDT in a factura do not compete with its actual header.
        if (!invoice && !hasCredit && (explicitDdt || shortDdt || (transportStructure && Regex("\\bDDT\\b").containsMatchIn(normalized)))) {
            types += "DDT"; reasons += if (explicitDdt || shortDdt) "intestazione DDT" else "struttura trasporto"
        }
        if (header.any { receiptHeader.matches(it) } && !invoice && !hasCredit) {
            types += "SCONTRINO"; reasons += "intestazione documento commerciale"
        }
        if (header.any { fiscalReceipt.matches(it) } && types.isEmpty() && !hasCredit && !weighing) {
            types += "RICEVUTA"; reasons += "intestazione ricevuta"
        }
        if (hasCredit) reasons += "intestazione nota di credito"
        return Evidence(types, reasons, weighing && !explicitFir && !wasteStructure,
            fir?.number?.takeIf { confirmedFir }, hasCredit)
    }

    fun classify(text: String): Decision = classifyPages(text.split('\u000C'))
    fun classifyPages(pages: List<String>): Decision {
        val evidence = pages.filter { it.isNotBlank() }.map(::inspect)
        val types = evidence.flatMap { it.types }.toSet()
        val reasons = evidence.flatMap { it.reasons }.distinct().take(6)
        val firNumbers = evidence.mapNotNull { it.firNumber }.distinct()
        val creditNote = evidence.any { it.creditNote }
        if (types.size > 1 || firNumbers.size > 1 || (creditNote && types.isNotEmpty()))
            return Decision("ALTRO", State.MIXED, reasons + if (firNumbers.size > 1) listOf("numeri FIR differenti") else emptyList(), creditNote = creditNote)
        if (creditNote) return Decision("ALTRO", State.UNCERTAIN, reasons, creditNote = true)
        val type = types.singleOrNull()
        val weighing = evidence.any { it.weighing }
        if (type == null) return Decision("ALTRO", State.UNCERTAIN, reasons, weighingOnly = weighing)
        val weighingOnly = type == "FIR" && evidence.filter { "FIR" in it.types }.all { it.weighing }
        return Decision(type, State.RECOGNIZED, reasons, weighingOnly = weighingOnly)
    }

    fun canPrefill(decision: Decision, requestedType: String): Boolean =
        decision.state == State.RECOGNIZED && (requestedType.isBlank() || requestedType == decision.type)

    fun needsExplicitReview(decision: Decision, requestedType: String, incomplete: Boolean): Boolean =
        incomplete || !canPrefill(decision, requestedType) || decision.weighingOnly

    fun canArchiveType(decision: Decision, chosen: String): Boolean =
        decision.state != State.MIXED || chosen == "ALTRO"
}
