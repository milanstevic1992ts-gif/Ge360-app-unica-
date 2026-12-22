package it.edilmilan.ge360.preventivi

import java.text.NumberFormat
import java.util.Locale

/** Read-only customer document rendering. Never recomputes stored amounts. */
internal object EstimateDocumentFormatter {
    fun customerSummary(r: EstimateRecord): String {
        // Never recalculate the document being shared. Display stored line and
        // header amounts; show requested adjustments separately without
        // pretending to reconstruct an inconsistent historic total.
        val t = r
        val included = r.items.filter { it.included && !it.optional }
        val grouped = included.groupBy { it.section.ifBlank { "Lavorazioni" } }
        val workText = grouped.entries.joinToString("\n\n") { (section, rows) ->
            section.uppercase(Locale.ITALY) + "\n" + rows.joinToString("\n\n") { item -> customerItem(item) }
        }.ifBlank { "Nessuna voce inserita" }
        val optionalRows = r.items.filter { it.optional }
        val optionalText = if (optionalRows.isEmpty()) "" else "\n\nOPZIONI NON COMPRESE NEL TOTALE\n" + optionalRows.joinToString("\n\n") { customerItem(it) }
        val materialsText = buildString {
            if (r.materialsIncluded.isNotBlank()) append("\n\nMATERIALI INCLUSI\n").append(r.materialsIncluded)
            if (r.materialsClient.isNotBlank()) append("\n\nMATERIALI A CARICO CLIENTE\n").append(r.materialsClient)
        }
        val exclusionsText = if (r.exclusions.isBlank()) "" else "\n\nESCLUSIONI\n${r.exclusions}"
        val descriptionText = if (r.generalDescription.isBlank()) "" else "\nOGGETTO DELLE OPERE\n${r.generalDescription}\n"
        val technicalText = technicalClosing(r)
        val notesText = if (r.finalNotes.isBlank()) "" else "\n\nNOTE FINALI\n${r.finalNotes}"
        return "EDIL MILAN STEVIC — Preventivo ${r.number}\n" +
            "Cliente: ${r.clientName.ifBlank { "—" }}\n" +
            EstimateParty.workPlace(r).let { if (it.isBlank()) "" else "Luogo dei lavori: $it\n" } +
            "Cantiere: ${listOf(r.jobsiteCode, r.jobsiteTitle).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "—" }}\n" +
            "Titolo: ${r.title.ifBlank { r.workType }}\n" +
            "Stato: ${r.status} · Validità: ${r.validityDays} giorni\n" +
            descriptionText +
            "\nCAPITOLATO DELLE LAVORAZIONI\n$workText$optionalText$materialsText$exclusionsText\n\n" +
            "RIEPILOGO ECONOMICO\nSubtotale: ${euro(t.subtotal)}\n" +
            (if (t.discountValue != 0.0) "Sconto richiesto: " +
                if (t.discountType == "percent") "${t.discountValue}%\n" else "${euro(t.discountValue)}\n" else "") +
            (if (t.surchargeValue != 0.0) "Maggiorazione richiesta: " +
                if (t.surchargeType == "percent") "${t.surchargeValue}%\n" else "${euro(t.surchargeValue)}\n" else "") +
            (if (t.rounding != 0.0) "Arrotondamento richiesto: ${euro(t.rounding)}\n" else "") +
            "Totale: ${euro(t.finalTotal)} + IVA" +
            technicalText + notesText + EstimateValueGuide.summary(r)
    }

    fun customerItem(item: EstimateItem): String {
        val pricing = if (SimpleEstimatePricing.isToDefine(item)) {
            SimpleEstimatePricing.pendingLabel(item).replace(" · ", " — ")
        } else if (item.priceMode == "body" || item.unit in listOf("corpo", "forfait")) {
            euro(item.unitPrice)
        } else {
            "${qty(item.quantity)} ${item.unit} × ${euro(item.unitPrice)} = ${euro(item.total)}"
        }
        return buildString {
            append("• ").append(item.name)
            if (item.room.isNotBlank()) append(" (").append(item.room).append(')')
            append(" — ").append(pricing)
            // Nel preventivo la descrizione e' quella lunga: se la voce non ne ha, si usa quella della lavorazione.
            val text = WorkDescriptions.forItem(item.priceListCode, item.name, item.description)
            if (text.isNotBlank()) append("\n  ").append(text.replace("\n", "\n  "))
        }
    }

    private fun technicalClosing(r: EstimateRecord): String {
        val technicalItems = r.items.flatMap(RoomLump::parts).filter {
            it.included && (
                it.priceListCode.startsWith(StandardWorkCatalog.PREFIX) ||
                    it.priceListCode.startsWith(BathroomWorkCatalog.PREFIX) ||
                    GuidedWorkCatalog.isGuidedCode(it.priceListCode)
                )
        }
        if (technicalItems.isEmpty()) return ""
        val standardRefs = StandardWorkCatalog.referencesFor(technicalItems.filter { it.priceListCode.startsWith(StandardWorkCatalog.PREFIX) })
        val bathroomRefs = BathroomWorkCatalog.referencesFor(technicalItems.filter { it.priceListCode.startsWith(BathroomWorkCatalog.PREFIX) })
        val guidedRefs = GuidedWorkCatalog.referencesFor(technicalItems.filter { GuidedWorkCatalog.isGuidedCode(it.priceListCode) })
        val refs = (standardRefs + bathroomRefs + guidedRefs).distinct()
        return buildString {
            append("\n\nCLAUSOLA TECNICA GENERALE\n").append(StandardWorkCatalog.GENERAL_CLAUSE)
            if (refs.isNotEmpty()) {
                append("\n\nRIFERIMENTI TECNICI RICHIAMATI DALLE VOCI SELEZIONATE\n")
                refs.forEach { append("• ").append(it).append('\n') }
            }
        }.trimEnd()
    }

    fun aiPrompt(r: EstimateRecord) =
        "Agisci come assistente preventivi per EDIL MILAN STEVIC. Impagina il preventivo in modo professionale e leggibile usando esclusivamente i dati seguenti. " +
            "Mantieni integralmente il significato delle descrizioni tecniche e delle esclusioni. Non inventare lavorazioni, materiali, prezzi, norme o condizioni; non cambiare quantità o totali. " +
            "Se trovi una possibile incoerenza tra una voce e il suo riferimento tecnico, segnalala invece di correggerla in autonomia.\n\n${customerSummary(r)}\n\n" +
            "Tipo documento: ${r.documentType}"

    private fun euro(v: Double) = NumberFormat.getCurrencyInstance(Locale.ITALY).format(v)
    private fun qty(v: Double) = if (v % 1.0 == 0.0) v.toInt().toString() else String.format(Locale.ITALY, "%.2f", v)
}
