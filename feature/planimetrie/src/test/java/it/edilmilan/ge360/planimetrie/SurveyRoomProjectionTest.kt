package it.edilmilan.ge360.planimetrie

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs

class SurveyRoomProjectionTest {
    private fun area(points: List<WallPoint>): Double = abs(points.indices.sumOf { i ->
        val p = points[i]
        val q = points[(i+1) % points.size]
        p.x*q.y - p.y*q.x
    })/2

    @Test fun flatPlanIgnoresCameraAndHeight() {
        assertEquals(WallPoint(2.0, 3.0), SurveyRoomProjection(PI, false).point(2.0, 3.0, 2.7))
    }

    @Test fun rotatingTheViewDoesNotChangeTheMeasuredArea() {
        val room = FloorPlanRoom(length = 4.0, width = 3.0, height = 2.7)
        val before = room.copy()
        for (i in 0..16) {
            val view = SurveyRoomProjection(i*PI/8, true)
            val projected = SurveyRoomProjection.outline(room, emptyList()).map { view.point(it.x,it.y) }
            assertEquals(12.0*.65,area(projected),.00001)
            assertTrue(view.point(2.0,3.0,room.height).y < view.point(2.0,3.0).y)
        }
        assertEquals(before,room)
    }

    @Test fun apartmentHasSixRoomsAndSixtyThreeSquareMetres() {
        val rooms = SurveyRoomProjection.exampleRooms()
        assertEquals(6,rooms.size)
        assertEquals(9.0,rooms.maxOf { it.drawX+it.footprintWidth() },.0001)
        assertEquals(7.0,rooms.maxOf { it.drawY+it.footprintHeight() },.0001)
        assertEquals(63.0,rooms.sumOf { area(SurveyRoomProjection.outline(it,emptyList())) },.0001)
        assertEquals(27.0,rooms.takeLast(2).sumOf { it.floorArea() },.0001)
    }

    @Test fun lShapedRoomKeepsItsCutout() {
        val room = FloorPlanRoom(mode=FloorPlanRoomModes.L_SHAPE,length=6.0,width=4.0,cutWidth=2.0,cutHeight=1.5)
        val outline = SurveyRoomProjection.outline(room,emptyList())
        assertEquals(6,outline.size)
        assertEquals(21.0,area(outline),.0001)
    }

    @Test fun closedProfileUsesWallOrderAndNegativeCoordinates() {
        val walls = listOf(180 to 4.0,270 to 3.0,0 to 4.0,90 to 3.0).mapIndexed { i,(angle,n) ->
            FloorPlanWall(direction=angle,length=n,sortOrder=i)
        }.reversed()
        val outline = SurveyRoomProjection.outline(FloorPlanRoom(drawWidth=4.0,drawHeight=3.0),walls)
        assertEquals(WallPoint(4.0,3.0),outline.first())
        assertEquals(12.0,area(outline),.0001)
    }
}
