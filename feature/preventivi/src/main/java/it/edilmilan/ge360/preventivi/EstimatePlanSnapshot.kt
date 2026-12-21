package it.edilmilan.ge360.preventivi

import android.content.Context

/**
 * Pianta 2D del rilievo collegato al preventivo, già pronta per la stampa.
 *
 * Il modulo Preventivi non dipende da Planimetrie (è Planimetrie a dipendere da
 * Preventivi), quindi la pianta arriva tramite [EstimatePlanBridge.reader],
 * registrato all'avvio dall'applicazione. Misure in metri, coordinate del canvas
 * del rilievo (drawX/drawY).
 */
data class EstimatePlanOpening(
    val window: Boolean,
    /** Distanza dall'inizio parete, in metri. */
    val offset: Double,
    val width: Double,
    /** true = cerniera a fine vano ("Anta a destra"). */
    val hingeAtEnd: Boolean
)

data class EstimatePlanWall(
    val length: Double,
    /** 0 destra, 90 giù, 180 sinistra, 270 su (come il rilievo). */
    val direction: Int,
    val openings: List<EstimatePlanOpening> = emptyList(),
    /** Lato senza muro (ringhiera o parapetto): si disegna tratteggiato. */
    val open: Boolean = false
)

data class EstimatePlanRoom(
    val name: String,
    /** Rettangolare, Forma a L, Irregolare / misure manuali, Pareti quotate. */
    val mode: String,
    val x: Double,
    val y: Double,
    val width: Double,
    val height: Double,
    val cutWidth: Double = 0.0,
    val cutHeight: Double = 0.0,
    val walls: List<EstimatePlanWall> = emptyList(),
    val floorM2: Double,
    val ceilingM2: Double,
    val wallsM2: Double,
    val perimeterMl: Double,
    val roomHeight: Double
) {
    val hasWallProfile: Boolean get() = mode == MODE_WALLS && walls.isNotEmpty()

    companion object {
        const val MODE_RECT = "Rettangolare"
        const val MODE_L = "Forma a L"
        const val MODE_MANUAL = "Irregolare / misure manuali"
        const val MODE_WALLS = "Pareti quotate"
    }
}

data class EstimatePlanSnapshot(val title: String, val rooms: List<EstimatePlanRoom>)

object EstimatePlanBridge {
    /** Registrato dall'app: restituisce le piante dei rilievi collegati, vuoto se non ce ne sono. */
    @Volatile
    var reader: ((Context, EstimateRecord) -> List<EstimatePlanSnapshot>)? = null

    /** Mai bloccante per il PDF: senza pianta disegnata la pagina semplicemente non c'è. */
    internal fun read(context: Context, record: EstimateRecord): List<EstimatePlanSnapshot> =
        runCatching { reader?.invoke(context.applicationContext, record) }
            .onFailure { android.util.Log.w("GE360", "PDF preventivo: planimetria non leggibile", it) }
            .getOrNull().orEmpty().map { plan -> plan.copy(rooms = plan.rooms.filter { it.hasWallProfile || (it.width > 0.0 && it.height > 0.0) }) }
            .filter { it.rooms.isNotEmpty() }
}
