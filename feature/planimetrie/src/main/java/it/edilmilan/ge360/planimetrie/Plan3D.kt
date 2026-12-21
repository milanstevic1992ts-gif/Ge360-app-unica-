package it.edilmilan.ge360.planimetrie

import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Rilievo in 3D (Figma "RL·2 Rilievo in 3D"): la casa vista dall'alto, come una
 * casa di bambola. Geometria pura, senza Android, con i suoi test ([Plan3DTest]).
 *
 * Ogni stanza e' il suo contorno sul pavimento (in metri, nella stessa posizione
 * della pianta 2D) alzato fino all'altezza della stanza. La telecamera gira
 * attorno al centro della casa (yaw) e guarda dall'alto con un'inclinazione
 * (pitch). Le facce si disegnano dalla piu' lontana alla piu' vicina.
 * Nessun dato inventato: senza altezza si usa [DEFAULT_HEIGHT] e lo si dice.
 */
object Plan3D {
    const val DEFAULT_HEIGHT = 2.70
    /** Pareti basse: per guardare dentro le stanze. */
    const val LOW_WALLS = 0.35

    data class P(val x: Double, val y: Double)

    data class Room(
        val id: String,
        val name: String,
        val outline: List<P>,
        val height: Double,
        val heightKnown: Boolean,
        val floorArea: Double,
        val wallArea: Double,
        /** Lati senza muro (terrazza: ringhiera, parapetto): non si disegnano. */
        val openEdges: Set<Int> = emptySet(),
        /** Terrazza senza lati scelti: niente pareti, solo il pavimento. */
        val noWalls: Boolean = false
    )

    data class Camera(val yawDeg: Double = 35.0, val pitchDeg: Double = 55.0, val zoom: Double = 1.0)

    /** Un punto proiettato sullo schermo, con la profondita' per l'ordine di disegno. */
    data class S(val x: Float, val y: Float, val depth: Double)

    enum class FaceKind { FLOOR, WALL }

    data class Face(val roomId: String, val kind: FaceKind, val points: List<S>, val depth: Double, val shade: Double)

    /** Contorno della stanza sul pavimento, in metri, nella posizione della pianta. */
    fun outline(room: FloorPlanRoom, wallPoints: List<WallPoint> = emptyList()): List<P> {
        val x = room.drawX
        val y = room.drawY
        val w = room.footprintWidth()
        val h = room.footprintHeight()
        if (room.mode == FloorPlanRoomModes.WALLS && wallPoints.size >= 3) {
            val minX = wallPoints.minOf { it.x }
            val minY = wallPoints.minOf { it.y }
            return wallPoints.map { P(x + it.x - minX, y + it.y - minY) }
        }
        if (room.mode == FloorPlanRoomModes.L_SHAPE && room.cutWidth > 0.0 && room.cutHeight > 0.0 &&
            room.length > 0.0 && room.width > 0.0) {
            val cw = min(room.cutWidth, room.length) / room.length * w
            val ch = min(room.cutHeight, room.width) / room.width * h
            return listOf(P(x, y), P(x + w, y), P(x + w, y + h - ch), P(x + w - cw, y + h - ch), P(x + w - cw, y + h), P(x, y + h))
        }
        return listOf(P(x, y), P(x + w, y), P(x + w, y + h), P(x, y + h))
    }

    fun room(room: FloorPlanRoom, wallPoints: List<WallPoint> = emptyList(), openEdges: Set<Int> = emptySet(),
             noWalls: Boolean = false): Room = Room(
        room.ge360Id, room.name.ifBlank { "Stanza" }, outline(room, wallPoints),
        room.height.takeIf { it > 0.0 } ?: DEFAULT_HEIGHT, room.height > 0.0, room.floorArea(), room.wallArea(),
        openEdges, noWalls)

    /** Centro e raggio della casa, per tenerla tutta nello schermo. */
    fun bounds(rooms: List<Room>): Triple<P, Double, Double> {
        val pts = rooms.flatMap { it.outline }
        if (pts.isEmpty()) return Triple(P(0.0, 0.0), 1.0, 1.0)
        val minX = pts.minOf { it.x }; val maxX = pts.maxOf { it.x }
        val minY = pts.minOf { it.y }; val maxY = pts.maxOf { it.y }
        val radius = max(1.0, kotlin.math.hypot(maxX - minX, maxY - minY) / 2.0)
        return Triple(P((minX + maxX) / 2.0, (minY + maxY) / 2.0), radius, rooms.maxOf { it.height })
    }

    /**
     * Proietta un punto del mondo (x, y sul pavimento, z in alto) sullo schermo.
     * [scale] sono i pixel per metro, ([cx], [cy]) il centro dello schermo.
     */
    fun project(x: Double, y: Double, z: Double, center: P, camera: Camera, scale: Double, cx: Float, cy: Float): S {
        val yaw = Math.toRadians(camera.yawDeg)
        val pitch = Math.toRadians(camera.pitchDeg)
        val dx = x - center.x
        val dy = y - center.y
        // Rotazione attorno all'asse verticale.
        val rx = dx * cos(yaw) - dy * sin(yaw)
        val ry = dx * sin(yaw) + dy * cos(yaw)
        // Inclinazione: ry va in profondita', z sale sullo schermo.
        val sy = ry * sin(pitch) - z * cos(pitch)
        val depth = ry * cos(pitch) + z * sin(pitch)
        val s = scale * camera.zoom
        return S((cx + rx * s).toFloat(), (cy + sy * s).toFloat(), depth)
    }

    /**
     * Tutte le facce da disegnare, gia' in ordine: prima i pavimenti, poi le pareti
     * dalla piu' lontana alla piu' vicina. [wallFactor] 1 = pareti intere, [LOW_WALLS] = basse.
     */
    fun faces(rooms: List<Room>, camera: Camera, width: Int, height: Int, wallFactor: Double): List<Face> {
        if (rooms.isEmpty() || width <= 0 || height <= 0) return emptyList()
        val (center, radius, _) = bounds(rooms)
        val scale = min(width, height) * 0.42 / radius
        val cx = width / 2f
        val cy = height / 2f
        fun pr(p: P, z: Double) = project(p.x, p.y, z, center, camera, scale, cx, cy)
        val floors = rooms.map { r ->
            val pts = r.outline.map { pr(it, 0.0) }
            Face(r.id, FaceKind.FLOOR, pts, pts.map { it.depth }.average(), 1.0)
        }
        val walls = rooms.flatMap { r ->
            val top = r.height * wallFactor
            if (r.noWalls) return@flatMap emptyList<Face>()
            r.outline.indices.filterNot { it in r.openEdges }.mapNotNull { i ->
                val a = r.outline[i]
                val b = r.outline[(i + 1) % r.outline.size]
                if (a == b) return@mapNotNull null
                val pts = listOf(pr(a, 0.0), pr(b, 0.0), pr(b, top), pr(a, top))
                // Luce semplice: le pareti che guardano verso la telecamera sono piu' chiare.
                val yaw = Math.toRadians(camera.yawDeg)
                val nx = (b.y - a.y); val ny = -(b.x - a.x)
                val len = max(1e-6, kotlin.math.hypot(nx, ny))
                val facing = (nx * sin(yaw) + ny * cos(yaw)) / len
                Face(r.id, FaceKind.WALL, pts, (pts[0].depth + pts[1].depth) / 2.0, 0.55 + 0.45 * ((facing + 1) / 2))
            }
        }
        return floors.sortedByDescending { it.depth } + walls.sortedByDescending { it.depth }
    }

    /** La stanza toccata: il pavimento piu' vicino che contiene il punto. */
    fun hit(faces: List<Face>, x: Float, y: Float): String? =
        faces.filter { it.kind == FaceKind.FLOOR && contains(it.points, x, y) }.minByOrNull { it.depth }?.roomId

    fun contains(poly: List<S>, x: Float, y: Float): Boolean {
        var inside = false
        var j = poly.size - 1
        for (i in poly.indices) {
            val a = poly[i]; val b = poly[j]
            if ((a.y > y) != (b.y > y) && x < (b.x - a.x) * (y - a.y) / (b.y - a.y) + a.x) inside = !inside
            j = i
        }
        return inside
    }

    /** Il pitch resta fra quasi in pianta (85°) e quasi di lato (20°). */
    fun clampPitch(value: Double): Double = value.coerceIn(20.0, 85.0)
    fun clampZoom(value: Double): Double = value.coerceIn(0.5, 4.0)
}
