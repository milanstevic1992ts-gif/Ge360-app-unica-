package it.edilmilan.ge360.planimetrie

import android.content.Context
import it.edilmilan.ge360.preventivi.EstimatePlanOpening
import it.edilmilan.ge360.preventivi.EstimatePlanRoom
import it.edilmilan.ge360.preventivi.EstimatePlanSnapshot
import it.edilmilan.ge360.preventivi.EstimatePlanWall
import it.edilmilan.ge360.preventivi.EstimateRecord
import it.edilmilan.ge360.preventivi.SurveyEstimateLinks

/**
 * Fornisce al PDF del preventivo le piante 2D dei rilievi collegati.
 * Sola lettura: non modifica rilievi, ambienti o pareti.
 */
object FloorPlanEstimateSnapshot {
    fun read(context: Context, record: EstimateRecord): List<EstimatePlanSnapshot> {
        val store = FloorPlanStore(context)
        try {
            val linked = SurveyEstimateLinks.planIdsOf(record)
            val plans = store.list().filter {
                (record.ge360Id.isNotBlank() && it.estimateId == record.ge360Id) || it.ge360Id in linked
            }
            // Prima il rilievo creato per primo: con più rilievi ognuno ha la sua pagina.
            return plans.sortedBy { it.createdAt }.mapNotNull { plan ->
                val rooms = store.rooms(plan.ge360Id).sortedBy { it.sortOrder }.mapNotNull { room ->
                    val walls = if (room.mode == FloorPlanRoomModes.WALLS) store.walls(room.ge360Id).sortedBy { it.sortOrder } else emptyList()
                    val profile = walls.map { wall ->
                        EstimatePlanWall(
                            length = wall.length,
                            direction = WallDirections.normalized(wall.direction),
                            open = OutdoorRooms.isOutdoor(room.roomType, room.name) && OutdoorRooms.isOpen(wall.note),
                            openings = FloorPlanWallOpenings.openings(wall.note).map {
                                EstimatePlanOpening(
                                    window = it.type == OpeningTypes.WINDOW,
                                    offset = it.offset,
                                    width = it.width,
                                    hingeAtEnd = it.swing == DoorSwings.RIGHT
                                )
                            }
                        )
                    }
                    // Terrazza: niente soffitto e solo i lati che sono muri, come nel rilievo.
                    val outdoor = OutdoorRooms.isOutdoor(room.roomType, room.name)
                    val outdoorWalls = OutdoorRooms.skirtingLength(walls.map { it.length to OutdoorRooms.isOpen(it.note) }) * room.height
                    val drawable = profile.isNotEmpty() || room.floorArea() > 0.0 // senza misure non si disegna
                    if (!drawable) null else EstimatePlanRoom(
                        name = room.name,
                        mode = room.mode,
                        x = room.drawX,
                        y = room.drawY,
                        width = room.footprintWidth(),
                        height = room.footprintHeight(),
                        cutWidth = room.cutWidth,
                        cutHeight = room.cutHeight,
                        walls = profile,
                        floorM2 = room.floorArea(),
                        ceilingM2 = if (outdoor) 0.0 else room.ceilingArea(),
                        wallsM2 = if (outdoor) outdoorWalls else room.wallArea(),
                        perimeterMl = room.perimeter(),
                        roomHeight = room.height
                    )
                }
                if (rooms.isEmpty()) null else EstimatePlanSnapshot(plan.title, rooms)
            }
        } finally {
            store.close()
        }
    }
}
