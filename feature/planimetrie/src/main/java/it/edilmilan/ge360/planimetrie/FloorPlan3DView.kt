package it.edilmilan.ge360.planimetrie

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewConfiguration
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import it.edilmilan.ge360.core.common.ui.GeType
import java.util.Locale
import kotlin.math.abs

/**
 * Vista 3D del rilievo (Figma "RL·2"): disegna le facce calcolate da [Plan3D].
 * Un dito trascina = gira la casa (orizzontale) e la inclina (verticale);
 * due dita = zoom; un tocco = sceglie la stanza.
 */
class FloorPlan3DView(context: Context) : View(context) {
    var rooms: List<Plan3D.Room> = emptyList()
        set(value) { field = value; invalidate() }
    var wallFactor: Double = 1.0
        set(value) { field = value; invalidate() }
    var selectedId: String? = null
        set(value) { field = value; invalidate() }
    var onRoomTapped: ((String?) -> Unit)? = null

    private var camera = Plan3D.Camera()
    private var faces: List<Plan3D.Face> = emptyList()
    private val density = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; strokeWidth = 1.2f * density
    }
    private val labelText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = GeType.CAPTION * resources.displayMetrics.scaledDensity; isFakeBoldText = true
    }
    private val labelSub = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = (GeType.CAPTION - 1.5f) * resources.displayMetrics.scaledDensity
    }
    private val labelBg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var lastX = 0f
    private var lastY = 0f
    private var downX = 0f
    private var downY = 0f
    private var dragging = false

    private val scaler = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            camera = camera.copy(zoom = Plan3D.clampZoom(camera.zoom * detector.scaleFactor))
            invalidate()
            return true
        }
    })

    init {
        isClickable = true
        contentDescription = "Rilievo in 3D. Trascina per girare, due dita per ingrandire, tocca una stanza."
    }

    /** Ombra semplice: mescola il colore della parete con il colore del testo (scuro di giorno). */
    private fun blend(color: Int, shade: Double): Int =
        androidx.core.graphics.ColorUtils.blendARGB(Ge360Brand.Text, color, shade.coerceIn(0.0, 1.0).toFloat())

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        Ge360Brand.sync(context)
        faces = Plan3D.faces(rooms, camera, width, height, wallFactor)
        for (face in faces) {
            if (face.points.size < 3) continue
            path.reset()
            face.points.forEachIndexed { i, p -> if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y) }
            path.close()
            val selected = face.roomId == selectedId
            fill.color = when (face.kind) {
                Plan3D.FaceKind.FLOOR -> if (selected) Ge360Brand.PrimarySoft else Ge360Brand.Background
                Plan3D.FaceKind.WALL -> blend(if (selected) Ge360Brand.Primary else Ge360Brand.ForestSoft, face.shade)
            }
            fill.alpha = if (face.kind == Plan3D.FaceKind.WALL) 235 else 255
            stroke.color = if (selected) Ge360Brand.Primary else Ge360Brand.Forest
            stroke.strokeWidth = (if (selected && face.kind == Plan3D.FaceKind.FLOOR) 2.4f else 1.2f) * density
            canvas.drawPath(path, fill)
            canvas.drawPath(path, stroke)
        }
        // Etichette al centro di ogni pavimento: nome e m², sopra a tutto.
        faces.filter { it.kind == Plan3D.FaceKind.FLOOR }.forEach { face ->
            val room = rooms.firstOrNull { it.id == face.roomId } ?: return@forEach
            val cx = face.points.map { it.x }.average().toFloat()
            val cy = face.points.map { it.y }.average().toFloat()
            val sub = String.format(Locale.ITALY, "%.1f m²", room.floorArea)
            val w = maxOf(labelText.measureText(room.name), labelSub.measureText(sub)) + 16 * density
            val h = labelText.textSize + labelSub.textSize + 12 * density
            val selected = room.id == selectedId
            labelBg.color = if (selected) Ge360Brand.Primary else Ge360Brand.Inverse
            labelText.color = if (selected) Ge360Brand.OnPrimaryFill else Ge360Brand.OnInverse
            labelSub.color = labelText.color
            val r = RectF(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2)
            canvas.drawRoundRect(r, 8 * density, 8 * density, labelBg)
            canvas.drawText(room.name, r.left + 8 * density, r.top + 4 * density + labelText.textSize, labelText)
            canvas.drawText(sub, r.left + 8 * density, r.bottom - 6 * density, labelSub)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaler.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                lastX = event.x; lastY = event.y; downX = event.x; downY = event.y; dragging = false
            }
            MotionEvent.ACTION_MOVE -> if (!scaler.isInProgress && event.pointerCount == 1) {
                if (abs(event.x - downX) > touchSlop || abs(event.y - downY) > touchSlop) dragging = true
                if (dragging) {
                    val dx = event.x - lastX
                    val dy = event.y - lastY
                    camera = camera.copy(yawDeg = camera.yawDeg - dx / density * 0.5,
                        pitchDeg = Plan3D.clampPitch(camera.pitchDeg + dy / density * 0.3))
                    invalidate()
                }
                lastX = event.x; lastY = event.y
            }
            MotionEvent.ACTION_UP -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                if (!dragging && !scaler.isInProgress) {
                    val id = Plan3D.hit(faces, event.x, event.y)
                    selectedId = id
                    onRoomTapped?.invoke(id)
                    performClick()
                }
            }
            MotionEvent.ACTION_CANCEL -> parent?.requestDisallowInterceptTouchEvent(false)
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()
}
