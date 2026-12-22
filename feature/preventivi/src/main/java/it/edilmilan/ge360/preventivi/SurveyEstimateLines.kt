package it.edilmilan.ge360.preventivi

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Contratto tra il rilievo (modulo planimetrie) e il preventivo semplice.
 *
 * Il rilievo dipende dal preventivo, quindi il preventivo non lo importa: apre la
 * schermata del rilievo con un Intent esplicito e riceve un JSON di righe. Ogni
 * riga diventa una voce normale del preventivo. La pianta scelta è salvata anche senza voci misurate.
 */
object SurveyEstimateContract {
    const val PICKER_CLASS = "it.edilmilan.ge360.planimetrie.SurveySurfacePickerActivity"
    const val EXTRA_LINES = "ge360_survey_lines"
    const val PICK_PLAN = "ge360.pick_plan"
    const val PLAN_ID = "ge360.selected_plan"
    const val PLAN_TITLE = "ge360.selected_title"
    const val PLAN_SITE = "ge360.plan_site"
    const val SOURCE_MARKER = "RILIEVO_SUPERFICI_V1:"
    const val UNIT_AREA = "m²"
    const val UNIT_LENGTH = "ml"
    const val UNIT_LUMP = "corpo"
    const val CATEGORY = "Dal rilievo"

    const val SURFACE_FLOOR = "PAVIMENTO"
    const val SURFACE_CEILING = "SOFFITTO"
    const val SURFACE_WALLS = "PARETI"
    const val SURFACE_SINGLE_WALL = "PARETE_SINGOLA_LORDA"
    const val SURFACE_SKIRTING = "BATTISCOPA"
    val SURFACES = setOf(SURFACE_FLOOR, SURFACE_CEILING, SURFACE_WALLS, SURFACE_SINGLE_WALL, SURFACE_SKIRTING)

    fun surfaceLabel(surface: String): String = when (surface) {
        SURFACE_FLOOR -> "Pavimento"
        SURFACE_CEILING -> "Soffitto"
        SURFACE_WALLS -> "Pareti"
        SURFACE_SINGLE_WALL -> "Parete"
        SURFACE_SKIRTING -> "Battiscopa"
        else -> surface
    }

    /** Unita' di misura di una superficie: il battiscopa si misura in metri lineari. */
    fun unitOf(surface: String): String = if (surface == SURFACE_SKIRTING) UNIT_LENGTH else UNIT_AREA

    fun round2(value: Double): Double = Math.round(value * 100.0) / 100.0
}

/** Una superficie misurata sul rilievo, con il punto del rilievo da cui arriva. */
data class SurveySurfaceRef(
    val planId: String,
    val roomId: String,
    val roomLabel: String,
    val surface: String,
    val wallId: String = "",
    val wallLabel: String = "",
    val quantity: Double,
    val unit: String,
    val fingerprint: String = "",
    val heightM: Double = 0.0
) {
    fun valid(): Boolean = planId.isNotBlank() && roomId.isNotBlank() &&
        surface in SurveyEstimateContract.SURFACES &&
        unit == SurveyEstimateContract.unitOf(surface) &&
        quantity.isFinite() && quantity > 0.0

    fun toJson(): JSONObject = JSONObject()
        .put("plan", planId)
        .put("room", roomId)
        .put("roomLabel", roomLabel)
        .put("surface", surface)
        .put("wall", wallId)
        .put("wallLabel", wallLabel)
        .put("quantity", quantity)
        .put("unit", unit)
        .put("fingerprint", fingerprint)
        .put("height", heightM)

    companion object {
        fun fromJson(o: JSONObject) = SurveySurfaceRef(
            planId = o.getString("plan"),
            roomId = o.getString("room"),
            roomLabel = o.optString("roomLabel"),
            surface = o.getString("surface"),
            wallId = o.optString("wall"),
            wallLabel = o.optString("wallLabel"),
            quantity = o.getDouble("quantity"),
            unit = o.getString("unit"),
            fingerprint = o.optString("fingerprint"),
            heightM = o.optDouble("height", 0.0)
        )
    }
}

/**
 * Una riga del preventivo nata dal rilievo: un lavoro, una modalita' di prezzo e le
 * superfici che copre. La quantita' e' la somma delle superfici, cosi' le m² le
 * calcola il sistema e non le digita nessuno.
 */
data class SurveyEstimateLine(
    val id: String,
    val workCode: String,
    val workName: String,
    val mode: SimplePriceMode,
    val unit: String,
    val price: Double,
    val surfaces: List<SurveySurfaceRef>,
    /** Prezzo unico: tutti i lavori scelti su queste superfici, in una voce a corpo ([RoomLump]). */
    val lump: RoomLump.Spec? = null
) {
    val quantity: Double
        get() = if (mode == SimplePriceMode.LUMP_SUM) 1.0
        else SurveyEstimateContract.round2(surfaces.sumOf { it.quantity })

    fun valid(): Boolean = runCatching {
        require(id.isNotBlank() && workName.isNotBlank() && surfaces.isNotEmpty())
        require(surfaces.all { it.valid() })
        if (mode == SimplePriceMode.LUMP_SUM) {
            require(unit == SurveyEstimateContract.UNIT_LUMP)
        } else {
            require(unit == SurveyEstimateContract.UNIT_AREA || unit == SurveyEstimateContract.UNIT_LENGTH)
            require(surfaces.all { it.unit == unit })
        }
        if (lump != null) {
            // Il prezzo unico si puo' mettere dopo: la voce resta da completare.
            require(mode == SimplePriceMode.LUMP_SUM && RoomLump.normalized(lump).works.isNotEmpty())
            require(price.isFinite() && price >= 0.0 && price <= SimpleEstimatePricing.MAX_VALUE)
        } else require(SimpleEstimatePricing.problem(mode, quantity, price) == null)
        true
    }.getOrDefault(false)

    /** La voce del preventivo. Passa dalle stesse regole del flusso semplice. */
    fun toEstimateItem(): EstimateItem {
        require(valid()) { "Riga dal rilievo non valida" }
        val rooms = surfaces.map { it.roomLabel.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(", ")
        lump?.let { return RoomLump.item(it, rooms, price, EstimateItem(ge360Id = id, internalNote = sourceNote())) }
        val item = EstimateItem(
            ge360Id = id,
            category = SurveyEstimateContract.CATEGORY,
            name = workName.trim(),
            description = WorkDescriptions.long(workCode, workName),
            room = rooms,
            internalNote = sourceNote()
        )
        SimpleEstimatePricing.apply(item, mode, quantity, unit, price)
        return item
    }

    private fun sourceNote(): String = SurveyEstimateContract.SOURCE_MARKER + JSONObject()
        .put("line", id)
        .put("work", workCode)
        .put("surfaces", JSONArray(surfaces.map { it.toJson() }))
        .toString()

    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("workCode", workCode)
        .put("workName", workName)
        .put("mode", mode.name)
        .put("unit", unit)
        .put("price", price)
        .put("surfaces", JSONArray(surfaces.map { it.toJson() }))
        .apply { lump?.let { put("lump", RoomLump.toJson(it)) } }

    companion object {
        fun fromJson(o: JSONObject): SurveyEstimateLine {
            val array = o.getJSONArray("surfaces")
            return SurveyEstimateLine(
                id = o.getString("id"),
                workCode = o.optString("workCode"),
                workName = o.getString("workName"),
                mode = SimplePriceMode.valueOf(o.getString("mode")),
                unit = o.getString("unit"),
                price = o.optDouble("price", 0.0),
                surfaces = (0 until array.length()).map { SurveySurfaceRef.fromJson(array.getJSONObject(it)) },
                lump = o.optJSONObject("lump")?.let(RoomLump::fromJson)
            )
        }

        fun listToJson(lines: List<SurveyEstimateLine>): String = JSONArray(lines.map { it.toJson() }).toString()

        /** Righe non leggibili o non valide vengono scartate, senza bloccare le altre. */
        fun listFromJson(json: String): List<SurveyEstimateLine> = runCatching {
            val array = JSONArray(json)
            (0 until array.length()).mapNotNull { index ->
                runCatching { fromJson(array.getJSONObject(index)) }.getOrNull()
            }
        }.getOrDefault(emptyList())
    }
}

/**
 * Regola di raggruppamento: una scelta di lavoro sulle superfici selezionate
 * diventa una riga per unita' di misura (m² e ml non si sommano), oppure una sola
 * riga a corpo che copre tutte le superfici.
 */
object SurveyLineBuilder {
    /** Prezzo unico: una riga sola per tutti i lavori e tutte le superfici scelte. */
    fun buildLump(surfaces: List<SurveySurfaceRef>, spec: RoomLump.Spec, price: Double?,
                  newId: () -> String = { UUID.randomUUID().toString() }): SurveyEstimateLine {
        require(surfaces.isNotEmpty()) { "Scegli almeno una superficie" }
        return SurveyEstimateLine(newId(), RoomLump.CODE, RoomLump.TITLE, SimplePriceMode.LUMP_SUM,
            SurveyEstimateContract.UNIT_LUMP, price ?: 0.0, surfaces, RoomLump.normalized(spec))
    }

    fun build(
        surfaces: List<SurveySurfaceRef>,
        workCode: String,
        workName: String,
        mode: SimplePriceMode,
        price: Double?,
        newId: () -> String = { UUID.randomUUID().toString() }
    ): List<SurveyEstimateLine> {
        require(surfaces.isNotEmpty()) { "Scegli almeno una superficie" }
        require(workName.isNotBlank()) { "Scegli il lavoro" }
        val cleanName = workName.trim()
        return when (mode) {
            SimplePriceMode.LUMP_SUM -> listOf(
                SurveyEstimateLine(newId(), workCode, cleanName, mode,
                    SurveyEstimateContract.UNIT_LUMP, price ?: 0.0, surfaces)
            )
            SimplePriceMode.MEASURED, SimplePriceMode.MEASURED_TO_DEFINE ->
                surfaces.groupBy { it.unit }.map { (unit, group) ->
                    SurveyEstimateLine(newId(), workCode, cleanName, mode, unit,
                        if (mode == SimplePriceMode.MEASURED) price ?: 0.0 else 0.0, group)
                }
        }
    }
}

/**
 * Il collegamento esplicito si aggiunge alle voci: ogni voce dal rilievo
 * porta il piano da cui arriva. Un preventivo
 * può quindi conservare più piante anche cambiando quella principale.
 */
object SurveyEstimateLinks {
    /** Le superfici misurate da cui nasce la voce; vuoto se non viene dal rilievo. */
    fun surfacesOfItem(item: EstimateItem): List<SurveySurfaceRef> = runCatching {
        // Prezzo in sospeso e scelte di un ambiente a corpo stanno su righe loro.
        val note = item.internalNote.lineSequence().firstOrNull { it.startsWith(SurveyEstimateContract.SOURCE_MARKER) }
            ?: return@runCatching emptyList<SurveySurfaceRef>()
        val array = JSONObject(note.removePrefix(SurveyEstimateContract.SOURCE_MARKER)).getJSONArray("surfaces")
        (0 until array.length()).map { SurveySurfaceRef.fromJson(array.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    fun planIdsOfItem(item: EstimateItem): Set<String> =
        surfacesOfItem(item).map { it.planId }.filter { it.isNotBlank() }.toSet()

    fun planIdsOf(estimate: EstimateRecord): Set<String> =
        buildSet {
            if (estimate.surveyId.isNotBlank()) add(estimate.surveyId)
            estimate.items.forEach { addAll(planIdsOfItem(it)) }
        }
}
