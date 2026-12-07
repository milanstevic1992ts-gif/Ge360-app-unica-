package it.edilmilan.ge360.planimetrie

/** Read-only display; V2 remains the authority for measured bindings. */
internal object SmartSurveyMetrics {
    private val decimal = Regex("""(?:\d+(?:[.,]\d+)?|[.,]\d+)""")
    fun number(text: String): Double? {
        val value = text.trim()
        if (value.isEmpty()) return 0.0
        if (!decimal.matches(value)) return null
        return value.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
    }

    fun validate(room: FloorPlanRoom) {
        require(room.mode in FloorPlanRoomModes.ALL)
        require(listOf(room.length, room.width, room.height, room.cutWidth, room.cutHeight,
            room.manualFloor, room.manualCeiling, room.manualWalls, room.manualPerimeter)
            .all { it.isFinite() && it >= 0.0 }) { "Misure non valide" }
        when (room.mode) {
            FloorPlanRoomModes.RECTANGULAR, FloorPlanRoomModes.L_SHAPE -> {
                require(room.length > 0 && room.width > 0) { "Inserisci lunghezza e larghezza" }
                if (room.mode == FloorPlanRoomModes.L_SHAPE) require(
                    room.cutWidth > 0 && room.cutHeight > 0 &&
                        room.cutWidth < room.length && room.cutHeight < room.width
                ) { "Il rientro deve essere minore dell'ingombro" }
            }
            FloorPlanRoomModes.MANUAL -> require(room.manualFloor > 0 || (room.length > 0 && room.width > 0)) {
                "Inserisci pavimento oppure lunghezza × larghezza"
            }
        }
        require(listOf(room.floorArea(), room.ceilingArea(), room.wallArea(), room.perimeter()).all { it.isFinite() }) {
            "Superfici fuori intervallo"
        }
    }

    private fun quantity(room: FloorPlanRoom, walls: List<FloorPlanWall>, surface: String): Double? =
        runCatching { PlanGeometryQuantitiesV2.measure(room, walls, surface).quantityM2 }
            .getOrNull()?.takeIf { it.isFinite() && it > 0.0 }

    private fun display(n: Double?) = n?.let { "${fmt(it)} m²" } ?: "da rilevare"

    fun room(room: FloorPlanRoom, walls: List<FloorPlanWall>): String = listOf(
        "Pav. " + display(quantity(room, walls, PlanWorkBindingV1.FLOOR)),
        "Soff. " + display(quantity(room, walls, PlanWorkBindingV1.CEILING)),
        "Pareti lorde " + display(quantity(room, walls, PlanWorkBindingV1.WALLS))
    ).joinToString(" · ")

    /** Never present partial sums as whole-project quantities. */
    fun summary(rooms: List<FloorPlanRoom>, profiles: Map<String, List<FloorPlanWall>>): String {
        if (rooms.isEmpty()) return "Nessun ambiente"
        fun total(surface: String): String {
            val measured = rooms.map { quantity(it, profiles[it.ge360Id].orEmpty(), surface) }
            if (measured.any { it == null }) return "da completare (${measured.count { it != null }}/${rooms.size})"
            return display(measured.filterNotNull().sum().takeIf { it.isFinite() })
        }
        return "${rooms.size} ambienti\nPavimento: ${total(PlanWorkBindingV1.FLOOR)}\n" +
            "Soffitto: ${total(PlanWorkBindingV1.CEILING)}\nPareti lorde: ${total(PlanWorkBindingV1.WALLS)}"
    }
}
