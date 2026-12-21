package it.edilmilan.ge360

import java.math.RoundingMode
import java.time.LocalDate
import java.time.temporal.ChronoUnit

internal object JobsiteClosingCheck {
    enum class Target { TASKS, PHOTOS, FIR, SAL, EXTRA, EXPENSES }
    data class Row(val title: String, val detail: String, val ok: Boolean, val target: Target)
    fun rows(total: Int, open: List<String>, after: Int, waste: Boolean, fir: Int, unresolved: Int,
             balance: Long?, pending: Int?, reconcile: Int?): List<Row> {
        val missing = "Non verificabile"
        return listOf(
            Row("Fasi completate", if (total == 0) missing else
                (listOf("${total - open.size} di $total") + open).joinToString(" · "),
                total > 0 && open.isEmpty(), Target.TASKS),
            Row("Foto dopo i lavori", "$after foto", after > 0, Target.PHOTOS),
            Row("FIR", when {
                unresolved > 0 -> "$unresolved aperti"
                fir > 0 -> "$fir registrati"
                waste -> "Da registrare"
                total == 0 -> missing
                else -> "Nessuno smaltimento indicato"
            }, unresolved == 0 && (fir > 0 || !waste && total > 0), Target.FIR),
            Row(if (balance != null && balance < 0) "Credito cliente" else "Saldo da incassare",
                balance?.let(LiveRules::euro) ?: missing, balance == 0L, Target.SAL),
            Row("Extra in attesa", pending?.toString() ?: missing, pending == 0, Target.EXTRA),
            Row("Spese e DDT da quadrare", reconcile?.toString() ?: missing, reconcile == 0, Target.EXPENSES)
        )
    }
}

internal class JobsiteFinalReport(val money: JobsiteMoneyBoard, val start: LocalDate?, val end: LocalDate?,
                                  plannedStart: LocalDate?, plannedEnd: LocalDate?) {
    companion object {
        fun date(value: String) = LiveRules.date(value) ?: runCatching {
            LocalDate.parse(value.trim(), java.time.format.DateTimeFormatter.ofPattern("d/M/uuuu")
                .withResolverStyle(java.time.format.ResolverStyle.STRICT))
        }.getOrNull()
    }
    private fun days(a: LocalDate?, b: LocalDate?) =
        if (a == null || b == null || b < a) null else ChronoUnit.DAYS.between(a, b) + 1
    val actual = days(start, end)
    val planned = days(plannedStart, plannedEnd)
    val percent = money.total?.takeIf { it > 0 }?.let { total ->
        money.margin?.toBigDecimal()?.movePointRight(2)?.divide(total.toBigDecimal(), 1, RoundingMode.HALF_UP)
    }
}

internal object ClientDossierPlan {
    enum class Folder(val path: String, val photo: Boolean = false) {
        QUOTE("01 Preventivo"), EXTRA("02 Extra"), PAID("03 Pagamenti"), DOC("04 Documenti FIR DDT"),
        BEFORE("05 Foto prima", true), DURING("06 Foto durante", true), AFTER("07 Foto dopo", true)
    }
    data class FileRef(val folder: Folder, val uri: String, val label: String)
    data class Plan(val lines: List<String>, val files: List<FileRef>)
    // Nel pacchetto esterno non entrano mai allegati contabili o nomi file originali.
    fun select(internalCopy: Boolean, publicLines: List<String>, privateLines: List<String>, files: List<FileRef>) =
        Plan(if (internalCopy) publicLines + privateLines else publicLines,
            files.filter { it.uri.isNotBlank() && (internalCopy || it.folder.photo) }
                .distinctBy { it.uri }.map { if (internalCopy) it else it.copy(label = "Foto") })
    fun safe(name: String) = name.replace(Regex("[^\\p{L}\\p{N} _-]"), "_").trim().take(90).ifEmpty { "Documento" }
}
