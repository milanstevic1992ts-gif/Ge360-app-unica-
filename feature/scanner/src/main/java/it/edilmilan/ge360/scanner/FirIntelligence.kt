package it.edilmilan.ge360.scanner

import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale

/** Suggestions only. Strictly labeled values; blank and contradictory values never become facts. */
internal object FirIntelligence {
    data class Proposal(val fields: FirRecord, val producer: String?, val warnings: List<String>,
                        val computedNet: Double?, val fullForm: Boolean)

    fun identity(value: String): String = value.uppercase(Locale.ROOT).filter { it in 'A'..'Z' || it in '0'..'9' }
    fun sameNumber(a: String, b: String): Boolean = identity(a).isNotBlank() && identity(a) == identity(b)
    fun validEer(value: String): Boolean = value.isBlank() ||
        Regex("^\\d{2}\\s*\\d{2}\\s*\\d{2}\\s*\\*?$").matches(value.trim())

    // Decimal comma, decimal dot or unambiguous grouped Italian values. A single dot followed
    // by three digits (e.g. 1.700) is ambiguous: leave it for the user rather than guessing kg.
    fun decimal(raw: String): Double? {
        val s = raw.trim().replace('\u00A0', ' ')
        val canonical = when {
            Regex("^\\d+(?:,\\d{1,3})?$").matches(s) -> s.replace(',', '.')
            Regex("^\\d+\\.\\d{1,2}$").matches(s) -> s
            Regex("^\\d{1,3}(?:[. ]\\d{3})+,\\d{1,3}$").matches(s) ->
                s.replace(".", "").replace(" ", "").replace(',', '.')
            Regex("^\\d{1,3}(?: \\d{3})+$").matches(s) -> s.replace(" ", "")
            else -> return null
        }
        return canonical.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
    }
    fun net(gross: Double?, tare: Double?): Double? {
        if (gross == null || tare == null || !gross.isFinite() || !tare.isFinite() ||
            gross < tare || tare < 0 || gross < 0) return null
        return BigDecimal.valueOf(gross).subtract(BigDecimal.valueOf(tare)).toDouble()
    }
    fun weightProblem(entry: Double?, totalEntry: Double?, exit: Double?, printed: Double?): String? {
        val weights = listOfNotNull(entry, totalEntry, exit, printed)
        if (weights.any { !it.isFinite() || it < 0 }) return "Pesi non validi"
        if (entry != null && totalEntry != null && entry != totalEntry) return "Peso entrata e totale entrata discordanti"
        val gross = totalEntry ?: entry
        if (gross != null && exit != null && gross < exit) return "Peso lordo inferiore alla tara"
        val derived = net(gross, exit)
        if (printed != null && derived != null && BigDecimal.valueOf(printed).compareTo(BigDecimal.valueOf(derived)) != 0)
            return "Peso netto dichiarato diverso da lordo meno tara"
        return null
    }

    fun extract(text: String): Proposal {
        val warnings = mutableListOf<String>()
        val lines = text.replace('\u00A0', ' ').lineSequence().map { it.trim() }.filter { it.isNotBlank() }.toList()
        val full = lines.any { Regex("(?i)^(?:FORMULARIO\\s+(?:DI\\s+IDENTIFICAZIONE|RIFIUTI)|CARATTERISTICHE DEL RIFIUTO).*").matches(it) }
        fun <T> unique(label: String, values: List<T>): T? {
            val distinct = values.distinct()
            if (distinct.size > 1) warnings += "$label: valori discordanti"
            return distinct.singleOrNull()
        }
        fun labeled(label: String, allowSpace: Boolean = false): List<String> {
            val separator = if (allowSpace) "(?:\\s*[:=]\\s*|\\s+)" else "\\s*[:=]\\s*"
            val rx = Regex("(?i)^(?:$label)$separator(\\S.{0,159})$")
            return lines.mapNotNull { rx.matchEntire(it)?.groupValues?.get(1)?.trim() }
        }
        fun field(label: String, pattern: String): String = unique(label, labeled(pattern)).orEmpty()
        fun weight(label: String, pattern: String): Double? {
            val rx = Regex("(?i)^(?:$pattern)\\s*[:=]?\\s*(\\d[\\d., ]*)\\s*(KG|K6|K9|T)\\s*$")
            val matches = lines.mapNotNull { rx.matchEntire(it) }
            val values = matches.mapNotNull {
                val n = decimal(it.groupValues[1])
                n?.let { v -> if (it.groupValues[2].equals("T", true)) BigDecimal.valueOf(v).movePointRight(3).toDouble() else v }
                    ?.takeIf(Double::isFinite)
            }
            if (matches.size != values.size) warnings += "$label: formato numerico ambiguo"
            return if (matches.size == values.size) unique(label, values) else null
        }
        fun date(label: String): String = unique(label, labeled(label, true).mapNotNull { raw ->
            val m = Regex("^(\\d{1,2})[/.-](\\d{1,2})[/.-](\\d{4})$").matchEntire(raw)
            val parsed = runCatching {
                if (m == null) LocalDate.parse(raw)
                else LocalDate.of(m.groupValues[3].toInt(), m.groupValues[2].toInt(), m.groupValues[1].toInt())
            }.getOrNull()
            if (parsed == null) warnings += "$label: data non valida"
            parsed?.toString()
        }).orEmpty()
        fun time(label: String): String = unique(label, labeled(label, true).mapNotNull { raw ->
            val parsed = runCatching { LocalTime.parse(raw) }.getOrNull()
            if (parsed == null) warnings += "$label: ora non valida"
            parsed?.toString()
        }).orEmpty()
        val eerRaw = labeled("CODICE\\s+EER|EER|CODICE\\s+CER|CER", true)
        val eers = eerRaw.mapNotNull {
            if (!validEer(it)) { warnings += "EER: formato non valido"; null }
            else it.filter(Char::isDigit).chunked(2).joinToString(" ") + if (it.endsWith("*")) "*" else ""
        }
        val eer = if (eerRaw.size == eers.size) unique("EER", eers).orEmpty() else ""
        val plateRaw = labeled("TARGA(?:\\s+(?:MEZZO|AUTOMEZZO|VEICOLO))?", true)
        val plates = plateRaw.map { identity(it) }.filter { Regex("^[A-Z]{2}\\d{3}[A-Z]{2}$").matches(it) }
        if (plateRaw.size != plates.size) warnings += "Targa: formato da verificare"
        val plate = if (plateRaw.size == plates.size) unique("Targa", plates).orEmpty() else ""
        val gross = weight("Peso entrata", "PESO\\s+(?:DI\\s+)?ENTRATA|PESO\\s+LORDO|LORDO")
        val total = weight("Totale entrata", "PESO\\s+TOT(?:ALE)?\\.?\\s+ENTRATA")
        val tare = weight("Peso uscita", "PESO\\s+(?:DI\\s+)?USCITA|PESO\\s+TARA|TARA")
        val printed = weight("Peso netto", "PESO\\s+NETT[O0]|NETTO")
        val problem = weightProblem(gross, total, tare, printed)
        if (problem != null) warnings += problem
        val qty = weight("Quantità dichiarata", "QUANTIT[AÀ]\\s+DICHIARATA|QUANTIT[AÀ]\\s+RIFIUTO")
        val accepted = weight("Quantità accettata", "QUANTIT[AÀ]\\s+ACCETTATA|PESO\\s+ACCETTATO")
        val fields = FirRecord(
            firNumber = FirOcrClassifier.extractNumber(text).orEmpty(),
            issueDate = date("DATA EMISSIONE"),
            eerCode = eer, wasteDescription = field("Rifiuto", "DESCRIZIONE(?:\\s+(?:DEL\\s+)?RIFIUTO)?"),
            rentriId = field("ID RENTRI", "ID\\s+RENTRI|ID\\s+XFIR"),
            transporter = field("Trasportatore", "TRASPORTATORE(?:\\s+DENOMINAZIONE)?"),
            vehiclePlate = plate, destinationPlant = field("Destinatario", "DESTINATARIO|IMPIANTO(?:\\s+DESTINATARIO)?"),
            quantity = qty, unit = "kg", acceptedQuantity = accepted,
            entryDate = date("DATA ENTRATA"), entryTime = time("ORA ENTRATA"),
            exitDate = date("DATA USCITA"), exitTime = time("ORA USCITA"),
            entryWeightKg = gross, totalEntryWeightKg = total, exitWeightKg = tare, netWeightKg = printed
        )
        return Proposal(fields, field("Produttore", "PRODUTTORE(?:\\s+DENOMINAZIONE)?").takeIf { it.isNotBlank() },
            warnings.distinct(), if (problem == null && printed == null) net(total ?: gross, tare) else null, full)
    }

    /** Keep populated fields and identity/status of existing record. Conflicts are visible, never auto-replaced. */
    fun suggest(existing: FirRecord, proposal: Proposal): Pair<FirRecord, List<String>> {
        val out = existing.copy()
        val p = proposal.fields
        val conflicts = proposal.warnings.toMutableList()
        fun text(label: String, old: String, new: String, set: (String) -> Unit) {
            if (new.isBlank()) return
            if (old.isBlank()) set(new) else if (!old.equals(new, true)) conflicts += "$label: archivio $old · OCR $new"
        }
        fun num(label: String, old: Double?, new: Double?, set: (Double) -> Unit) {
            if (new == null) return
            if (old == null) set(new) else if (old != new) conflicts += "$label: archivio $old · OCR $new"
        }
        text("Data FIR", out.issueDate, p.issueDate) { out.issueDate = it }
        text("EER", out.eerCode, p.eerCode) { out.eerCode = it }
        text("Descrizione", out.wasteDescription, p.wasteDescription) { out.wasteDescription = it }
        text("ID RENTRI", out.rentriId, p.rentriId) { out.rentriId = it }
        text("Trasportatore", out.transporter, p.transporter) { out.transporter = it }
        text("Targa", out.vehiclePlate, p.vehiclePlate) { out.vehiclePlate = it }
        text("Destinatario", out.destinationPlant, p.destinationPlant) { out.destinationPlant = it }
        if (out.unit == "kg") {
            num("Quantità dichiarata", out.quantity, p.quantity) { out.quantity = it }
            num("Quantità accettata", out.acceptedQuantity, p.acceptedQuantity) { out.acceptedQuantity = it }
        } else if (p.quantity != null || p.acceptedQuantity != null) conflicts += "Quantità OCR in kg: unità archivio diversa, verifica manualmente"
        text("Data entrata", out.entryDate, p.entryDate) { out.entryDate = it }
        text("Ora entrata", out.entryTime, p.entryTime) { out.entryTime = it }
        text("Data uscita", out.exitDate, p.exitDate) { out.exitDate = it }
        text("Ora uscita", out.exitTime, p.exitTime) { out.exitTime = it }
        num("Peso entrata", out.entryWeightKg, p.entryWeightKg) { out.entryWeightKg = it }
        num("Totale entrata", out.totalEntryWeightKg, p.totalEntryWeightKg) { out.totalEntryWeightKg = it }
        num("Peso uscita", out.exitWeightKg, p.exitWeightKg) { out.exitWeightKg = it }
        num("Netto dichiarato", out.netWeightKg, p.netWeightKg) { out.netWeightKg = it }
        return out to conflicts.distinct()
    }

    data class Totals(val kg: BigDecimal, val counted: Int, val excluded: Int)
    /** Count only unique, closed FIR with explicit, coherent net. Never sum declared or estimated quantities. */
    fun totals(rows: List<FirRecord>): Totals {
        val groups = rows.groupBy { identity(it.firNumber) }
        var kg = BigDecimal.ZERO
        var count = 0
        groups.forEach { (key, group) ->
            val r = group.singleOrNull()
            if (key.isNotBlank() && r != null && r.status == FirStore.STATUS_CLOSED && r.netWeightKg != null &&
                weightProblem(r.entryWeightKg, r.totalEntryWeightKg, r.exitWeightKg, r.netWeightKg) == null) {
                kg = kg.add(BigDecimal.valueOf(r.netWeightKg!!)); count++
            }
        }
        return Totals(kg, count, rows.size - count)
    }
}
