package it.edilmilan.ge360.preventivi

/**
 * Quali lavori hanno senso su quali superfici. Sui muri niente massetto, sul
 * soffitto niente piastrelle; i lavori di servizio (allestimento, smaltimenti,
 * pulizia...) non dipendono dalle superfici e si fanno a corpo.
 *
 * Regole pure, con test ([SurfaceWorkRulesTest]).
 */
object SurfaceWorkRules {
    enum class Kind(val heading: String) {
        FLOOR("Per il pavimento"),
        WALLS("Per le pareti"),
        CEILING("Per il soffitto"),
        SKIRTING("Per il battiscopa"),
        SERVICE("Servizi a corpo")
    }

    private val F = Kind.FLOOR
    private val W = Kind.WALLS
    private val C = Kind.CEILING
    private val S = Kind.SKIRTING
    private val SV = Kind.SERVICE

    /** Per numero di voce del capitolato (CAP-01…CAP-42). */
    private val byNumber: Map<Int, Set<Kind>> = mapOf(
        1 to setOf(SV), 2 to setOf(F, W, C), 3 to setOf(SV), 4 to setOf(W), 5 to setOf(F, W),
        6 to setOf(F), 7 to setOf(W, C), 8 to setOf(W, C), 9 to setOf(W, C), 10 to setOf(W, C),
        11 to setOf(W, C), 12 to setOf(F), 13 to setOf(F), 14 to setOf(F, W), 15 to setOf(F, W),
        16 to setOf(F, W), 17 to setOf(F, W), 18 to setOf(S), 19 to setOf(F, W), 20 to setOf(F, W),
        21 to setOf(F, W), 22 to setOf(F), 23 to setOf(F), 24 to setOf(W), 25 to setOf(W),
        26 to setOf(W), 27 to setOf(W), 28 to setOf(W), 29 to setOf(W), 30 to setOf(W),
        31 to setOf(W), 32 to setOf(F, W), 33 to setOf(F), 34 to setOf(C), 35 to setOf(F, W),
        36 to setOf(F), 37 to setOf(W, C), 38 to setOf(SV), 39 to setOf(SV), 40 to setOf(SV),
        41 to setOf(F, W, C), 42 to setOf(SV)
    )

    /** Voci del listino, per codice o per parole del nome. */
    private val byListCode: Map<String, Set<Kind>> = mapOf(
        "PAV-AUT-001" to setOf(F), "PAV-SPC-001" to setOf(F), "PAV-PIA-001" to setOf(F, W),
        "BAT-001" to setOf(S), "RAS-RETE-001" to setOf(W, C), "PIT-BIA-001" to setOf(W, C),
        "PIT-LAV-001" to setOf(W, C), "CAR-CON-001" to setOf(C), "CAR-MUR-001" to setOf(W),
        "IMP-NAN-001" to setOf(F, W)
    )

    fun kindOf(surface: String): Kind? = when (surface) {
        SurveyEstimateContract.SURFACE_FLOOR -> F
        SurveyEstimateContract.SURFACE_CEILING -> C
        SurveyEstimateContract.SURFACE_WALLS, SurveyEstimateContract.SURFACE_SINGLE_WALL -> W
        SurveyEstimateContract.SURFACE_SKIRTING -> S
        else -> null
    }

    /** Superfici ammesse per un lavoro; null = non lo sappiamo, va bene ovunque. */
    fun allowed(code: String, title: String = ""): Set<Kind>? {
        Regex("^CAP-(\\d{2})$").find(code)?.let { m -> byNumber[m.groupValues[1].toInt()]?.let { return it } }
        byListCode[code]?.let { return it }
        val t = title.lowercase()
        return when {
            "massett" in t || "autolivell" in t || "sottofond" in t -> setOf(F)
            "battiscop" in t -> setOf(S)
            "controsoff" in t -> setOf(C)
            "piastrell" in t || "rivestiment" in t || "mosaic" in t -> setOf(F, W)
            "pittur" in t || "tinteggi" in t || "rasatur" in t -> setOf(W, C)
            "allestiment" in t || "smaltiment" in t || "pulizia" in t || "trasport" in t -> setOf(SV)
            else -> null
        }
    }

    fun isService(code: String, title: String = ""): Boolean = allowed(code, title) == setOf(SV)

    /** Il lavoro si puo' fare su almeno una delle superfici scelte (i servizi sempre). */
    fun fits(code: String, title: String, selected: Set<Kind>): Boolean {
        val a = allowed(code, title) ?: return true
        return SV in a || a.any { it in selected }
    }

    /** Le superfici scelte su cui il lavoro si applica davvero. */
    fun <T> refsFor(code: String, title: String, refs: List<T>, surfaceOf: (T) -> String): List<T> {
        val a = allowed(code, title) ?: return refs
        if (SV in a) return refs
        return refs.filter { kindOf(surfaceOf(it)) in a }
    }

    /**
     * Gruppo in cui mostrare il lavoro quando la scelta e' mista: la prima
     * superficie scelta (nell'ordine pavimento, pareti, soffitto, battiscopa)
     * su cui si fa; i servizi in fondo.
     */
    fun groupFor(code: String, title: String, selected: Set<Kind>): Kind {
        val a = allowed(code, title) ?: return selected.minOrNull() ?: F
        if (SV in a) return SV
        return Kind.values().first { it in a && it in selected }
    }
}
