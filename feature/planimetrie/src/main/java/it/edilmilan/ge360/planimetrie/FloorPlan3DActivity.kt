package it.edilmilan.ge360.planimetrie

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import it.edilmilan.ge360.core.common.ui.BaseGeActivity
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import it.edilmilan.ge360.core.common.ui.GeRadius
import it.edilmilan.ge360.core.common.ui.GeSpace
import it.edilmilan.ge360.core.common.ui.GeTouch
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.applyGe360Card
import it.edilmilan.ge360.core.common.ui.brandRounded
import it.edilmilan.ge360.core.common.ui.dp
import it.edilmilan.ge360.core.common.ui.geFilterRow
import it.edilmilan.ge360.core.common.ui.gePageTitle
import it.edilmilan.ge360.core.common.ui.gePrimaryButton
import it.edilmilan.ge360.core.common.ui.geScreen
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import it.edilmilan.ge360.core.common.ui.geSignatureText
import java.util.Locale

/**
 * Rilievo in 3D (Figma "RL·2 Rilievo in 3D"): tutte le stanze del rilievo,
 * nella posizione della pianta, alzate fino alla loro altezza. Si gira con un
 * dito, si ingrandisce con due, si tocca una stanza per vederne le misure.
 * Funziona senza internet: la disegna l'app dalle misure.
 *
 * Restituisce all'editor cosa fare dopo: scegliere superfici o il preventivo.
 */
class FloorPlan3DActivity : BaseGeActivity() {
    companion object {
        const val EXTRA_PLAN_ID = "floor_plan_3d_id"
        const val RESULT_ACTION = "floor_plan_3d_action"
        const val ACTION_SURFACES = "surfaces"
        const val ACTION_ESTIMATE = "estimate"
        const val ACTION_LIST = "list"

        fun intent(context: Context, planId: String): Intent =
            Intent(context, FloorPlan3DActivity::class.java).putExtra(EXTRA_PLAN_ID, planId)
    }

    private lateinit var view3d: FloorPlan3DView
    private lateinit var infoTitle: TextView
    private lateinit var infoDetail: TextView
    private var rooms: List<Plan3D.Room> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getStringExtra(EXTRA_PLAN_ID).orEmpty()
        val store = FloorPlanStore(applicationContext)
        val plan = store.get(id)
        if (plan == null) { store.close(); finish(); return }
        rooms = store.rooms(plan.ge360Id).map { room ->
            val walls = if (room.mode == FloorPlanRoomModes.WALLS) store.walls(room.ge360Id).sortedBy { it.sortOrder } else emptyList()
            // Terrazza: solo i lati che sono muri; senza lati scelti, solo il pavimento.
            val outdoor = OutdoorRooms.isOutdoor(room.roomType, room.name)
            Plan3D.room(room, if (walls.isNotEmpty()) FloorPlanWallGeometry.points(walls) else emptyList(),
                openEdges = if (outdoor) OutdoorRooms.openEdges(walls.map { it.note }) else emptySet(),
                noWalls = outdoor && walls.isEmpty())
        }
        store.close()

        val root = geScreen()
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dp(GeSpace.XXL)) }
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)

        body.addView(gePageTitle(plan.title.ifBlank { "Rilievo" }.uppercase(Locale.ITALIAN), "Rilievo") { finish() })
        body.addView(geFilterRow(listOf("Pianta 2D", "3D", "Elenco"), "3D") { choice ->
            when (choice) {
                "Pianta 2D" -> finish()
                "Elenco" -> { setResult(RESULT_OK, Intent().putExtra(RESULT_ACTION, ACTION_LIST)); finish() }
            }
        })

        // La vista: card bianca alta, come nel disegno.
        val card = com.google.android.material.card.MaterialCardView(this).apply {
            applyGe360Card(stroke = Ge360Brand.Surface, radiusDp = GeRadius.CARD + 2)
            strokeWidth = 0
        }
        view3d = FloorPlan3DView(this).apply {
            this.rooms = this@FloorPlan3DActivity.rooms
            onRoomTapped = { roomId -> showRoom(roomId) }
        }
        card.addView(view3d, android.widget.FrameLayout.LayoutParams(-1, dp(GeTouch.COMFORTABLE * 7)))
        card.addView(geSignatureText("Trascina per girare · due dita per zoom", GeType.CAPTION).apply {
            setTextColor(Ge360Brand.TextSecondary)
            background = brandRounded(Ge360Brand.Background, Ge360Brand.Background, GeRadius.PILL, 0)
            setPadding(dp(GeSpace.MD - 2), dp(GeSpace.XS + 2), dp(GeSpace.MD - 2), dp(GeSpace.XS + 2))
        }, android.widget.FrameLayout.LayoutParams(-2, -2).apply {
            leftMargin = dp(GeSpace.MD); topMargin = dp(GeSpace.MD)
        })
        body.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.MD) })

        body.addView(geFilterRow(listOf("Pareti alte", "Pareti basse"), "Pareti alte") { choice ->
            view3d.wallFactor = if (choice == "Pareti basse") Plan3D.LOW_WALLS else 1.0
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.SM) })

        // Info della stanza toccata.
        val info = com.google.android.material.card.MaterialCardView(this).apply {
            applyGe360Card(stroke = Ge360Brand.Surface, radiusDp = GeRadius.CONTROL)
            strokeWidth = 0
        }
        val infoBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(GeSpace.MD + 2), dp(GeSpace.MD), dp(GeSpace.MD + 2), dp(GeSpace.MD))
        }
        infoTitle = geSignatureText("", GeType.H3, true)
        infoDetail = geSignatureText("", GeType.BODY_SM).apply { setTextColor(Ge360Brand.TextSecondary) }
        infoBox.addView(infoTitle)
        infoBox.addView(infoDetail)
        info.addView(infoBox)
        body.addView(info, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.MD) })
        showRoom(null)

        body.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(geSecondaryButton("Scegli superfici") {
                setResult(RESULT_OK, Intent().putExtra(RESULT_ACTION, ACTION_SURFACES)); finish()
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(GeSpace.SM) })
            addView(gePrimaryButton("Fai il preventivo") {
                setResult(RESULT_OK, Intent().putExtra(RESULT_ACTION, ACTION_ESTIMATE)); finish()
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.LG) })
    }

    private fun fmt(v: Double) = String.format(Locale.ITALY, "%.1f", v)

    private fun showRoom(roomId: String?) {
        val room = rooms.firstOrNull { it.id == roomId }
        if (room == null) {
            infoTitle.text = if (rooms.isEmpty()) "Nessuna stanza nel rilievo" else "${rooms.size} stanze"
            infoDetail.text = if (rooms.isEmpty()) "Aggiungi gli ambienti dalla pianta: qui compaiono in 3D."
                else "Pavimento ${fmt(rooms.sumOf { it.floorArea })} m² in tutto · tocca una stanza per le sue misure"
            return
        }
        infoTitle.text = room.name
        infoDetail.text = "Pavimento ${fmt(room.floorArea)} m² · pareti ${fmt(room.wallArea)} m² · " +
            if (room.heightKnown) "h ${String.format(Locale.ITALY, "%.2f", room.height)} m"
            else "altezza non rilevata (disegnata a ${String.format(Locale.ITALY, "%.2f", Plan3D.DEFAULT_HEIGHT)} m)"
    }
}
