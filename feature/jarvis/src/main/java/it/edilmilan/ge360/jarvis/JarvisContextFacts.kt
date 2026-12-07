package it.edilmilan.ge360.jarvis

import it.edilmilan.ge360.core.common.JarvisContextLink.Kind
import java.math.BigDecimal

/** Deliberately bounded projection: no UUID, client, address, notes, documents or credentials. */
internal data class JarvisContextFacts(
    val kind: Kind,
    val status: String? = null,
    val count: Int? = null,
    val included: Int? = null,
    val protected: Boolean? = null,
    val total: Double? = null,
    val progress: Int? = null,
    val income: Double? = null,
    val expense: Double? = null,
    val floor: Double? = null,
    val ceiling: Double? = null,
    val walls: Double? = null
) {
    private fun decimal(value: Double?): String = value?.takeIf { it.isFinite() }
        ?.let { BigDecimal.valueOf(it).toPlainString() } ?: "non disponibile"

    fun text(): String = buildString {
        appendLine("Modulo: ${kind.label}")
        when (kind) {
            Kind.JOBSITE -> {
                appendLine("Stato: ${status?.takeIf { it in JOB_STATES } ?: "non disponibile"}")
                appendLine("Avanzamento registrato (%): ${progress?.takeIf { it in 0..100 } ?: "non disponibile"}")
                appendLine("Entrate registrate (EUR): ${decimal(income)}")
                appendLine("Uscite registrate (EUR): ${decimal(expense)}")
            }
            Kind.ESTIMATE -> {
                appendLine("Stato: ${status?.takeIf { it in ESTIMATE_STATES } ?: "non disponibile"}")
                appendLine("Lavorazioni salvate: ${count ?: "non disponibile"}")
                appendLine("Voci incluse: ${included ?: "non disponibile"}")
                appendLine("Documento protetto: ${protected?.let { if (it) "sì" else "no" } ?: "non disponibile"}")
                appendLine("Totale salvato (EUR): ${decimal(total)}")
            }
            Kind.SURVEY -> {
                appendLine("Ambienti salvati: ${count ?: "non disponibile"}")
                appendLine("Pavimento (m²): ${decimal(floor)}")
                appendLine("Soffitto (m²): ${decimal(ceiling)}")
                appendLine("Pareti lorde (m²): ${decimal(walls)}")
            }
        }
        append("Lettura locale non atomica; nessuna modifica autorizzata.")
    }

    companion object {
        private val JOB_STATES = setOf("Sopralluogo","Preventivo","Programmato","In corso","Sospeso","Completato","Archiviato")
        private val ESTIMATE_STATES = setOf("Bozza","Da controllare","Pronto","Inviato","Accettato","Rifiutato","Scaduto","Lavoro iniziato","Completato")
    }
}

internal object JarvisContextRequest {
    /** Explicit opt-in; callers preview these exact facts before sending. */
    fun compose(question: String, facts: JarvisContextFacts?, share: Boolean): String {
        if (!share) return question
        require(facts != null) { "Contesto non disponibile: aggiorna la lettura" }
        return "Contesto GE360 fornito dall'operatore per sola analisi:\n" +
            facts.text() + "\n\nDomanda dell'operatore:\n" + question
    }
    fun canExecute(contextRequested: Boolean, dryRun: Boolean): Boolean = !contextRequested || dryRun
}
