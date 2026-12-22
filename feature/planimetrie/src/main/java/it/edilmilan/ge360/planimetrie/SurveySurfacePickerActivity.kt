package it.edilmilan.ge360.planimetrie

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.RectF
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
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
import it.edilmilan.ge360.core.common.ui.geFilterRow
import it.edilmilan.ge360.core.common.ui.dp
import it.edilmilan.ge360.core.common.ui.geInput
import it.edilmilan.ge360.core.common.ui.gePrimaryButton
import it.edilmilan.ge360.core.common.ui.geSearchInput
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import it.edilmilan.ge360.preventivi.LumpPriceCheck
import it.edilmilan.ge360.preventivi.RoomLump
import it.edilmilan.ge360.preventivi.RoomLumpConfigurator
import it.edilmilan.ge360.preventivi.SimpleEstimatePricing
import it.edilmilan.ge360.preventivi.SimplePriceMode
import it.edilmilan.ge360.preventivi.StandardWorkCatalog
import it.edilmilan.ge360.preventivi.StandardWorkEntry
import it.edilmilan.ge360.preventivi.SurveyEstimateContract
import it.edilmilan.ge360.preventivi.SurveyEstimateLine
import it.edilmilan.ge360.preventivi.SurveyLineBuilder
import it.edilmilan.ge360.preventivi.SurveySurfaceRef
import it.edilmilan.ge360.preventivi.SurfaceWorkRules
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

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
    /** Figma "RL·1": piu' lavori sulle stesse superfici, ognuno con il suo prezzo. */
    private class Pick(val entry: StandardWorkEntry, var lump: Boolean, var priceText: String)
    private val chosenWorks = linkedMapOf<String, Pick>()
    /** Un prezzo solo per tutti i lavori scelti, invece di uno per lavoro. L'ultima scelta si ricorda. */
    private var singlePrice = false
    private var singlePriceText = ""
    private var services = RoomLump.Spec()
    /** Il listino, letto una volta: serve a precompilare e al controllo del prezzo a corpo. */
    private val priceList: List<it.edilmilan.ge360.preventivi.PriceEntry> by lazy {
        runCatching {
            it.edilmilan.ge360.preventivi.EstimateStore(applicationContext).use { store -> store.priceList() }
        }.getOrDefault(emptyList())
    }
    private val listPrices: Map<String, Double> by lazy {
        priceList.mapNotNull { p -> p.suggestedPrice?.takeIf { it > 0.0 }?.let { p.code to it } }.toMap()
    }
    private var priceCheckBox: LinearLayout? = null
    private var wallHeight = HEIGHT_NONE
    private var wallHeightText = ""

    /** Una riga selezionabile: una superficie misurata, oppure la creazione dei muri. */
    private data class RoomRow(
        val key: String,
        val title: String,
        val detail: String,
        val ref: SurveySurfaceRef?,
        val problem: String? = null,
        val makeWallsFor: FloorPlanRoom? = null,
        val pickSidesFor: FloorPlanRoom? = null
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = FloorPlanStore(applicationContext)
        singlePrice = runCatching { priceMemory().getBoolean(KEY_SINGLE_PRICE, false) }.getOrDefault(false)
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
            if (preferred != null) hasManyPlans = false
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
            // Rounded top like a bottom sheet: the selection lives here, under the thumb.
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Ge360Brand.Surface)
                val r = dp(GeRadius.CARD).toFloat()
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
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
        priceCheckBox = null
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
        if (rooms.isEmpty()) {
            body.addView(label("Questo rilievo non ha stanze.", GeType.BODY, color = Ge360Brand.TextSecondary),
                lp(top = GeSpace.MD))
        } else {
            body.addView(modeChips(), lp(top = GeSpace.SM))
            body.addView(planView(rooms), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(PLAN_HEIGHT_DP))
                .apply { topMargin = dp(GeSpace.SM) })
            body.addView(label("Tocca una superficie sulla pianta, oppure scegli dall'elenco qui sotto.",
                GeType.BODY_SM, color = Ge360Brand.TextSecondary), lp(top = GeSpace.XS))
        }
        rooms.forEach { room -> renderRoom(current, room) }
        renderSurfacesFooter()
    }

    /** Pavimenti / Soffitti / Muri / ...: the same pills used in the rest of the app. */
    private fun modeChips(): View {
        val titles = PLAN_MODES.map { it.second }
        val current = PLAN_MODES.firstOrNull { it.first == planMode }?.second ?: titles.first()
        return geFilterRow(titles, current) { title ->
            val surface = PLAN_MODES.firstOrNull { it.second == title }?.first ?: return@geFilterRow
            if (surface != planMode) {
                planMode = surface
                render(scrollTop = false)
            }
        }
    }

    private fun planView(rooms: List<FloorPlanRoom>): PlanSurfaceView =
        PlanSurfaceView(this).apply {
            setBackgroundColor(Ge360Brand.Surface)
            this.rooms = rooms
            this.walls = wallsByRoom
            this.mode = planMode
            this.isRoomHighlighted = { room ->
                keyOf(room.ge360Id, planSurface(), "") in selected
            }
            this.isEdgeHighlighted = { wall ->
                keyOf(wall.roomId, SurveyEstimateContract.SURFACE_SINGLE_WALL, wall.ge360Id) in selected
            }
            this.onPick = { room, wall -> pickOnPlan(room, wall) }
        }

    /** La superficie che la modalità della pianta sceglie, quando si tocca una stanza. */
    private fun planSurface(): String = planMode

    private fun pickOnPlan(room: FloorPlanRoom, wall: FloorPlanWall?) {
        val current = plan ?: return
        val surface = when {
            planMode == SurveyEstimateContract.SURFACE_WALLS && wall != null -> SurveyEstimateContract.SURFACE_SINGLE_WALL
            else -> planMode
        }
        if (isOutdoor(room)) {
            OutdoorRooms.refusal(surface)?.let { toast(it); return }
            if (wall != null && OutdoorRooms.isOpen(wall.note)) {
                toast("Questo lato non è un muro: cambialo in «Quali lati sono muri?»"); return
            }
        }
        val wallId = if (surface == SurveyEstimateContract.SURFACE_SINGLE_WALL) wall?.ge360Id.orEmpty() else ""
        val row = surfaceRow(current, room, wallsByRoom[room.ge360Id].orEmpty(), surface, wallId, "")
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
        val outdoor = isOutdoor(room)
        rows += surfaceRow(current, room, walls, SurveyEstimateContract.SURFACE_FLOOR, "", "Pavimento")
        // Terrazza: niente soffitto e niente "tutte le pareti", i muri si scelgono uno alla volta.
        if (!outdoor) {
            rows += surfaceRow(current, room, walls, SurveyEstimateContract.SURFACE_CEILING, "", "Soffitto")
            rows += surfaceRow(current, room, walls, SurveyEstimateContract.SURFACE_WALLS, "", "Pareti della stanza")
        }
        rows += surfaceRow(current, room, walls, SurveyEstimateContract.SURFACE_SKIRTING, "", "Battiscopa")
        walls.forEachIndexed { index, wall ->
            if (outdoor && OutdoorRooms.isOpen(wall.note)) return@forEachIndexed
            val name = if (outdoor) "Muro ${index + 1}" else "Parete ${index + 1}"
            rows += surfaceRow(current, room, walls, SurveyEstimateContract.SURFACE_SINGLE_WALL, wall.ge360Id, name, name)
        }
        if (outdoor && walls.isNotEmpty()) {
            val open = walls.count { OutdoorRooms.isOpen(it.note) }
            rows += RoomRow(
                key = keyOf(room.ge360Id, "LATI", ""),
                title = "Quali lati sono muri?",
                detail = "${walls.size - open} muri · $open lati con ringhiera o parapetto",
                ref = null,
                pickSidesFor = room
            )
        }
        if (walls.isEmpty() && room.mode == FloorPlanRoomModes.RECTANGULAR && room.length > 0.0 && room.width > 0.0) {
            rows += RoomRow(
                key = keyOf(room.ge360Id, "CREA_MURI", ""),
                title = if (outdoor) "Scegli i muri della terrazza" else "Scegli le pareti una per una",
                detail = if (outdoor) "Crea i 4 lati, poi scegli solo quelli che sono muri"
                    else "Crea i 4 muri dalle misure della stanza",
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
            val (quantity, fingerprint) = if (surface == SurveyEstimateContract.SURFACE_SKIRTING && isOutdoor(room)) {
                // Terrazza: battiscopa solo lungo i muri, non lungo la ringhiera.
                require(walls.isNotEmpty()) { "prima scegli i muri della terrazza" }
                val length = OutdoorRooms.skirtingLength(walls.map { it.length to OutdoorRooms.isOpen(it.note) })
                require(length > 0.0) { "nessun lato è un muro" }
                length to PlanGeometryQuantitiesV2.fingerprint(room, walls)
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
        val enabled = row.ref != null || row.makeWallsFor != null || row.pickSidesFor != null
        val isSelected = row.key in selected
        val onTap: () -> Unit = {
            val rooms = row.makeWallsFor
            val sides = row.pickSidesFor
            when {
                rooms != null -> confirmWalls(rooms)
                sides != null -> pickSides(sides)
                else -> toggle(row.key)
            }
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

    private fun toggle(key: String) {
        if (!selected.add(key)) selected.remove(key)
        render(scrollTop = false)
    }

    private fun renderSurfacesFooter() {
        val refs = selectedRefs()
        val summary = when (refs.size) {
            0 -> "Nessuna superficie scelta"
            1 -> "1 superficie · ${totalText(refs)}"
            else -> "${refs.size} superfici · ${totalText(refs)}"
        }
        footer.addView(label(summary, GeType.H3, bold = refs.isNotEmpty(),
            color = if (refs.isEmpty()) Ge360Brand.TextSecondary else Ge360Brand.Text))
        if (refs.isNotEmpty()) {
            // Which surfaces, in words: the plan above may have scrolled away.
            val names = refs.map { ref ->
                listOf(ref.roomLabel, surfaceTitle(ref.surface), ref.wallLabel).filter { it.isNotBlank() }.distinct().joinToString(" ")
            }
            val shown = names.take(3).joinToString(" · ") + if (names.size > 3) " · +${names.size - 3}" else ""
            footer.addView(label(shown, GeType.BODY_SM, color = Ge360Brand.TextSecondary).apply { maxLines = 2 })
        }
        footer.addView(gePrimaryButton("Scegli i lavori") {
            chosenWorks.clear()
            workQuery = ""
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
            .setTitle(if (isOutdoor(room)) "Creo i lati della terrazza?" else "Creo le pareti della stanza?")
            .setMessage("«${roomTitle(room)}» è ${fmt(room.length)} × ${fmt(room.width)} m. " +
                (if (isOutdoor(room)) "Creo i 4 lati da queste misure: poi scegli solo i lati che sono muri, " +
                    "non quelli con la ringhiera o il parapetto. "
                else "Creo i 4 muri da queste misure, così puoi scegliere una parete alla volta. ") +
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
            .onSuccess {
                toast("Muri creati: ora puoi sceglierli uno alla volta")
                if (isOutdoor(room)) { render(scrollTop = false); pickSides(room); return }
            }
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
        header("Scegli i lavori", "${refs.size} superfici · ${totalText(refs)}")
        body.addView(label(if (singlePrice) "Spunta tutti i lavori da fare su queste superfici: vanno in una voce sola, con un prezzo unico."
            else "Spunta tutti i lavori da fare su queste superfici: ognuno diventa una voce, con la quantità calcolata dal rilievo.", GeType.BODY_SM, color = Ge360Brand.TextSecondary), lp(top = GeSpace.XS))

        if (refs.any { isWall(it.surface) }) {
            body.addView(label("Altezza delle pareti", GeType.H3, bold = true, color = Ge360Brand.ForestDark),
                lp(top = GeSpace.LG))
            body.addView(label("Vale per le pareti scelte. Porte e finestre non si tolgono dalle m².",
                GeType.BODY_SM, color = Ge360Brand.TextSecondary), lp(top = GeSpace.XS))
            body.addView(geFilterRow(listOf("1,20 m", "2,20 m", "Fino al soffitto", "Altra"), when (wallHeight) {
                HEIGHT_120 -> "1,20 m"; HEIGHT_220 -> "2,20 m"; HEIGHT_CEILING -> "Fino al soffitto"
                HEIGHT_CUSTOM -> "Altra"; else -> ""
            }) { choice ->
                wallHeight = when (choice) { "1,20 m" -> HEIGHT_120; "2,20 m" -> HEIGHT_220; "Fino al soffitto" -> HEIGHT_CEILING; else -> HEIGHT_CUSTOM }
                render(scrollTop = false)
            }, lp(top = GeSpace.SM))
            if (wallHeight == HEIGHT_CUSTOM) {
                body.addView(geInput(
                    hint = "Es. 1,80",
                    inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL,
                    initial = wallHeightText
                ).apply {
                    doAfterTextChanged { wallHeightText = it?.toString().orEmpty(); updateWorkFooter() }
                }, lp(top = GeSpace.XS))
            }
        }

        body.addView(label("Come ti fai pagare", GeType.H3, bold = true, color = Ge360Brand.ForestDark), lp(top = GeSpace.LG))
        body.addView(geFilterRow(listOf(PRICE_SINGLE, PRICE_EACH), if (singlePrice) PRICE_SINGLE else PRICE_EACH) {
            singlePrice = it == PRICE_SINGLE
            runCatching { priceMemory().edit().putBoolean(KEY_SINGLE_PRICE, singlePrice).apply() }
            render(scrollTop = false)
        }, lp(top = GeSpace.XS))
        if (singlePrice) {
            RoomLumpConfigurator.addServiceSwitches(body, { services }) { services = it; updateWorkFooter() }
            body.addView(label("Prezzo a corpo per tutti i lavori", GeType.BODY_SM, bold = true,
                color = Ge360Brand.TextSecondary), lp(top = GeSpace.SM))
            body.addView(geInput(hint = "€ · puoi metterlo dopo", inputType = InputType.TYPE_CLASS_NUMBER or
                InputType.TYPE_NUMBER_FLAG_DECIMAL, initial = singlePriceText).apply {
                contentDescription = "Prezzo unico a corpo"
                doAfterTextChanged { singlePriceText = it?.toString().orEmpty(); updateWorkFooter() }
            }, lp(top = GeSpace.XS))
            val check = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            priceCheckBox = check
            body.addView(check, lp(top = GeSpace.SM))
        }

        // I lavori gia' spuntati, in cima, con il loro prezzo.
        if (chosenWorks.isNotEmpty()) {
            body.addView(label("Lavori scelti", GeType.H3, bold = true, color = Ge360Brand.ForestDark), lp(top = GeSpace.LG))
            chosenWorks.values.forEach { pick -> body.addView(chosenRow(pick, refs), lp(top = GeSpace.SM)) }
        }

        body.addView(label("Aggiungi lavori", GeType.H3, bold = true, color = Ge360Brand.ForestDark), lp(top = GeSpace.LG))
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

        errorLabel = label("", GeType.BODY_SM, color = Ge360Brand.Warning).also {
            body.addView(it, lp(top = GeSpace.SM))
        }
        updateWorkFooter()
    }

    /** Barra in basso: quanti lavori e il totale di quelli con prezzo. */
    private fun updateWorkFooter() {
        if (screen != SCREEN_WORK) return
        footer.removeAllViews()
        val refs = effectiveRefs()
        // Solo per Milan: quanto verrebbe con il listino, sulle superfici del rilievo.
        priceCheckBox?.let { box ->
            if (chosenWorks.isEmpty()) box.removeAllViews()
            else RoomLumpConfigurator.showPriceCheck(box, LumpPriceCheck.check(
                services.copy(works = chosenWorks.values.map { RoomLump.Work(it.entry.code, it.entry.title) }),
                priceList, refs, SimpleEstimatePricing.parseNumber(singlePriceText)))
        }
        val known = if (singlePrice) SimpleEstimatePricing.parseNumber(singlePriceText) ?: 0.0
            else chosenWorks.values.sumOf { pick -> lineTotal(pick, refs) ?: 0.0 }
        if (chosenWorks.isNotEmpty()) footer.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(label(if (chosenWorks.size == 1) "1 lavoro" else "${chosenWorks.size} lavori", GeType.BODY, bold = true),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(label(euro(known), GeType.BODY, bold = true, color = Ge360Brand.Accent))
        }, lp(top = 0))
        val n = chosenWorks.size
        footer.addView(gePrimaryButton(when (n) { 0 -> "Spunta almeno un lavoro"; 1 -> "Aggiungi 1 voce al preventivo"
            else -> if (singlePrice) "Aggiungi $n lavori a corpo" else "Aggiungi $n lavori al preventivo" }) { addToEstimate() }
            .apply { isEnabled = n > 0 },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(GeTouch.COMFORTABLE)).apply { topMargin = dp(GeSpace.XS) })
        footer.addView(geSecondaryButton("Indietro") { goBack() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(GeTouch.COMFORTABLE)).apply {
                topMargin = dp(GeSpace.XS)
            })
    }

    private fun priceMemory() = getSharedPreferences("ge360_survey_picker", MODE_PRIVATE)
    private fun euro(v: Double): String = java.text.NumberFormat.getCurrencyInstance(java.util.Locale.ITALY).format(v)
    private fun num(v: Double): String = SurveyEstimateContract.round2(v).let {
        if (it % 1.0 == 0.0) it.toInt().toString() else String.format(java.util.Locale.ITALY, "%.2f", it)
    }

    /** Quantita' delle superfici per unita' (m², m), come le conta il preventivo. */
    private fun quantityText(refs: List<SurveySurfaceRef>): String =
        refs.groupBy { it.unit }.entries.joinToString(" + ") { (unit, g) -> num(g.sumOf { it.quantity }) + " " + unit }

    /** Totale di un lavoro scelto, se il prezzo c'e'. */
    private fun lineTotal(pick: Pick, all: List<SurveySurfaceRef>): Double? {
        val price = SimpleEstimatePricing.parseNumber(pick.priceText)?.takeIf { it > 0.0 } ?: return null
        val refs = refsFor(pick, all)
        return if (pick.lump) price else SurveyEstimateContract.round2(refs.sumOf { it.quantity } * price)
    }

    /** Solo le superfici su cui il lavoro si fa: le piastrelle non vanno sul soffitto. */
    private fun refsFor(pick: Pick, all: List<SurveySurfaceRef>): List<SurveySurfaceRef> =
        SurfaceWorkRules.refsFor(pick.entry.code, pick.entry.title, all) { it.surface }

    /** Riga di un lavoro scelto: spunta, quantita' × prezzo, a m²/a corpo, prezzo da scrivere. */
    private fun chosenRow(pick: Pick, all: List<SurveySurfaceRef>): View {
        val refs = refsFor(pick, all)
        val card = MaterialCardView(this)
        card.applyGe360Card(fill = Ge360Brand.PrimarySoft, stroke = Ge360Brand.Primary, radiusDp = GeRadius.ROW)
        card.strokeWidth = dp(1) + dp(1) / 2
        val inner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(GeSpace.MD + 2), dp(GeSpace.MD), dp(GeSpace.MD + 2), dp(GeSpace.MD))
        }
        val totalLabel = label("", GeType.BODY, bold = true, color = Ge360Brand.Accent)
        val detail = label("", GeType.CAPTION, color = Ge360Brand.TextSecondary)
        fun refresh() {
            if (singlePrice) {
                detail.text = quantityText(refs) + " · compreso nel prezzo unico"
                totalLabel.text = ""
                return
            }
            val total = lineTotal(pick, all)
            detail.text = if (pick.lump) (if (SurfaceWorkRules.isService(pick.entry.code, pick.entry.title))
                    "Servizio a corpo · compreso o con il suo prezzo" else "A corpo · un prezzo per tutte le superfici")
                else quantityText(refs) + " × " + (SimpleEstimatePricing.parseNumber(pick.priceText)?.takeIf { it > 0.0 }
                    ?.let { euro(it) } ?: "prezzo da mettere")
            totalLabel.text = total?.let { euro(it) } ?: "—"
        }
        inner.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(label("✓", GeType.H3, bold = true, color = Ge360Brand.OnPrimaryFill).apply {
                gravity = Gravity.CENTER
                background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = dp(GeSpace.SM).toFloat(); setColor(Ge360Brand.Primary)
                }
                contentDescription = "Togli ${pick.entry.title}"
                isClickable = true
                setOnClickListener { chosenWorks.remove(pick.entry.code); render(scrollTop = false) }
            }, LinearLayout.LayoutParams(dp(GeSpace.XL + 2), dp(GeSpace.XL + 2)).apply { marginEnd = dp(GeSpace.MD) })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(label(pick.entry.title, GeType.BODY, bold = true))
                addView(detail)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(totalLabel)
        })
        if (!singlePrice) inner.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(geFilterRow(listOf("A misura", "A corpo"), if (pick.lump) "A corpo" else "A misura") {
                pick.lump = it == "A corpo"; refresh(); updateWorkFooter()
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(geInput(hint = "€", inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL,
                initial = pick.priceText).apply {
                contentDescription = "Prezzo di ${pick.entry.title}"
                doAfterTextChanged { pick.priceText = it?.toString().orEmpty(); refresh(); updateWorkFooter() }
            }, LinearLayout.LayoutParams(dp(GeTouch.COMFORTABLE * 2), ViewGroup.LayoutParams.WRAP_CONTENT))
        }, lp(top = GeSpace.SM))
        refresh()
        card.addView(inner)
        return card
    }

    private fun refreshWorkList() {
        val box = listBox ?: return
        box.removeAllViews()
        val kinds = effectiveRefs().mapNotNull { SurfaceWorkRules.kindOf(it.surface) }.toSet()
        val matches = StandardWorkCatalog.search(workQuery)
            .filter { !singlePrice || RoomLump.offerable(it.code) }
            .filter { it.code !in chosenWorks && SurfaceWorkRules.fits(it.code, it.title, kinds) }
            .take(MAX_WORK_ROWS)
        if (matches.isEmpty()) {
            box.addView(label("Nessun lavoro trovato per queste superfici. Prova un'altra parola.", GeType.BODY_SM,
                color = Ge360Brand.TextSecondary), lp(top = GeSpace.SM))
        }
        // Con superfici diverse insieme, i lavori si dividono: per il pavimento, per le pareti...
        val grouped = matches.groupBy { SurfaceWorkRules.groupFor(it.code, it.title, kinds) }.toSortedMap()
        val showHeadings = grouped.size > 1
        grouped.forEach { (kind, entries) ->
            if (showHeadings) box.addView(label(kind.heading, GeType.BODY_SM, bold = true, color = Ge360Brand.ForestDark),
                lp(top = GeSpace.MD))
            entries.forEach { entry -> addWorkRow(box, entry) }
        }
    }

    private fun addWorkRow(box: LinearLayout, entry: StandardWorkEntry) {
        run {
            val listPrice = listPrices[entry.code]
            box.addView(pickRow(entry.title, it.edilmilan.ge360.preventivi.WorkDescriptions.short(entry.code, entry.title)
                .ifBlank { entry.group } + " · ${entry.unit}" +
                (listPrice?.let { " · listino ${euro(it)}" } ?: ""), indicator = "+") {
                chosenWorks[entry.code] = Pick(entry, lump = SurfaceWorkRules.isService(entry.code, entry.title) ||
                    entry.unit.lowercase().let { it == "corpo" || it == "a corpo" || it == "forfait" },
                    priceText = listPrice?.let { num(it) }.orEmpty())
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
        if (chosenWorks.isEmpty()) return showError("Spunta almeno un lavoro")
        val refs = effectiveRefs()
        if (refs.isEmpty()) return showError("Scegli almeno una superficie")
        if (refs.any { isWall(it.surface) } && wallHeight == HEIGHT_NONE) {
            return showError("Scegli l'altezza delle pareti")
        }
        if (refs.any { isWall(it.surface) && it.heightM <= 0.0 }) {
            return showError("Inserisci un'altezza valida, da 0 a $MAX_WALL_HEIGHT m")
        }
        val lines = mutableListOf<SurveyEstimateLine>()
        if (singlePrice) {
            val price = SimpleEstimatePricing.parseNumber(singlePriceText)
            if (singlePriceText.isNotBlank() && price == null) return showError("Prezzo non valido: correggilo o lascialo vuoto")
            chosenWorks.values.firstOrNull { refsFor(it, refs).isEmpty() }
                ?.let { return showError("${it.entry.title}: non si fa sulle superfici scelte") }
            val spec = services.copy(works = chosenWorks.values.map { RoomLump.Work(it.entry.code, it.entry.title) })
            val line = SurveyLineBuilder.buildLump(refs, spec, price)
            if (!line.valid()) return showError("Spunta almeno un lavoro, oltre ad allestimento e smaltimento")
            lines += line
        } else for (pick in chosenWorks.values) {
            val price = SimpleEstimatePricing.parseNumber(pick.priceText)?.takeIf { it > 0.0 }
            if (pick.lump && price == null) return showError("${pick.entry.title}: a corpo serve il prezzo")
            val mode = when {
                pick.lump -> SimplePriceMode.LUMP_SUM
                price == null -> SimplePriceMode.MEASURED_TO_DEFINE
                else -> SimplePriceMode.MEASURED
            }
            val workRefs = refsFor(pick, refs)
            if (workRefs.isEmpty()) return showError("${pick.entry.title}: non si fa sulle superfici scelte")
            val built = SurveyLineBuilder.build(workRefs, pick.entry.code, pick.entry.title, mode, price)
            if (built.isEmpty() || built.any { !it.valid() }) return showError("Controlla superfici e prezzo di ${pick.entry.title}")
            lines += built
        }
        addedLines += lines
        val count = chosenWorks.size
        selected.clear()
        chosenWorks.clear()
        singlePriceText = ""
        services = RoomLump.Spec()
        wallHeight = HEIGHT_NONE
        wallHeightText = ""
        screen = SCREEN_SURFACES
        toast(if (count == 1) "Aggiunto 1 lavoro" else if (singlePrice) "Aggiunti $count lavori in una voce a corpo" else "Aggiunti $count lavori · ${lines.size} voci")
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
    // Pianta 2D
    // ---------------------------------------------------------------------

    /**
     * Disegna le stanze del rilievo. Un tocco su una stanza sceglie la superficie
     * della modalità attiva; in «Muri», un tocco vicino a un bordo sceglie quella parete.
     * Le pareti si associano al bordo dalla loro direzione: vale per stanze rettangolari.
     */
    private inner class PlanSurfaceView(context: Context) : View(context) {
        var rooms: List<FloorPlanRoom> = emptyList()
        var walls: Map<String, List<FloorPlanWall>> = emptyMap()
        var mode: String = SurveyEstimateContract.SURFACE_FLOOR
        var isRoomHighlighted: (FloorPlanRoom) -> Boolean = { false }
        var isEdgeHighlighted: (FloorPlanWall) -> Boolean = { false }
        var onPick: ((FloorPlanRoom, FloorPlanWall?) -> Unit)? = null

        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Ge360Brand.Text; style = Paint.Style.STROKE; strokeWidth = dp(2).toFloat()
        }
        private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Ge360Brand.TextSecondary; style = Paint.Style.STROKE; strokeWidth = dp(3).toFloat()
        }
        private val edgeOn = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Ge360Brand.Accent; style = Paint.Style.STROKE; strokeWidth = dp(6).toFloat()
        }
        private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Ge360Brand.Text; textSize = dp(13).toFloat(); textAlign = Paint.Align.CENTER
            typeface = Typeface.DEFAULT_BOLD
        }

        private var minX = 0.0
        private var minY = 0.0
        private var scale = 1f
        private var offX = 0f
        private var offY = 0f
        private val pad = dp(12).toFloat()

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (rooms.isEmpty()) return
            minX = rooms.minOf { it.drawX }
            minY = rooms.minOf { it.drawY }
            val maxX = rooms.maxOf { it.drawX + it.footprintWidth() }
            val maxY = rooms.maxOf { it.drawY + it.footprintHeight() }
            val worldW = max(maxX - minX, 1.0)
            val worldH = max(maxY - minY, 1.0)
            scale = min((width - 2 * pad) / worldW.toFloat(), (height - 2 * pad) / worldH.toFloat())
            offX = pad + (width - 2 * pad - worldW.toFloat() * scale) / 2f
            offY = pad + (height - 2 * pad - worldH.toFloat() * scale) / 2f

            rooms.forEach { room ->
                val r = roomRect(room)
                fill.color = if (isRoomHighlighted(room)) Ge360Brand.Accent else Ge360Brand.SurfaceWarm
                fill.alpha = if (isRoomHighlighted(room)) 110 else 255
                canvas.drawRect(r, fill)
                canvas.drawRect(r, outline)
                canvas.drawText(room.name.ifBlank { "Stanza" }, r.centerX(), r.centerY(), label)
                if (mode == SurveyEstimateContract.SURFACE_WALLS) {
                    walls[room.ge360Id].orEmpty().forEach { wall ->
                        val seg = edgeSegment(room, wall.direction) ?: return@forEach
                        canvas.drawLine(seg[0], seg[1], seg[2], seg[3],
                            if (isEdgeHighlighted(wall)) edgeOn else edge)
                    }
                }
            }
        }

        private fun roomRect(room: FloorPlanRoom): RectF {
            val left = offX + (room.drawX - minX).toFloat() * scale
            val top = offY + (room.drawY - minY).toFloat() * scale
            return RectF(left, top, left + room.footprintWidth().toFloat() * scale,
                top + room.footprintHeight().toFloat() * scale)
        }

        /** Il bordo della stanza corrispondente alla direzione del muro, in pixel. */
        private fun edgeSegment(room: FloorPlanRoom, direction: Int): FloatArray? {
            val r = roomRect(room)
            return when (direction) {
                WallDirections.EAST -> floatArrayOf(r.right, r.top, r.right, r.bottom)
                WallDirections.SOUTH -> floatArrayOf(r.left, r.bottom, r.right, r.bottom)
                WallDirections.WEST -> floatArrayOf(r.left, r.top, r.left, r.bottom)
                WallDirections.NORTH -> floatArrayOf(r.left, r.top, r.right, r.top)
                else -> null
            }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.action != MotionEvent.ACTION_UP) return event.action == MotionEvent.ACTION_DOWN
            performClick()
            val x = event.x
            val y = event.y
            val room = rooms.firstOrNull { roomRect(it).contains(x, y) } ?: return true
            val wall = if (mode == SurveyEstimateContract.SURFACE_WALLS) nearestWall(room, x, y) else null
            onPick?.invoke(room, wall)
            return true
        }

        override fun performClick(): Boolean = super.performClick()

        private fun nearestWall(room: FloorPlanRoom, x: Float, y: Float): FloorPlanWall? {
            val threshold = dp(22).toFloat()
            return walls[room.ge360Id].orEmpty()
                .mapNotNull { wall ->
                    val seg = edgeSegment(room, wall.direction) ?: return@mapNotNull null
                    distanceToSegment(x, y, seg) to wall
                }
                .filter { it.first <= threshold }
                .minByOrNull { it.first }
                ?.second
        }

        private fun distanceToSegment(px: Float, py: Float, s: FloatArray): Float {
            val dx = s[2] - s[0]
            val dy = s[3] - s[1]
            val len2 = dx * dx + dy * dy
            val t = if (len2 == 0f) 0f else (((px - s[0]) * dx + (py - s[1]) * dy) / len2).coerceIn(0f, 1f)
            val cx = s[0] + t * dx
            val cy = s[1] + t * dy
            return abs(px - cx) + abs(py - cy)
        }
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

    /** Terrazza: spunta i lati che sono muri; gli altri sono ringhiera o parapetto. */
    private fun pickSides(room: FloorPlanRoom) {
        val walls = store.walls(room.ge360Id).sortedBy { it.sortOrder }
        if (walls.isEmpty()) return
        val labels = walls.mapIndexed { i, w -> "Lato ${i + 1} · ${WallDirections.label(w.direction)} · ${fmt(w.length)} m" }
        val checked = BooleanArray(walls.size) { !OutdoorRooms.isOpen(walls[it].note) }
        AlertDialog.Builder(this)
            .setTitle("Quali lati sono muri?")
            .setMultiChoiceItems(labels.toTypedArray(), checked) { _, which, on -> checked[which] = on }
            .setPositiveButton("Salva") { _, _ ->
                runCatching {
                    walls.forEachIndexed { i, w ->
                        val note = OutdoorRooms.withOpen(w.note, !checked[i])
                        if (note != w.note) { w.note = note; store.saveWall(w) }
                    }
                }.onFailure { toast("Lati non salvati: ${it.message ?: "errore"}") }
                // Le scelte di prima su lati e battiscopa non valgono piu'.
                selected.removeAll { it.startsWith(room.ge360Id + "|") }
                render(scrollTop = false)
            }
            .setNegativeButton("Annulla", null)
            .show()
    }

    private fun isOutdoor(room: FloorPlanRoom): Boolean = OutdoorRooms.isOutdoor(room.roomType, room.name)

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
            setPadding(dp(GeSpace.MD + 2), dp(GeSpace.SM + 2), dp(GeSpace.MD), dp(GeSpace.SM + 2))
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
                addView(label(indicator, GeType.H2, bold = true,
                    color = if (selected) Ge360Brand.OnPrimary else Ge360Brand.PrimaryDark).apply {
                    gravity = Gravity.CENTER
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    // White tick on a filled circle: before it was white on the white card, invisible.
                    if (selected) background = android.graphics.drawable.GradientDrawable().apply {
                        shape = android.graphics.drawable.GradientDrawable.OVAL
                        setColor(Ge360Brand.PrimaryDark)
                    }
                }, LinearLayout.LayoutParams(dp(GeSpace.XXL + GeSpace.XS), dp(GeSpace.XXL + GeSpace.XS)).apply {
                    marginStart = dp(GeSpace.SM + 2)
                })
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

        const val PRICE_SINGLE = "Un prezzo unico a corpo"
        const val PRICE_EACH = "Un prezzo per lavoro"
        const val KEY_SINGLE_PRICE = "single_price"

        const val HEIGHT_NONE = 0
        const val HEIGHT_120 = 1
        const val HEIGHT_220 = 2
        const val HEIGHT_CEILING = 3
        const val HEIGHT_CUSTOM = 4

        val PLAN_MODES = listOf(
            SurveyEstimateContract.SURFACE_FLOOR to "Pavimenti",
            SurveyEstimateContract.SURFACE_CEILING to "Soffitti",
            SurveyEstimateContract.SURFACE_WALLS to "Muri",
            SurveyEstimateContract.SURFACE_SKIRTING to "Battiscopa"
        )
    }
}
