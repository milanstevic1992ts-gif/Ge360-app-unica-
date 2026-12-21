package it.edilmilan.ge360.planimetrie

import kotlin.math.*

/** Drawing coordinates only. The estimate always reads measured quantities from the survey. */
internal class SurveyRoomProjection(val angle: Double, val spatial: Boolean) {
    fun point(x: Double, y: Double, z: Double = 0.0): WallPoint {
        if (!spatial) return WallPoint(x, y)
        val depth = x * sin(angle) + y * cos(angle)
        return WallPoint(x * cos(angle) - y * sin(angle), depth * 0.65 - z * 0.76)
    }

    companion object {
        /** In-memory example matching the Figma apartment. Never persisted or used for estimates. */
        fun exampleRooms(): List<FloorPlanRoom> {
            fun room(name: String, x: Int, y: Int, w: Int, h: Int) = FloorPlanRoom(
                name=name, drawX=x.toDouble(), drawY=y.toDouble(),
                length=w.toDouble(), width=h.toDouble(), height=2.7)
            return listOf(room("Soggiorno",0,0,4,3), room("Cucina",4,0,3,3), room("Bagno",7,0,2,3),
                room("Corridoio",0,3,9,1), room("Camera 1",0,4,4,3), room("Camera 2",4,4,5,3))
        }

        fun outline(room: FloorPlanRoom, walls: List<FloorPlanWall>): List<WallPoint> {
            val w = room.footprintWidth()
            val h = room.footprintHeight()
            if (walls.isNotEmpty() && FloorPlanWallGeometry.isValidClosedProfile(walls)) {
                val b = FloorPlanWallGeometry.bounds(walls)
                return FloorPlanWallGeometry.points(walls).dropLast(1).map {
                    WallPoint((it.x - b.minX) * w / b.width, (it.y - b.minY) * h / b.height)
                }
            }
            if (room.mode == FloorPlanRoomModes.L_SHAPE && room.length > 0 && room.width > 0) {
                val x = w * (1 - room.cutWidth / room.length).coerceIn(0.0,1.0)
                val y = h * (1 - room.cutHeight / room.width).coerceIn(0.0,1.0)
                return listOf(WallPoint(0.0,0.0), WallPoint(w,0.0), WallPoint(w,y),
                    WallPoint(x,y), WallPoint(x,h), WallPoint(0.0,h))
            }
            return listOf(WallPoint(0.0,0.0), WallPoint(w,0.0), WallPoint(w,h), WallPoint(0.0,h))
        }
    }
}
