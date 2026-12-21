package it.edilmilan.ge360.planimetrie

import android.content.Context
import android.graphics.*
import android.view.*
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import it.edilmilan.ge360.preventivi.SurveyEstimateContract as C
import kotlin.math.*

internal class SurveyCamera {
    var spatial = false
    var angle = PI / 4
    var zoom = 1f
    var dx = 0f
    var dy = 0f
    fun fit() { zoom = 1f; dx = 0f; dy = 0f }
}

/** Cutaway: only the back-facing boundaries rise above the footprint, so rooms remain accessible. */
internal class SurveyRoomView(
    context: Context, rooms: List<FloorPlanRoom>, walls: Map<String,List<FloorPlanWall>>,
    private val camera: SurveyCamera, private val mode: String,
    private val picked: (FloorPlanRoom, FloorPlanWall?) -> Boolean,
    private val select: (FloorPlanRoom, FloorPlanWall?) -> Unit
) : View(context) {
    private class Room(val model: FloorPlanRoom, val walls: List<FloorPlanWall>) {
        val points = SurveyRoomProjection.outline(model, walls)
        val measured = walls.isNotEmpty() && FloorPlanWallGeometry.isValidClosedProfile(walls)
    }
    private val models = rooms.map { Room(it, walls[it.ge360Id].orEmpty().sortedBy { w -> w.sortOrder }) }
    private val density = resources.displayMetrics.density
    private val brush = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hits = mutableListOf<Triple<Region,FloorPlanRoom,FloorPlanWall?>>()
    private val paper = context.getColor(R.color.survey_paper)
    private val grid = context.getColor(R.color.survey_grid)
    private val selectedFill = context.getColor(R.color.survey_selected)
    private val wallFill = context.getColor(R.color.survey_wall)
    private val wallLight = context.getColor(R.color.survey_wall_light)

    init {
        background = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = 16*density
            setColor(paper)
        }
        clipToOutline = true
        contentDescription = if (camera.spatial) "Vista 3D del rilievo" else "Pianta 2D del rilievo"
    }

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var startX = 0f
    private var startY = 0f
    private var dragging = false
    private var lastX = 0f
    private var lastY = 0f

    override fun onDraw(canvas: Canvas) {
        hits.clear()
        if (models.isEmpty()) return
        brush.style = Paint.Style.STROKE
        brush.strokeWidth = density
        brush.color = grid
        val step = (20*density).toInt().coerceAtLeast(1)
        for (x in step until width step step) canvas.drawLine(x.toFloat(),0f,x.toFloat(),height.toFloat(),brush)
        for (y in step until height step step) canvas.drawLine(0f,y.toFloat(),width.toFloat(),y.toFloat(),brush)
        val proj = SurveyRoomProjection(camera.angle, camera.spatial)
        val clip = Region(0,0,width,height)
        val base = models.associateWith { r -> r.points.map { proj.point(r.model.drawX+it.x,r.model.drawY+it.y) } }
        fun rise(r: Room): Double = if (!camera.spatial) 0.0 else
            (if (models.size == 1) r.model.height else min(r.model.height,0.65)).coerceAtLeast(0.0)*0.76
        val left = base.values.minOf { ps -> ps.minOf { it.x } }
        val right = base.values.maxOf { ps -> ps.maxOf { it.x } }
        val top = base.minOf { (r,ps) -> ps.minOf { it.y } - rise(r) }
        val bottom = base.values.maxOf { ps -> ps.maxOf { it.y } }
        val scale = camera.zoom * min((width-32*density)/(right-left).coerceAtLeast(.01),
            (height-62*density)/(bottom-top).coerceAtLeast(.01))
        fun xy(v: WallPoint, z: Double=0.0) = PointF(width/2f+camera.dx+((v.x-(left+right)/2)*scale).toFloat(),
            height/2f+camera.dy+((v.y-z-(top+bottom)/2)*scale).toFloat())
        fun paint(path: Path, color: Int, line: Float=0f) {
            brush.style = if (line>0) Paint.Style.STROKE else Paint.Style.FILL
            brush.strokeWidth = line*density
            brush.color = color
            canvas.drawPath(path,brush)
        }
        fun polygon(ps: List<PointF>) = Path().apply {
            moveTo(ps.first().x,ps.first().y)
            ps.drop(1).forEach { lineTo(it.x,it.y) }
            close()
        }
        val labels = mutableListOf<Triple<Room, RectF, Region>>()
        for ((room,ps) in base.entries.sortedBy { it.value.map { v -> v.y }.average() }) {
            val r = room.model
            val h = rise(room)
            val roof = mode == C.SURFACE_CEILING
            val ground = ps.map { xy(it) }
            val upper = ps.map { xy(it,h) }
            val surface = polygon(if (roof) upper else ground)
            val chosen = picked(r,null)
            val wallsOn = mode == C.SURFACE_WALLS || mode == C.SURFACE_SKIRTING
            val faces = mutableListOf<Pair<Path,FloorPlanWall?>>()
            val clockwise = ps.indices.sumOf { i ->
                val j = (i+1)%ps.size
                ps[i].x*ps[j].y-ps[j].x*ps[i].y
            } >= 0
            if (h>0) for(i in ps.indices) {
                val j = (i+1)%ps.size
                if (!roof && (ps[j].x>ps[i].x)!=clockwise) continue
                val side = polygon(listOf(ground[i],ground[j],upper[j],upper[i]))
                val wall = if (room.measured) room.walls[i] else null
                val marked = wallsOn && (chosen || (wall!=null && picked(r,wall)))
                paint(side,if(marked) Ge360Brand.Primary else if(ps[i].y<ps[j].y) wallLight else wallFill)
                paint(side,Ge360Brand.Forest,1f)
                faces.add(side to wall)
            }
            paint(surface, if(chosen) selectedFill else Ge360Brand.Surface)
            paint(surface, Ge360Brand.Forest,1.5f)
            hits.add(Triple(Region().apply { setPath(surface,clip) },r,null))
            if (!roof) for ((path,w) in faces) hits.add(Triple(Region().apply { setPath(path,clip) },r,if(wallsOn) w else null))
            if (wallsOn && room.measured) for(i in ground.indices) {
                val a = ground[i]; val b = ground[(i+1)%ground.size]
                val edge = Path().apply { moveTo(a.x,a.y);lineTo(b.x,b.y) }
                if (picked(r,room.walls[i])) paint(edge,Ge360Brand.Accent,5f)
                val area = Path()
                brush.style = Paint.Style.STROKE
                brush.strokeWidth = 22*density
                brush.getFillPath(edge,area)
                hits.add(Triple(Region().apply { setPath(area,clip) },r,room.walls[i]))
            }
            val bounds = RectF()
            surface.computeBounds(bounds,true)
            labels.add(Triple(room, bounds, Region().apply { setPath(surface,clip) }))
        }
        brush.style = Paint.Style.FILL
        brush.textAlign = Paint.Align.CENTER
        brush.typeface = Typeface.DEFAULT_BOLD
        val occupied = mutableListOf<RectF>()
        for ((room, bounds, region) in labels) {
            val r = room.model
            val name = r.name.ifBlank { "Stanza" }
            brush.textSize = (if (camera.spatial) 11 else 13)*density
            val count = brush.breakText(name,true,bounds.width()*.86f,null)
            if (count < 1) continue
            val label = if (count < name.length) name.take(count-1)+"…" else name
            val half = brush.measureText(label)/2 + 8*density
            val height = 13*density
            val candidates = listOf(.5f,.3f,.7f,.15f,.85f)
            val box = candidates.flatMap { y -> candidates.map { x ->
                val cx = bounds.left + bounds.width()*x
                val cy = bounds.top + bounds.height()*y
                RectF(cx-half,cy-height,cx+half,cy+height)
            } }.firstOrNull { b -> region.contains(b.centerX().toInt(),b.centerY().toInt()) &&
                occupied.none { RectF.intersects(it,b) } } ?: continue
            occupied.add(box)
            val cx = box.centerX()
            val cy = box.centerY()
            if (camera.spatial) {
                brush.color = Ge360Brand.Forest
                canvas.drawRoundRect(box,height,height,brush)
            }
            brush.color = if(camera.spatial) Ge360Brand.OnSecondary else Ge360Brand.Text
            val area = if (mode == C.SURFACE_CEILING) r.ceilingArea() else r.floorArea()
            val showArea = !camera.spatial && bounds.height()>46*density && area>0 &&
                region.contains(cx.toInt(), (cy + 12*density).toInt())
            canvas.drawText(label,cx,cy+(if(showArea) -2 else 4)*density,brush)
            if (showArea) {
                brush.textSize = 11*density
                val detail = fmt(area)+" m²"
                if (brush.measureText(detail) < bounds.width()*.94f) canvas.drawText(detail,cx,cy+13*density,brush)
            }
        }
        if (camera.zoom == 1f) {
            brush.textSize = 12*density
            brush.color = Ge360Brand.Forest
            val rooms = models.map { it.model }
            val w = rooms.maxOf { it.drawX+it.footprintWidth() } - rooms.minOf { it.drawX }
            val h = rooms.maxOf { it.drawY+it.footprintHeight() } - rooms.minOf { it.drawY }
            if (rooms.none { it.mode == FloorPlanRoomModes.MANUAL })
                canvas.drawText("${fmt(w)} × ${fmt(h)} m",width/2f,19*density,brush)
            val z = rooms.map { it.height }.distinct().singleOrNull()
            if (z != null && z > 0) canvas.drawText("Altezza ${fmt(z)} m",width/2f,height-10*density,brush)
        }
    }

    override fun performClick(): Boolean { super.performClick(); return true }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x=event.x; val y=event.y
        when(event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX=x; startY=y; lastX=x; lastY=y; dragging=false
                if(camera.spatial || camera.zoom>1) parent.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                if(hypot(x-startX,y-startY)>slop) dragging=true
                if(dragging) {
                    if(camera.zoom>1) {
                        camera.dx=(camera.dx+x-lastX).coerceIn(-width*camera.zoom/2,width*camera.zoom/2)
                        camera.dy=(camera.dy+y-lastY).coerceIn(-height*camera.zoom/2,height*camera.zoom/2)
                    } else if(camera.spatial) camera.angle+=(x-lastX)*PI/width
                    invalidate()
                }
                lastX=x; lastY=y
            }
            MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL -> {
                parent.requestDisallowInterceptTouchEvent(false)
                if(!dragging && event.actionMasked==MotionEvent.ACTION_UP) {
                    performClick()
                    hits.lastOrNull { it.first.contains(x.toInt(),y.toInt()) }?.let { select(it.second,it.third) }
                }
            }
        }
        return true
    }
}
