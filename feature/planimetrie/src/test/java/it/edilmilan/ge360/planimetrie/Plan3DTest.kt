package it.edilmilan.ge360.planimetrie

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Plan3DTest {
    private fun box(id: String, x: Double, y: Double, w: Double, d: Double, h: Double = 2.7) =
        Plan3D.Room(id, id, listOf(Plan3D.P(x, y), Plan3D.P(x + w, y), Plan3D.P(x + w, y + d), Plan3D.P(x, y + d)),
            h, true, w * d, 0.0)

    @Test fun rectangleAndLShapeFollowThePlanPosition() {
        val rect = FloorPlanRoom(length = 4.0, width = 3.0, drawX = 2.0, drawY = 1.0)
        assertEquals(listOf(Plan3D.P(2.0, 1.0), Plan3D.P(6.0, 1.0), Plan3D.P(6.0, 4.0), Plan3D.P(2.0, 4.0)), Plan3D.outline(rect))
        val l = FloorPlanRoom(mode = FloorPlanRoomModes.L_SHAPE, length = 4.0, width = 3.0, cutWidth = 1.0, cutHeight = 1.0)
        val pts = Plan3D.outline(l)
        assertEquals(6, pts.size)
        assertEquals(Plan3D.P(3.0, 2.0), pts[3]) // angolo tagliato in basso a destra, come in pianta
    }

    @Test fun missingHeightUsesDefaultAndSaysSo() {
        val r = Plan3D.room(FloorPlanRoom(name = "Bagno", length = 2.0, width = 2.0))
        assertEquals(Plan3D.DEFAULT_HEIGHT, r.height, 0.0)
        assertFalse(r.heightKnown)
    }

    @Test fun topViewKeepsTheCentreInTheMiddleAndHeightGoesUp() {
        val center = Plan3D.P(0.0, 0.0)
        val cam = Plan3D.Camera(yawDeg = 0.0, pitchDeg = 60.0)
        val c = Plan3D.project(0.0, 0.0, 0.0, center, cam, 10.0, 100f, 100f)
        assertEquals(100f, c.x, 0.001f)
        assertEquals(100f, c.y, 0.001f)
        val up = Plan3D.project(0.0, 0.0, 1.0, center, cam, 10.0, 100f, 100f)
        assertTrue(up.y < c.y) // l'altezza sale sullo schermo
    }

    @Test fun floorsComeFirstThenWallsFarToNear() {
        val faces = Plan3D.faces(listOf(box("a", 0.0, 0.0, 4.0, 3.0), box("b", 4.0, 0.0, 2.0, 3.0)),
            Plan3D.Camera(), 400, 400, 1.0)
        assertEquals(2 + 8, faces.size)
        assertTrue(faces.take(2).all { it.kind == Plan3D.FaceKind.FLOOR })
        val walls = faces.drop(2)
        assertTrue(walls.zipWithNext().all { (a, b) -> a.depth >= b.depth })
    }

    @Test fun tapFindsTheRoomUnderTheFinger() {
        val rooms = listOf(box("soggiorno", 0.0, 0.0, 4.0, 3.0), box("bagno", 4.0, 0.0, 2.0, 3.0))
        val cam = Plan3D.Camera(yawDeg = 0.0, pitchDeg = 85.0)
        val faces = Plan3D.faces(rooms, cam, 400, 400, Plan3D.LOW_WALLS)
        val bagno = faces.first { it.roomId == "bagno" && it.kind == Plan3D.FaceKind.FLOOR }
        val cx = bagno.points.map { it.x }.average().toFloat()
        val cy = bagno.points.map { it.y }.average().toFloat()
        assertEquals("bagno", Plan3D.hit(faces, cx, cy))
        assertNull(Plan3D.hit(faces, 1f, 1f))
    }

    @Test fun cameraLimits() {
        assertEquals(85.0, Plan3D.clampPitch(120.0), 0.0)
        assertEquals(20.0, Plan3D.clampPitch(-5.0), 0.0)
        assertEquals(0.5, Plan3D.clampZoom(0.1), 0.0)
    }

    @Test fun terraceDrawsOnlyItsRealWalls() {
        val sq = listOf(Plan3D.P(0.0, 0.0), Plan3D.P(4.0, 0.0), Plan3D.P(4.0, 3.0), Plan3D.P(0.0, 3.0))
        fun walls(r: Plan3D.Room) = Plan3D.faces(listOf(r), Plan3D.Camera(), 400, 400, 1.0).count { it.kind == Plan3D.FaceKind.WALL }
        val base = Plan3D.Room("t", "Terrazza", sq, 1.0, true, 12.0, 0.0)
        assertEquals(4, walls(base))
        assertEquals(1, walls(base.copy(openEdges = setOf(1, 2, 3))))
        assertEquals(0, walls(base.copy(noWalls = true)))
    }
}
