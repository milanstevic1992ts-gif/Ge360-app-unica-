package it.edilmilan.ge360.planimetrie

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.card.MaterialCardView
import it.edilmilan.ge360.core.common.ui.BaseGeActivity
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import it.edilmilan.ge360.core.common.ui.GeRadius
import it.edilmilan.ge360.core.common.ui.GeSpace
import it.edilmilan.ge360.core.common.ui.GeTouch
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.applyGe360Card
import it.edilmilan.ge360.core.common.ui.dp
import it.edilmilan.ge360.core.common.ui.geInput
import it.edilmilan.ge360.core.common.ui.gePrimaryButton
import it.edilmilan.ge360.core.common.ui.geSearchInput
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import it.edilmilan.ge360.preventivi.SimpleEstimatePricing
import it.edilmilan.ge360.preventivi.SimplePriceMode
import it.edilmilan.ge360.preventivi.StandardWorkCatalog
import it.edilmilan.ge360.preventivi.StandardWorkEntry
import it.edilmilan.ge360.preventivi.SurveyEstimateContract
import it.edilmilan.ge360.preventivi.SurveyEstimateLine
import it.edilmilan.ge360.preventivi.SurveyLineBuilder
import it.edilmilan.ge360.preventivi.SurveySurfaceRef

/**
 * Dal rilievo al preventivo: scegli le superfici sulla pianta (o nell'elenco),
 * poi il lavoro, l'altezza delle pareti se serve, e il prezzo. Poi torni alla
 * pianta per il giro successivo.
 *
 * Non scrive nel preventivo: restituisce le righe scelte, e il preventivo le
 * trasforma in voci. Porte e finestre non si tolgono dalle m².
 */
class SurveySurfacePickerActivity : BaseGeActivity() {
    private lateinit var store: FloorPlanStore
    private lateinit var body: LinearLayout
    private lateinit var footer: LinearLayout
    private lateinit var scroll: ScrollView

    private var screen = SCREEN_PLANS
    private val camera = SurveyCamera()
    private var initialRooms = emptyList<String>()
    private var focusId: String? = null
    private var hasManyPlans = false
    private var plan: FloorPlanRecord? = null
    private var planMode = SurveyEstimateContract.SURFACE_FLOOR
    private val selected = linkedSetOf<String>()
    private val rowsByKey = mutableMapOf<String, RoomRow>()
    private var wallsByRoom: Map<String, List<FloorPlanWall>> = emptyMap()
    private val addedLines = mutableListOf<SurveyEstimateLine>()

    private var listBox: LinearLayout? = null
    private var errorLabel: TextView? = null
    private var workQuery = ""
    private var chosenWork: StandardWorkEntry? = null
    private var workMode = SimplePriceMode.MEASURED_TO_DEFINE
    private var priceText = ""
    private var wallHeight = HEIGHT_NONE
    private var wallHeightText = ""

    /** Una riga selezionabile: una superficie misurata, oppure la creazione dei muri. */
    private data class RoomRow(
        val key: String,
        val title: String,
        val detail: String,
        val ref: SurveySurfaceRef?,
        val problem: String? = null,
        val makeWallsFor: FloorPlanRoom? = null
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = FloorPlanStore(applicationContext)
        setContentView(buildFrame())
        val plans = store.list()
        hasManyPlans = plans.size > 1
        val requested = intent.getStringExtra(SurveyEstimateContract.PLAN_ID).orEmpty()
        val preferred = plans.firstOrNull { it.ge360Id == requested }
        if (!pickOnly && requested.isNotBlank() && preferred == null) {
            toast("Rilievo non disponibile. Scegline un altro dal preventivo.")
            finish()
            return
        }
        if (!pickOnly && (preferred != null || plans.size == 1)) {
            plan = preferred ?: plans.first()
            if (preferred != null) {
                hasManyPlans = false
                initialRooms = intent.getStringArrayListExtra(SurveyEstimateContract.INITIAL_ROOMS).orEmpty()
                camera.spatial = intent.getBooleanExtra(SurveyEstimateContract.INITIAL_3D, false)
                val requestedMode = intent.getStringExtra(SurveyEstimateContract.INITIAL_SURFACE)
                planMode = PLAN_MODES.firstOrNull { it.first == requestedMode }?.first ?: planMode
            }
            screen = SCREEN_SURFACES
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = goBack()
        })
        render()
    }

    override fun onDestroy() {
        if (::store.isInitialized) store.close()
        super.onDestroy()
    }

    private fun buildFrame(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ge360Brand.Background)
        }
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(GeSpace.LG), dp(GeSpace.SM), dp(GeSpace.LG), dp(GeSpace.XL))
        }
        scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(body, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(View(this).apply { setBackgroundColor(Ge360Brand.Border) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
        footer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ge360Brand.Surface)
            setPadding(dp(GeSpace.LG), dp(GeSpace.MD), dp(GeSpace.LG), dp(GeSpace.MD))
        }
        root.addView(footer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or
                WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
        return root
    }

    private fun render(scrollTop: Boolean = true) {
        body.removeAllViews()
        footer.removeAllViews()
        listBox = null
        errorLabel = null
        when (screen) {
            SCREEN_PLANS -> renderPlans()
            SCREEN_SURFACES -> renderSurfaces()
            else -> renderWork()
        }
        if (scrollTop) scroll.post { scroll.scrollTo(0, 0) }
    }

    private fun goBack() {
        when (screen) {
            SCREEN_WORK -> { screen = SCREEN_SURFACES; render() }
            SCREEN_SURFACES -> if (hasManyPlans) {
                focusId = null
                camera.fit()
                plan = null
                selected.clear()
                screen = SCREEN_PLANS
                render()
            } else finishWithLines()
            else -> finishWithLines()
        }
    }

    private fun finishWithLines() {
        if (addedLines.isEmpty()) {
            setResult(Activity.RESULT_CANCELED)
        } else {
            setResult(Activity.RESULT_OK, Intent().putExtra(
                SurveyEstimateContract.EXTRA_LINES, SurveyEstimateLine.listToJson(addedLines)))
        }
        finish()
    }

    // ---------------------------------------------------------------------
    // 1. Scelta del rilievo
    // ---------------------------------------------------------------------

    private val pickOnly get() = intent.getBooleanExtra(SurveyEstimateContract.PICK_PLAN, false)

    private fun renderPlans() {
        header("Scegli il rilievo", "Da quale pianta prendi le superfici?")
        val site = intent.getStringExtra(SurveyEstimateContract.PLAN_SITE).orEmpty()
        val plans = store.list().sortedByDescending { site.isNotBlank() && it.jobsiteId == site }
        if (pickOnly && !intent.getStringExtra(SurveyEstimateContract.PLAN_ID).isNullOrBlank()) {
            body.addView(geSecondaryButton("Scollega il rilievo senza cancellare i lavori") {
                setResult(Activity.RESULT_OK, Intent().putExtra(SurveyEstimateContract.PICK_PLAN, true))
                finish()
            })
        }
        if (plans.isEmpty()) {
            body.addView(label("Non ci sono rilievi. Crea prima un rilievo nella sezione Planimetrie, poi torna qui.",
                GeType.BODY, color = Ge360Brand.TextSecondary), lp(top = GeSpace.MD))
        }
        plans.forEach { record ->
            body.addView(pickRow(
                title = record.title.ifBlank { "Rilievo" },
                detail = listOf(if (site.isNotBlank() && site == record.jobsiteId) "Questo cantiere" else "", record.kind, record.clientName).filter { it.isNotBlank() }.joinToString(" · ")
                    .ifBlank { "Rilievo senza dettagli" }
            ) { selectPlan(record) }, lp(top = GeSpace.SM))
        }
        footer.addView(geSecondaryButton("Chiudi") { finishWithLines() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(GeTouch.COMFORTABLE)))
    }

    private fun selectPlan(record: FloorPlanRecord) {
        if (pickOnly) {
            val site = intent.getStringExtra(SurveyEstimateContract.PLAN_SITE).orEmpty()
            fun confirm() {
                setResult(Activity.RESULT_OK, Intent().putExtra(SurveyEstimateContract.PICK_PLAN, true)
                    .putExtra(SurveyEstimateContract.PLAN_ID, record.ge360Id)
                    .putExtra(SurveyEstimateContract.PLAN_TITLE, record.title.ifBlank { "Rilievo" }))
                finish()
            }
            if (site.isNotBlank() && record.jobsiteId.isNotBlank() && record.jobsiteId != site) {
                androidx.appcompat.app.AlertDialog.Builder(this).setTitle("Rilievo di un altro cantiere")
                    .setMessage("Vuoi usare questa pianta senza cambiare cantiere?")
                    .setNegativeButton("Annulla", null).setPositiveButton("Usa rilievo") { _, _ -> confirm() }.show()
            } else confirm()
            return
        }
        plan = record
        selected.clear()
        screen = SCREEN_SURFACES
        render()
    }

    // ---------------------------------------------------------------------
    // 2. Superfici: pianta 2D e elenco per stanza
    // ---------------------------------------------------------------------

    private fun renderSurfaces() {
        val current = plan ?: run {
            screen = SCREEN_PLANS
            render()
            return
        }
        header(current.title.ifBlank { "Rilievo" }, "Tocca sulla pianta le superfici da lavorare. Puoi sceglierne più d'una.")
        rowsByKey.clear()
        val rooms = store.rooms(current.ge360Id)
        wallsByRoom = rooms.associate { it.ge360Id to store.walls(it.ge360Id) }
        val focus = rooms.firstOrNull { it.ge360Id == focusId }
        val visibleRooms = focus?.let { listOf(it) } ?: rooms
        for (r in rooms) roomRows(current, r, wallsByRoom[r.ge360Id].orEmpty()).forEach { rowsByKey[it.key] = it }
        if (initialRooms.isNotEmpty()) {
            val keys = initialRooms.map { keyOf(it, planMode, "") }
            if (keys.all { rowsByKey[it]?.ref != null }) keys.forEach(::addSelection)
            else toast("Misure incomplete. Controlla gli ambienti prima di scegliere il lavoro.")
            initialRooms = emptyList()
        }
        if (rooms.isEmpty()) {
            body.addView(label("Questo rilievo non ha stanze.", GeType.BODY_SM))
        } else {
            fun controls(vararg actions: Pair<String, () -> Unit>) {
                body.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    actions.forEach { (text, action) ->
                        addView(geSecondaryButton(text, action).apply { textSize = GeType.BODY_SM },
                            LinearLayout.LayoutParams(0,-2,1f).apply { marginEnd = dp(3) })
                    }
                }, lp(top = GeSpace.XS))
            }
            if (rooms.size > 1) body.addView(geSecondaryButton(
                focus?.let { "Solo " + roomTitle(it) + " · Cambia" } ?: "Appartamento · ${rooms.size} ambienti"
            ) {
                AlertDialog.Builder(this).setTitle("Inquadra un ambiente")
                    .setItems((listOf("Tutto l’appartamento") + rooms.map(::roomTitle)).toTypedArray()) { _, index ->
                        focusId = rooms.getOrNull(index-1)?.ge360Id
                        camera.fit()
                        render()
                    }.show()
            }, lp(top = GeSpace.SM))
            body.addView(modeChips(), lp(top = GeSpace.SM))
            body.addView(surveyTabs(camera) { render(false) }, lp(top = GeSpace.SM))
            controls("Ruota" to {
                camera.spatial = true; camera.angle += Math.PI/2; camera.fit(); render(false)
            }, (if (camera.zoom == 1f) "Zoom +" else "Adatta") to {
                if (camera.zoom == 1f) camera.zoom = 2f else camera.fit()
                render(false)
            })
            body.addView(SurveyRoomView(this,visibleRooms,wallsByRoom,camera,planMode,
                { room,wall -> keyOf(room.ge360Id, pickSurface(wall),wall?.ge360Id.orEmpty()) in selected },
                ::pickOnPlan),
                LinearLayout.LayoutParams(-1, dp(PLAN_HEIGHT_DP)).apply { topMargin=dp(8) })
            val hint = when {
                camera.zoom > 1 -> "Trascina per spostarti. Adatta per tornare alla vista completa."
                camera.spatial -> "Trascina per ruotare. Vista schematica con pareti ribassate nell’insieme."
                else -> "Tocca più stanze per sommare le misure."
            }
            body.addView(label(hint,GeType.BODY_SM),lp(top=GeSpace.XS))
            if (planMode == SurveyEstimateContract.SURFACE_WALLS || planMode == SurveyEstimateContract.SURFACE_SKIRTING)
                body.addView(label("Bordo quotato per un muro, centro per tutto il perimetro.",GeType.BODY_SM))
            controls((if (focus != null || rooms.size == 1) "Seleziona" else "Seleziona tutti") to {
                val keys = visibleRooms.map { keyOf(it.ge360Id,planMode,"") }
                if (keys.any { rowsByKey[it]?.ref == null }) toast("Misure mancanti o non valide. Verifica gli ambienti.")
                else { keys.forEach { addSelection(it) }; render(false) }
            }, "Azzera scelte" to { selected.clear(); render(false) })
        }
        visibleRooms.forEach { room -> renderRoom(current, room) }
        renderSurfacesFooter()
    }

    private fun modeChips(): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        PLAN_MODES.forEach { (surface, title) ->
            val isOn = surface == planMode
            addView(TextView(context).apply {
                text = title
                textSize = GeType.BODY_SM
                gravity = Gravity.CENTER
                setTextColor(if (isOn) Ge360Brand.OnPrimary else Ge360Brand.PrimaryDark)
                setBackgroundColor(if (isOn) Ge360Brand.PrimaryDark else Ge360Brand.Surface)
                setPadding(dp(4), dp(GeTouch.MINIMUM / 4), dp(4), dp(GeTouch.MINIMUM / 4))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    planMode = surface
                    render(scrollTop = false)
                }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(GeSpace.XS)
            })
        }
    }

    private fun pickSurface(wall: FloorPlanWall?): String = when {
        wall == null -> planMode
        planMode == SurveyEstimateContract.SURFACE_SKIRTING -> SurveyEstimateContract.WALL_LENGTH
        else -> SurveyEstimateContract.SURFACE_SINGLE_WALL
    }

    private fun pickOnPlan(room: FloorPlanRoom, wall: FloorPlanWall?) {
        val current = plan ?: return
        val surface = pickSurface(wall)
        val wallId = wall?.ge360Id.orEmpty()
        val row = rowsByKey[keyOf(room.ge360Id,surface,wallId)] ?: surfaceRow(current, room, wallsByRoom[room.ge360Id].orEmpty(), surface, wallId, "")
        rowsByKey[row.key] = row
        val ref = row.ref
        if (ref == null) {
            toast(row.problem ?: "Superficie non disponibile")
            return
        }
        toggle(row.key)
    }

    private fun renderRoom(current: FloorPlanRecord, room: FloorPlanRoom) {
        val walls = wallsByRoom[room.ge360Id].orEmpty()
        val rows = roomRows(current, room, walls)
        body.addView(label(roomTitle(room), GeType.H3, bold = true, color = Ge360Brand.ForestDark),
            lp(top = GeSpace.LG))
        if (rows.isEmpty()) {
            body.addView(label("Nessuna misura inserita: completa questa stanza nel rilievo.",
                GeType.BODY_SM, color = Ge360Brand.TextSecondary), lp(top = GeSpace.XS))
            return
        }
        rows.forEach { row ->
            rowsByKey[row.key] = row
            body.addView(roomRowView(row), lp(top = GeSpace.SM))
        }
    }

    private fun roomRows(current: FloorPlanRecord, room: FloorPlanRoom, walls: List<FloorPlanWall>): List<RoomRow> {
        val hasMeasures = room.length > 0.0 || room.manualFloor > 0.0 || room.manualWalls > 0.0 || walls.isNotEmpty()
        if (!hasMeasures) return emptyList()
        val rows = mutableListOf<RoomRow>()
        rows += surfaceRow(current, room, walls, SurveyEstimateContract.SURFACE_FLOOR, "", "Pavimento")
        rows += surfaceRow(current, room, walls, SurveyEstimateContract.SURFACE_CEILING, "", "Soffitto")
        rows += surfaceRow(current, room, walls, SurveyEstimateContract.SURFACE_WALLS, "", "Pareti della stanza")
        rows += surfaceRow(current, room, walls, SurveyEstimateContract.SURFACE_SKIRTING, "", "Battiscopa")
        walls.forEachIndexed { index, wall ->
            rows += surfaceRow(current, room, walls, SurveyEstimateContract.SURFACE_SINGLE_WALL, wall.ge360Id,
                "Parete ${index + 1}", "Parete ${index + 1}")
            rows += surfaceRow(current, room, walls, SurveyEstimateContract.WALL_LENGTH, wall.ge360Id,
                "Parete ${index + 1} · lunghezza", "Parete ${index + 1}")
        }
        if (walls.isEmpty() && room.mode == FloorPlanRoomModes.RECTANGULAR && room.length > 0.0 && room.width > 0.0) {
            rows += RoomRow(
                key = keyOf(room.ge360Id, "CREA_MURI", ""),
                title = "Scegli le pareti una per una",
                detail = "Crea i 4 muri dalle misure della stanza",
                ref = null,
                makeWallsFor = room
            )
        }
        return rows
    }

    private fun surfaceRow(current: FloorPlanRecord, room: FloorPlanRoom, walls: List<FloorPlanWall>,
                           surface: String, wallId: String, title: String, wallLabel: String = ""): RoomRow {
        val key = keyOf(room.ge360Id, surface, wallId)
        return runCatching {
            val (quantity, fingerprint) = if (surface == SurveyEstimateContract.WALL_LENGTH) {
                val wall = walls.single { it.ge360Id == wallId }
                require(wall.length.isFinite() && wall.length > 0) { "Lunghezza mancante" }
                wall.length to PlanGeometryQuantitiesV2.fingerprint(room,walls)
            } else if (surface == SurveyEstimateContract.SURFACE_SKIRTING) {
                require(room.perimeter() > 0.0) { "Perimetro non disponibile" }
                room.perimeter() to PlanGeometryQuantitiesV2.fingerprint(room, walls)
            } else {
                PlanGeometryQuantitiesV2.measure(room, walls, surface, wallId.takeIf { it.isNotBlank() })
                    .let { it.quantityM2 to it.fingerprint }
            }
            val unit = SurveyEstimateContract.unitOf(surface)
            RoomRow(
                key = key,
                title = title.ifBlank { surfaceTitle(surface) },
                detail = "${fmt(quantity)} $unit",
                ref = SurveySurfaceRef(
                    planId = current.ge360Id,
                    roomId = room.ge360Id,
                    roomLabel = roomTitle(room),
                    surface = surface,
                    wallId = wallId,
                    wallLabel = wallLabel,
                    quantity = quantity,
                    unit = unit,
                    fingerprint = fingerprint
                )
            )
        }.getOrElse { error ->
            val reason = error.message ?: "misura non disponibile"
            RoomRow(key = key, title = title.ifBlank { surfaceTitle(surface) }, detail = reason, ref = null, problem = reason)
        }
    }

    private fun surfaceTitle(surface: String): String = SurveyEstimateContract.surfaceLabel(surface)

    private fun roomRowView(row: RoomRow): View {
        val enabled = row.ref != null || row.makeWallsFor != null
        val isSelected = row.key in selected
        val onTap: () -> Unit = {
            val rooms = row.makeWallsFor
            if (rooms != null) confirmWalls(rooms) else toggle(row.key)
        }
        return pickRow(
            title = row.title,
            detail = row.problem?.let { "Non disponibile: $it" } ?: row.detail,
            selected = isSelected,
            enabled = enabled,
            warning = row.problem != null,
            indicator = if (isSelected) "✓" else "+",
            onTap = onTap
        )
    }

    private fun addSelection(key: String) {
        val ref = rowsByKey[key]?.ref ?: return
        // Never bill the complete perimeter and one of its edges twice.
        val opposite = when (ref.surface) {
            SurveyEstimateContract.SURFACE_WALLS -> SurveyEstimateContract.SURFACE_SINGLE_WALL
            SurveyEstimateContract.SURFACE_SINGLE_WALL -> SurveyEstimateContract.SURFACE_WALLS
            SurveyEstimateContract.SURFACE_SKIRTING -> SurveyEstimateContract.WALL_LENGTH
            SurveyEstimateContract.WALL_LENGTH -> SurveyEstimateContract.SURFACE_SKIRTING
            else -> null
        }
        if (opposite != null) selected.removeAll { k ->
            val other = rowsByKey[k]?.ref
            other?.roomId == ref.roomId && other.surface == opposite
        }
        selected.add(key)
    }

    private fun toggle(key: String) {
        if (!selected.remove(key)) addSelection(key)
        render(scrollTop = false)
    }

    private fun renderSurfacesFooter() {
        val refs = selectedRefs()
        val summary = if (refs.isEmpty()) "Nessuna superficie scelta"
        else "${refs.size} superfici · ${totalText(refs)}"
        footer.addView(label(summary, GeType.BODY_SM, color = Ge360Brand.TextSecondary))
        footer.addView(gePrimaryButton("Scegli il lavoro") {
            chosenWork = null
            workQuery = ""
            workMode = SimplePriceMode.MEASURED_TO_DEFINE
            priceText = ""
            wallHeight = HEIGHT_NONE
            wallHeightText = ""
            screen = SCREEN_WORK
            render()
        }.apply { isEnabled = refs.isNotEmpty() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(GeTouch.COMFORTABLE)).apply {
                topMargin = dp(GeSpace.SM)
            })
        val back = if (addedLines.isEmpty()) "Torna al preventivo"
        else "Torna al preventivo (${addedLines.size} ${if (addedLines.size == 1) "voce" else "voci"})"
        footer.addView(geSecondaryButton(back) { finishWithLines() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(GeTouch.COMFORTABLE)).apply {
                topMargin = dp(GeSpace.XS)
            })
    }

    private fun confirmWalls(room: FloorPlanRoom) {
        AlertDialog.Builder(this)
            .setTitle("Creo le pareti della stanza?")
            .setMessage("«${roomTitle(room)}» è ${fmt(room.length)} × ${fmt(room.width)} m. " +
                "Creo i 4 muri da queste misure, così puoi scegliere una parete alla volta. " +
                "La stanza passa a «Pareti quotate», con le stesse m².")
            .setPositiveButton("Creo i muri") { _, _ -> createWalls(room) }
            .setNegativeButton("Annulla", null)
            .show()
    }

    private fun createWalls(room: FloorPlanRoom) {
        val rows = listOf(
            FloorPlanWall(length = room.length, direction = WallDirections.EAST),
            FloorPlanWall(length = room.width, direction = WallDirections.SOUTH),
            FloorPlanWall(length = room.length, direction = WallDirections.WEST),
            FloorPlanWall(length = room.width, direction = WallDirections.NORTH)
        )
        runCatching { store.replaceWalls(room, rows) }
            .onSuccess { toast("Muri creati: ora puoi sceglierli uno alla volta") }
            .onFailure { toast("Muri non creati: ${it.message ?: "errore"}") }
        render(scrollTop = false)
    }

    // ---------------------------------------------------------------------
    // 3. Lavoro, altezza delle pareti e prezzo
    // ---------------------------------------------------------------------

    private fun renderWork() {
        val refs = effectiveRefs()
        if (refs.isEmpty()) {
            screen = SCREEN_SURFACES
            render()
            return
        }
        header("Scegli il lavoro", "${refs.size} superfici · ${totalText(refs)}")
        body.addView(geSearchInput("Cerca un lavoro, es. autolivellante").apply {
            setText(workQuery)
            doAfterTextChanged {
                workQuery = it?.toString().orEmpty()
                refreshWorkList()
            }
        }, lp(top = GeSpace.SM))
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        listBox = box
        body.addView(box, lp(top = GeSpace.XS))
        refreshWorkList()

        if (refs.any { isWall(it.surface) }) {
            body.addView(label("Altezza delle pareti", GeType.H3, bold = true, color = Ge360Brand.ForestDark),
                lp(top = GeSpace.LG))
            body.addView(label("Vale per le pareti scelte. Porte e finestre non si tolgono dalle m².",
                GeType.BODY_SM, color = Ge360Brand.TextSecondary), lp(top = GeSpace.XS))
            body.addView(pickRow("1,20 m", "Rivestimento basso, es. bagno", selected = wallHeight == HEIGHT_120) {
                wallHeight = HEIGHT_120
                render(scrollTop = false)
            }, lp(top = GeSpace.SM))
            body.addView(pickRow("2,20 m", "Rivestimento alto, es. bagno", selected = wallHeight == HEIGHT_220) {
                wallHeight = HEIGHT_220
                render(scrollTop = false)
            }, lp(top = GeSpace.SM))
            body.addView(pickRow("Fino al soffitto", "Altezza di ogni stanza", selected = wallHeight == HEIGHT_CEILING) {
                wallHeight = HEIGHT_CEILING
                render(scrollTop = false)
            }, lp(top = GeSpace.SM))
            body.addView(pickRow("Altezza personalizzata", "Scrivi l'altezza in metri", selected = wallHeight == HEIGHT_CUSTOM) {
                wallHeight = HEIGHT_CUSTOM
                render(scrollTop = false)
            }, lp(top = GeSpace.SM))
            if (wallHeight == HEIGHT_CUSTOM) {
                body.addView(geInput(
                    hint = "Es. 1,80",
                    inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL,
                    initial = wallHeightText
                ).apply {
                    doAfterTextChanged { wallHeightText = it?.toString().orEmpty() }
                }, lp(top = GeSpace.XS))
            }
        }

        body.addView(label("Come lo fai pagare?", GeType.H3, bold = true, color = Ge360Brand.ForestDark),
            lp(top = GeSpace.LG))
        body.addView(pickRow("Prezzo da definire",
            "Il preventivo resta in bozza finché non metti il prezzo", selected = workMode == SimplePriceMode.MEASURED_TO_DEFINE) {
            workMode = SimplePriceMode.MEASURED_TO_DEFINE
            render(scrollTop = false)
        }, lp(top = GeSpace.SM))
        body.addView(pickRow("A m² (o a metro), con prezzo",
            "Il sistema calcola le quantità dal rilievo; tu metti il prezzo unitario",
            selected = workMode == SimplePriceMode.MEASURED) {
            workMode = SimplePriceMode.MEASURED
            render(scrollTop = false)
        }, lp(top = GeSpace.SM))
        body.addView(pickRow("A corpo, con un prezzo unico",
            "Un solo prezzo per tutte le superfici scelte",
            selected = workMode == SimplePriceMode.LUMP_SUM) {
            workMode = SimplePriceMode.LUMP_SUM
            render(scrollTop = false)
        }, lp(top = GeSpace.SM))

        if (workMode != SimplePriceMode.MEASURED_TO_DEFINE) {
            val isLump = workMode == SimplePriceMode.LUMP_SUM
            body.addView(label(if (isLump) "Prezzo a corpo (€)" else "Prezzo al m² o al metro (€)",
                GeType.BODY_SM, color = Ge360Brand.TextSecondary), lp(top = GeSpace.MD))
            body.addView(geInput(
                hint = if (isLump) "Es. 850" else "Es. 28,00",
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL,
                initial = priceText
            ).apply {
                doAfterTextChanged { priceText = it?.toString().orEmpty() }
            }, lp(top = GeSpace.XS))
        }
        errorLabel = label("", GeType.BODY_SM, color = Ge360Brand.Warning).also {
            body.addView(it, lp(top = GeSpace.SM))
        }

        footer.addView(gePrimaryButton("Aggiungi al preventivo") { addToEstimate() }
            .apply { isEnabled = chosenWork != null },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(GeTouch.COMFORTABLE)))
        footer.addView(geSecondaryButton("Indietro") { goBack() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(GeTouch.COMFORTABLE)).apply {
                topMargin = dp(GeSpace.XS)
            })
    }

    private fun refreshWorkList() {
        val box = listBox ?: return
        box.removeAllViews()
        val matches = StandardWorkCatalog.search(workQuery).take(MAX_WORK_ROWS)
        if (matches.isEmpty()) {
            box.addView(label("Nessun lavoro trovato. Prova un'altra parola.", GeType.BODY_SM,
                color = Ge360Brand.TextSecondary), lp(top = GeSpace.SM))
        }
        matches.forEach { entry ->
            box.addView(pickRow(entry.title, "${entry.group} · ${entry.unit}",
                selected = chosenWork?.code == entry.code) {
                chosenWork = entry
                render(scrollTop = false)
            }, lp(top = GeSpace.SM))
        }
    }

    /**
     * Le superfici con l'altezza scelta: per le pareti la quantita' diventa
     * perimetro (o lunghezza della parete) per altezza, senza togliere porte e finestre.
     */
    private fun effectiveRefs(): List<SurveySurfaceRef> = selectedRefs().map { ref ->
        if (!isWall(ref.surface)) return@map ref
        val h = heightFor(ref.planId, ref.roomId) ?: return@map ref
        val room = store.rooms(ref.planId).firstOrNull { it.ge360Id == ref.roomId } ?: return@map ref
        val length = if (ref.surface == SurveyEstimateContract.SURFACE_SINGLE_WALL) {
            wallsByRoom[ref.roomId].orEmpty().firstOrNull { it.ge360Id == ref.wallId }?.length ?: return@map ref
        } else room.perimeter()
        if (length <= 0.0) return@map ref
        ref.copy(quantity = SurveyEstimateContract.round2(length * h), heightM = h)
    }

    private fun heightFor(planId: String, roomId: String): Double? {
        val room = store.rooms(planId).firstOrNull { it.ge360Id == roomId }
        return when (wallHeight) {
            HEIGHT_120 -> 1.20
            HEIGHT_220 -> 2.20
            HEIGHT_CEILING -> room?.height?.takeIf { it > 0.0 }
            HEIGHT_CUSTOM -> SimpleEstimatePricing.parseNumber(wallHeightText)?.takeIf { it > 0.0 && it <= MAX_WALL_HEIGHT }
            else -> null
        }
    }

    private fun addToEstimate() {
        val work = chosenWork ?: return showError("Scegli prima il lavoro")
        val refs = effectiveRefs()
        if (refs.isEmpty()) return showError("Scegli almeno una superficie")
        if (refs.any { isWall(it.surface) } && wallHeight == HEIGHT_NONE) {
            return showError("Scegli l'altezza delle pareti")
        }
        if (refs.any { isWall(it.surface) && it.heightM <= 0.0 }) {
            return showError("Inserisci un'altezza valida, da 0 a $MAX_WALL_HEIGHT m")
        }
        val price = if (workMode == SimplePriceMode.MEASURED_TO_DEFINE) null
        else SimpleEstimatePricing.parseNumber(priceText)
        if (workMode != SimplePriceMode.MEASURED_TO_DEFINE && (price == null || price <= 0.0)) {
            return showError(if (workMode == SimplePriceMode.LUMP_SUM) "Inserisci il prezzo a corpo"
            else "Inserisci il prezzo al m², oppure scegli «Prezzo da definire»")
        }
        val lines = SurveyLineBuilder.build(refs, work.code, work.title, workMode, price)
        if (lines.isEmpty() || lines.any { !it.valid() }) return showError("Controlla superfici e prezzo")
        addedLines += lines
        selected.clear()
        chosenWork = null
        workMode = SimplePriceMode.MEASURED_TO_DEFINE
        priceText = ""
        wallHeight = HEIGHT_NONE
        wallHeightText = ""
        screen = SCREEN_SURFACES
        toast(if (lines.size == 1) "Aggiunto: ${work.title}" else "Aggiunte ${lines.size} voci: ${work.title}")
        render()
    }

    private fun showError(message: String) {
        val target = errorLabel
        if (target != null) {
            target.text = message
            target.visibility = View.VISIBLE
        } else toast(message)
    }

    // ---------------------------------------------------------------------
    // Helper
    // ---------------------------------------------------------------------

    private fun selectedRefs(): List<SurveySurfaceRef> = selected.mapNotNull { rowsByKey[it]?.ref }

    private fun isWall(surface: String): Boolean =
        surface == SurveyEstimateContract.SURFACE_WALLS || surface == SurveyEstimateContract.SURFACE_SINGLE_WALL

    private fun totalText(refs: List<SurveySurfaceRef>): String {
        val area = refs.filter { it.unit == SurveyEstimateContract.UNIT_AREA }.sumOf { it.quantity }
        val length = refs.filter { it.unit == SurveyEstimateContract.UNIT_LENGTH }.sumOf { it.quantity }
        return listOfNotNull(
            area.takeIf { it > 0.0 }?.let { "${fmt(it)} m²" },
            length.takeIf { it > 0.0 }?.let { "${fmt(it)} ml" }
        ).joinToString(" · ")
    }

    private fun roomTitle(room: FloorPlanRoom): String = room.name.ifBlank { "Stanza" }

    private fun keyOf(roomId: String, surface: String, wallId: String): String = "$roomId|$surface|$wallId"

    private fun header(title: String, subtitle: String) {
        body.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(label("‹", 30f, bold = true, color = Ge360Brand.ForestDark).apply {
                gravity = Gravity.CENTER
                contentDescription = "Indietro"
                isClickable = true
                isFocusable = true
                setOnClickListener { goBack() }
            }, LinearLayout.LayoutParams(dp(GeTouch.MINIMUM), dp(GeTouch.MINIMUM)))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(label(title, GeType.H2, bold = true, color = Ge360Brand.ForestDark).apply { maxLines = 2 })
                if (subtitle.isNotBlank()) {
                    addView(label(subtitle, GeType.BODY_SM, color = Ge360Brand.TextSecondary).apply { maxLines = 3 })
                }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(GeSpace.XS)
            })
        })
    }

    private fun label(value: String, size: Float = GeType.BODY, bold: Boolean = false,
                      color: Int = Ge360Brand.Text): TextView = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun lp(top: Int = 0, height: Int = ViewGroup.LayoutParams.WRAP_CONTENT) =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height).apply { topMargin = dp(top) }

    /** Una riga a scelta: titolo, dettaglio e segno di selezione. */
    private fun pickRow(title: String, detail: String, selected: Boolean = false, enabled: Boolean = true,
                        warning: Boolean = false, indicator: String = if (selected) "✓" else "›",
                        onTap: () -> Unit): View {
        val card = MaterialCardView(this)
        card.applyGe360Card(
            fill = Ge360Brand.Surface,
            stroke = if (selected) Ge360Brand.PrimaryDark else Ge360Brand.Border,
            radiusDp = GeRadius.CONTROL
        )
        card.strokeWidth = dp(if (selected) 2 else 1)
        card.isClickable = enabled
        card.isFocusable = enabled
        card.contentDescription = if (detail.isBlank()) title else "$title. $detail"
        if (enabled) card.setOnClickListener { onTap() }
        card.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(GeTouch.COMFORTABLE)
            setPadding(dp(14), dp(10), dp(12), dp(10))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(label(title, GeType.H3, bold = true,
                    color = if (enabled) Ge360Brand.Text else Ge360Brand.TextSecondary))
                if (detail.isNotBlank()) {
                    addView(label(detail, GeType.BODY_SM, bold = selected && enabled, color = when {
                        warning -> Ge360Brand.Warning
                        selected -> Ge360Brand.Accent
                        else -> Ge360Brand.TextSecondary
                    }))
                }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (enabled) {
                addView(label(indicator, 18f, bold = true,
                    color = if (selected) Ge360Brand.OnPrimary else Ge360Brand.PrimaryDark).apply {
                    gravity = Gravity.CENTER
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginStart = dp(10) })
            }
        })
        return card
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    private companion object {
        const val SCREEN_PLANS = 0
        const val SCREEN_SURFACES = 1
        const val SCREEN_WORK = 2
        const val MAX_WORK_ROWS = 60
        const val PLAN_HEIGHT_DP = 300
        const val MAX_WALL_HEIGHT = 4.0

        const val HEIGHT_NONE = 0
        const val HEIGHT_120 = 1
        const val HEIGHT_220 = 2
        const val HEIGHT_CEILING = 3
        const val HEIGHT_CUSTOM = 4

        val PLAN_MODES = listOf(
            SurveyEstimateContract.SURFACE_FLOOR to "Pavimenti",
            SurveyEstimateContract.SURFACE_CEILING to "Soffitti",
            SurveyEstimateContract.SURFACE_WALLS to "Muri",
            SurveyEstimateContract.SURFACE_SKIRTING to "Bordi · ml"
        )
    }
}
