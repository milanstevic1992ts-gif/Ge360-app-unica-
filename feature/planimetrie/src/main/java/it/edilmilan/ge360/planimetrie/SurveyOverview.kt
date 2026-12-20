package it.edilmilan.ge360.planimetrie

import android.content.Context
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import it.edilmilan.ge360.core.common.ui.*
import it.edilmilan.ge360.preventivi.SurveyEstimateContract

internal fun Context.surveyTabs(camera: SurveyCamera, changed: () -> Unit): LinearLayout =
    LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        listOf("Pianta 2D", "Vista 3D").forEachIndexed { index, text ->
            val spatial = index == 1
            val active = camera.spatial == spatial
            val button = geSecondaryButton(text) {
                camera.spatial = spatial
                camera.fit()
                changed()
            }.apply {
                isSelected = active
                backgroundTintList = ColorStateList.valueOf(if (active) Ge360Brand.Forest else Ge360Brand.Surface)
                setTextColor(if (active) Ge360Brand.OnSecondary else Ge360Brand.Forest)
            }
            addView(button, LinearLayout.LayoutParams(0, -2, 1f).apply {
                if (index > 0) marginStart = dp(10)
            })
        }
    }

/** The overview never changes saved coordinates. Moving rooms uses the separate edit canvas. */
internal class SurveyOverview(context: Context, val camera: SurveyCamera, val selected: MutableSet<String>,
    restoredSelection: Boolean, private val bind: ((List<String>) -> Unit)?) : LinearLayout(context) {
    private var rooms = emptyList<FloorPlanRoom>()
    private var profiles = emptyMap<String, List<FloorPlanWall>>()
    private var focus: String? = null
    private var initialized = restoredSelection

    init { orientation = VERTICAL }

    fun display(data: List<FloorPlanRoom>, walls: Map<String,List<FloorPlanWall>>) {
        rooms = data
        profiles = walls
        selected.retainAll(data.map { it.ge360Id }.toSet())
        if (!initialized && selected.isEmpty() && data.isNotEmpty()) selected.addAll(data.map { it.ge360Id })
        initialized = data.isNotEmpty()
        render()
    }

    private fun render() {
        removeAllViews()
        if (rooms.isEmpty()) return
        val current = rooms.firstOrNull { it.ge360Id == focus }
        val visible = current?.let { listOf(it) } ?: rooms
        fun block(view: View, height: Int = -2) {
            addView(view, LayoutParams(-1, height).apply { topMargin = context.dp(10) })
        }
        block(context.surveyTabs(camera) { render() })
        val drawing = SurveyRoomView(context, visible, profiles, camera, SurveyEstimateContract.SURFACE_FLOOR,
            { room, _ -> room.ge360Id in selected },
            { room, _ ->
                if (!selected.add(room.ge360Id)) selected.remove(room.ge360Id)
                render()
            })
        block(drawing, context.dp(if (resources.configuration.screenHeightDp < 700) 245 else 316))
        val strip = LinearLayout(context).apply { orientation = HORIZONTAL }
        fun chip(label: String, action: () -> Unit) {
            strip.addView(context.geSecondaryButton(label, action).apply {
                textSize = GeType.BODY_SM
                minWidth = 0
                minimumWidth = 0
                backgroundTintList = ColorStateList.valueOf(Ge360Brand.Surface)
            }, LayoutParams(-2,-2).apply { marginEnd = context.dp(8) })
        }
        if (camera.spatial) chip("Ruota 180°") { camera.angle += Math.PI; camera.fit(); render() }
        chip("Tutto") { focus = null; camera.fit(); selected.addAll(rooms.map { it.ge360Id }); render() }
        chip("Azzera") { selected.clear(); render() }
        if (rooms.size > 1) chip(if (current == null) "Isola stanza" else "Mostra tutte") {
            if (current != null) { focus = null; camera.fit(); render() }
            else AlertDialog.Builder(context).setTitle("Inquadra una stanza")
                .setItems(rooms.map { it.name }.toTypedArray()) { _, i ->
                    focus = rooms[i].ge360Id
                    camera.fit()
                    render()
                }.show()
        }
        chip(if (camera.zoom > 1) "Adatta" else "Zoom +") {
            if (camera.zoom > 1) camera.fit() else camera.zoom = 2f
            render()
        }
        block(android.widget.HorizontalScrollView(context).apply { addView(strip) })
        val chosen = rooms.filter { it.ge360Id in selected }
        val quantities = chosen.map { room ->
            runCatching { PlanGeometryQuantitiesV2.measure(room,profiles[room.ge360Id].orEmpty(),
                PlanWorkBindingV1.FLOOR).quantityM2 }.getOrNull()?.takeIf { it.isFinite() && it > 0 }
        }
        val total = if (null in quantities) "Da completare" else fmt(quantities.filterNotNull().sum()) + " m²"
        val caption = when {
            chosen.isEmpty() -> "Tocca una stanza"
            chosen.size == 1 -> chosen.first().name
            chosen.size == rooms.size -> "Tutti gli ambienti"
            else -> "Selezione"
        }
        block(LinearLayout(context).apply {
            orientation = VERTICAL
            background = context.brandRounded(Ge360Brand.Inverse, strokeDp = 0)
            val pad = context.dp(14)
            setPadding(pad,pad,pad,pad)
            fun line(value: String, size: Float, bold: Boolean) = context.geSignatureText(value,size,bold).apply {
                setTextColor(Ge360Brand.OnInverse)
            }
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(line(caption, GeType.H3, true), LayoutParams(0,-2,1f))
                addView(line(total, GeType.H2, true))
            })
            addView(line("Pavimento  /  ${chosen.size} di ${rooms.size} ambienti",GeType.BODY_SM,false))
            addView(context.geSecondaryButton("Seleziona ambienti") {
                val checks = BooleanArray(rooms.size) { rooms[it].ge360Id in selected }
                AlertDialog.Builder(context).setTitle("Ambienti del rilievo")
                    .setMultiChoiceItems(rooms.map { it.name }.toTypedArray(), checks) { _, i, v -> checks[i] = v }
                    .setNegativeButton("Annulla", null).setPositiveButton("Applica") { _, _ ->
                        selected.clear()
                        rooms.forEachIndexed { i, room -> if (checks[i]) selected.add(room.ge360Id) }
                        render()
                    }.show()
            }.apply {
                backgroundTintList = ColorStateList.valueOf(Ge360Brand.Surface)
            }, LayoutParams(-1,-2).apply { topMargin = context.dp(10) })
        })
        if (bind != null) block(context.gePrimaryButton("Scegli superficie e lavoro") { bind(selected.toList()) }.apply {
            isEnabled = chosen.isNotEmpty()
            minimumHeight = context.dp(56)
        })
        val hint = when {
            camera.zoom > 1 -> "Trascina per spostarti. Adatta per tornare alla vista completa."
            camera.spatial && visible.any { it.height <= 0.0 } -> "Inserisci le altezze mancanti per vedere tutte le pareti."
            camera.spatial && visible.size > 1 -> "Trascina per ruotare. Pareti ribassate per vedere le stanze."
            camera.spatial -> "Trascina per ruotare la stanza."
            else -> "Tocca gli ambienti per aggiungerli o rimuoverli."
        }
        block(context.geSignatureText(hint,GeType.BODY_SM))
        if (visible.any { it.mode == FloorPlanRoomModes.MANUAL ||
                it.mode == FloorPlanRoomModes.WALLS && !FloorPlanWallGeometry.isValidClosedProfile(profiles[it.ge360Id].orEmpty()) })
            block(context.geSignatureText("Gli ambienti senza profilo completo hanno una sagoma indicativa.",GeType.BODY_SM))
    }
}
