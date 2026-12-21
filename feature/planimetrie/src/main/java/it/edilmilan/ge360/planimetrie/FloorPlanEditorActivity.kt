package it.edilmilan.ge360.planimetrie

import android.content.Intent
import it.edilmilan.ge360.preventivi.SimpleEstimateActivity
import it.edilmilan.ge360.preventivi.SurveyEstimateContract
import it.edilmilan.ge360.core.common.ui.brandRounded
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.cantieri.JobsitesActivity
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import it.edilmilan.ge360.core.common.JarvisContextLink
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.GeSpace
import it.edilmilan.ge360.core.common.ui.GeTouch
import it.edilmilan.ge360.core.common.ui.geSignatureText
import it.edilmilan.ge360.core.common.ui.gePrimaryButton
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import it.edilmilan.ge360.core.common.ui.geWorkRow
import it.edilmilan.ge360.core.common.ui.geInput
import it.edilmilan.ge360.core.common.ui.applyGe360Card
import android.text.TextWatcher
import android.text.Editable
import it.edilmilan.ge360.preventivi.EstimateRecord
import it.edilmilan.ge360.preventivi.EstimateRoom
import it.edilmilan.ge360.preventivi.EstimateRoomStore
import it.edilmilan.ge360.preventivi.EstimateStatuses
import it.edilmilan.ge360.preventivi.EstimateStore
import it.edilmilan.ge360.preventivi.SurveyEstimateLinks
import it.edilmilan.ge360.preventivi.EstimatesActivity
import it.edilmilan.ge360.preventivi.ManualRoomMeasures
import it.edilmilan.ge360.preventivi.PreventiviCustomizationStore
import it.edilmilan.ge360.preventivi.RoomPricing
import it.edilmilan.ge360.preventivi.RoomTypes
import java.util.UUID

class FloorPlanEditorActivity : AppCompatActivity() {
    private lateinit var store: FloorPlanStore
    private lateinit var plan: FloorPlanRecord
    private lateinit var canvas: FloorPlanCanvasView
    private lateinit var roomRoot: LinearLayout
    private lateinit var titleView: TextView
    private lateinit var statusView: TextView
    private lateinit var totalView: TextView
    private val camera = SurveyCamera()
    private var restoredSelection = false
    private val selectedRooms = linkedSetOf<String>()
    private lateinit var overview: SurveyOverview
    private lateinit var editHint: TextView
    private var showCanvas = false
    private lateinit var canvasButton: MaterialButton

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = FloorPlanStore(applicationContext)
        val id = intent.getStringExtra(EXTRA_PLAN_ID).orEmpty()
        plan = store.get(id) ?: run { finish(); return }
        Ge360Brand.sync(this)
        showCanvas = savedInstanceState?.getBoolean("survey_canvas") ?: false
        camera.spatial = savedInstanceState?.getBoolean("survey_3d") ?: false
        camera.angle = savedInstanceState?.getDouble("survey_angle", camera.angle) ?: camera.angle
        restoredSelection = savedInstanceState?.containsKey("survey_selected") == true
        selectedRooms.addAll(savedInstanceState?.getStringArrayList("survey_selected").orEmpty())
        setContentView(buildUi())
    }

    override fun onResume() {
        super.onResume()
        if (::store.isInitialized && ::plan.isInitialized && ::canvas.isInitialized) refresh()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("survey_canvas", showCanvas)
        outState.putBoolean("survey_3d", camera.spatial)
        outState.putDouble("survey_angle", camera.angle)
        outState.putStringArrayList("survey_selected", ArrayList(selectedRooms))
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        store.close()
        super.onDestroy()
    }

    private fun buildUi(): ScrollView {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ge360Brand.Background)
            setPadding(dp(20), dp(14), dp(20), dp(30))
        }
        root.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            fun control(symbol: String, description: String, action: () -> Unit) =
                geSignatureText(symbol, GeType.TITLE, true).apply {
                    background = brandRounded(fill = Ge360Brand.Surface, radiusDp = 14, strokeDp = 0)
                    gravity = Gravity.CENTER
                    contentDescription = description
                    isFocusable = true
                    setOnClickListener { action() }
                }
            addView(control("←", "Indietro") { finish() }, LinearLayout.LayoutParams(dp(48), dp(48)))
            addView(geSignatureText("GE360", GeType.H3, true), LinearLayout.LayoutParams(0,-2,1f).apply {
                marginStart = dp(12)
            })
            addView(geSignatureText("RILIEVO", GeType.CAPTION, true).apply {
                setTextColor(Ge360Brand.Accent)
                setPadding(0,0,dp(10),0)
            })
            addView(control("⋮", "Opzioni rilievo") { planMenu() }, LinearLayout.LayoutParams(dp(48),dp(48)))
        })
        titleView = geSignatureText(plan.title, GeType.DISPLAY, true).apply { setPadding(0,dp(10),0,0) }
        statusView = geSignatureText("", GeType.BODY)
        root.addView(titleView)
        root.addView(statusView)
        overview = SurveyOverview(this, camera, selectedRooms, restoredSelection) { ids ->
            val surfaces = listOf(SurveyEstimateContract.SURFACE_FLOOR,
                SurveyEstimateContract.SURFACE_CEILING, SurveyEstimateContract.SURFACE_WALLS,
                SurveyEstimateContract.SURFACE_SKIRTING)
            val choices = surfaces.map { SurveyEstimateContract.surfaceLabel(it) } + "Collega a un preventivo esistente"
            AlertDialog.Builder(this).setTitle("Nuovo preventivo · scegli la superficie")
                .setItems(choices.toTypedArray()) { _, index ->
                    if (index == surfaces.size) {
                        startActivity(Intent(this, FloorPlansActivity::class.java)
                            .putExtra(FloorPlansActivity.EXTRA_CONTEXT_PLAN, plan.ge360Id)
                            .putExtra(FloorPlansActivity.EXTRA_CONTEXT_ACTION, FloorPlansActivity.ACTION_BIND)
                            .putStringArrayListExtra(FloorPlansActivity.EXTRA_SELECTED_ROOMS, ArrayList(ids)))
                    } else {
                        startActivity(SimpleEstimateActivity.newIntent(this, jobsiteId = plan.jobsiteId)
                            .putExtra(SurveyEstimateContract.PLAN_ID, plan.ge360Id)
                            .putExtra(SurveyEstimateContract.PLAN_TITLE, plan.title)
                            .putExtra(SurveyEstimateContract.INITIAL_3D, camera.spatial)
                            .putExtra(SurveyEstimateContract.INITIAL_SURFACE, surfaces[index])
                            .putStringArrayListExtra(SurveyEstimateContract.INITIAL_ROOMS, ArrayList(ids)))
                    }
                }.setNegativeButton("Annulla", null).show()
        }
        root.addView(overview)
        root.addView(gePrimaryButton("+ Aggiungi ambiente") { quickRoomDialog() },
            LinearLayout.LayoutParams(-1,-2).apply { topMargin = dp(GeSpace.MD) })
        canvasButton = geSecondaryButton("Modifica disposizione") {
            showCanvas = !showCanvas
            refresh()
        }
        root.addView(canvasButton, LinearLayout.LayoutParams(-1,-2).apply { topMargin = dp(8) })
        canvas = FloorPlanCanvasView(this).apply {
            visibility = if (showCanvas) View.VISIBLE else View.GONE
            onRoomMoved = { room -> store.saveRoom(room) }
            onRoomLongPress = { room -> roomActions(room) }
        }
        root.addView(canvas, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(380)).apply { topMargin = dp(8) })
        editHint = geSignatureText("Trascina le stanze per spostarle. Tieni premuto per modificarle. Due dita per ingrandire.", GeType.BODY_SM)
        root.addView(editHint)
        totalView = geSignatureText("Superfici rilevate", GeType.H2, true).apply {
            setPadding(0, dp(GeSpace.MD), 0, dp(GeSpace.SM))
        }
        root.addView(totalView)
        root.addView(geSecondaryButton("Chiedi a Jarvis") {
            JarvisContextLink.open(this, JarvisContextLink.Kind.SURVEY, plan.ge360Id)
        })
        roomRoot = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(roomRoot)
        root.addView(geSecondaryButton("Cantiere / preventivo") { linkMenu() })
        root.addView(geSecondaryButton("Rivedi quantità selezionate") { openSurveyAction(FloorPlansActivity.ACTION_REVIEW) })
        return ScrollView(this).apply { addView(root) }
    }

    /** Preventivi collegati a questo rilievo: quelli con voci nate dalle sue superfici. */
    private fun linkedEstimateIds(): List<String> {
        val estimates = EstimateStore(applicationContext)
        return try {
            estimates.list().filter { plan.ge360Id in SurveyEstimateLinks.planIdsOf(it) }.map { it.ge360Id }
        } finally {
            estimates.close()
        }
    }

    private fun refresh() {
        plan = store.get(plan.ge360Id) ?: plan
        val rooms = store.rooms(plan.ge360Id)
        titleView.text = plan.title
        val links = buildList {
            if (plan.jobsiteId.isNotBlank()) add("cantiere")
            if (plan.estimateId.isNotBlank() || linkedEstimateIds().isNotEmpty()) add("preventivo")
        }
        val profiles = rooms.associate { it.ge360Id to store.walls(it.ge360Id) }
        if (rooms.isEmpty()) showCanvas = false
        statusView.text = listOf(plan.clientName, plan.kind, "${rooms.size} ambienti",
            links.joinToString(" + ")).filter { it.isNotBlank() }.joinToString(" · ")
        statusView.setTextColor(Ge360Brand.TextSecondary)
        overview.visibility = if (showCanvas) View.GONE else View.VISIBLE
        canvasButton.visibility = if (rooms.isEmpty()) View.GONE else View.VISIBLE
        canvasButton.text = if (showCanvas) "Torna alla vista 2D / 3D" else "Modifica disposizione"
        canvas.visibility = if (showCanvas) View.VISIBLE else View.GONE
        editHint.visibility = canvas.visibility
        overview.display(rooms, profiles)
        totalView.text = SmartSurveyMetrics.summary(rooms, profiles)
        canvas.rooms = rooms
        canvas.wallProfiles = profiles
        renderRooms(rooms, profiles)
    }

    private fun renderRooms(rooms: List<FloorPlanRoom>, profiles: Map<String, List<FloorPlanWall>>) {
        roomRoot.removeAllViews()
        if (rooms.isEmpty()) {
            roomRoot.addView(TextView(this).apply {
                text = "Nessun ambiente. Premi + Ambiente e scegli il metodo più comodo per il rilievo."
                textSize = 13f
                setTextColor(Ge360Brand.TextSecondary)
                setPadding(dp(4), dp(10), dp(4), dp(10))
            })
            return
        }
        rooms.forEach { room ->
            val wallRows = profiles[room.ge360Id].orEmpty()
            val openings = wallRows.sumOf { FloorPlanWallOpenings.openings(it.note).size }
            val metrics = SmartSurveyMetrics.room(room, wallRows)
            val detail = listOf(room.mode, if (room.height > 0) "H ${fmt(room.height)} m" else "Altezza da rilevare",
                if (openings > 0) "$openings aperture" else "").filter { it.isNotBlank() }.joinToString(" · ")
            val card = geWorkRow(room.name, detail, metrics, "⋮", "Opzioni ${room.name}") { roomActions(room) }
            card.isClickable = true
            card.isFocusable = true
            card.setOnClickListener {
                if (room.mode == FloorPlanRoomModes.WALLS) openWallEditor(room) else roomDialog(room)
            }
            roomRoot.addView(card)
        }
    }

    private fun openSurveyAction(action: String) {
        startActivity(Intent(this, FloorPlansActivity::class.java)
            .putExtra(FloorPlansActivity.EXTRA_CONTEXT_PLAN, plan.ge360Id)
            .putExtra(FloorPlansActivity.EXTRA_CONTEXT_ACTION, action))
    }

    private fun roomActions(room: FloorPlanRoom) {
        val wallLabel = if (room.mode == FloorPlanRoomModes.WALLS) "Apri pareti quotate" else "Pareti quotate"
        val canRotate = (room.mode == FloorPlanRoomModes.RECTANGULAR || room.mode == FloorPlanRoomModes.MANUAL) &&
            store.walls(room.ge360Id).isEmpty()
        val actions = mutableListOf<Pair<String, () -> Unit>>()
        fun action(label: String, run: () -> Unit) { actions += label to run }
        action("Modifica dati ambiente") { roomDialog(room) }
        if (canRotate) action("Ruota di 90°") { rotateRoom(room) }
        action(wallLabel) { openWallEditor(room) }
        action("Elimina ambiente") {
                AlertDialog.Builder(this@FloorPlanEditorActivity)
                    .setTitle("Eliminare ${room.name}?")
                    .setMessage("Vengono rimossi ambiente, pareti, porte e finestre. Il resto del rilievo non cambia.")
                    .setPositiveButton("Elimina") { _, _ -> store.deleteRoom(room.ge360Id); refresh() }
                    .setNegativeButton("Annulla", null)
                    .show()
        }
        AlertDialog.Builder(this)
            .setTitle(room.name)
            .setItems(actions.map { it.first }.toTypedArray()) { _, which -> actions[which].second() }
            .setNegativeButton("Chiudi", null)
            .show()
    }

    /** Gira l'ambiente nella pianta: lunghezza e larghezza si scambiano, le quantità non cambiano. */
    private fun rotateRoom(room: FloorPlanRoom) {
        val current = store.rooms(plan.ge360Id).firstOrNull { it.ge360Id == room.ge360Id } ?: room
        val rotated = current.copy(
            length = current.width,
            width = current.length,
            drawWidth = current.footprintHeight(),
            drawHeight = current.footprintWidth()
        )
        store.saveRoom(rotated)
        plan.updatedAt = System.currentTimeMillis()
        store.save(plan)
        refresh()
    }

    private fun openWallEditor(room: FloorPlanRoom) {
        startActivity(Intent(this, FloorPlanWallEditorActivity::class.java).apply {
            putExtra(FloorPlanWallEditorActivity.EXTRA_PLAN_ID, plan.ge360Id)
            putExtra(FloorPlanWallEditorActivity.EXTRA_ROOM_ID, room.ge360Id)
        })
    }

    private fun roomDialog(existing: FloorPlanRoom?) {
        val room = existing?.copy() ?: FloorPlanRoom(
            floorPlanId = plan.ge360Id,
            sortOrder = store.rooms(plan.ge360Id).size
        )

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(4), dp(18), dp(8))
        }
        fun number(hint: String, value: Double = 0.0) = geInput(
            hint = hint, inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL,
            initial = if (value == 0.0) "" else value.toString().replace('.', ',')
        ).apply { setSelectAllOnFocus(true) }

        val name = EditText(this).apply { hint = "Nome ambiente"; isSingleLine = true; setText(room.name) }
        val types = listOf("Bagno", "Cucina", "Stanza", "Camera", "Corridoio", "Balcone/Terrazzo", "Altro")
        val type = Spinner(this).apply {
            adapter = ArrayAdapter(this@FloorPlanEditorActivity, android.R.layout.simple_spinner_dropdown_item, types)
            setSelection(types.indexOf(room.roomType).coerceAtLeast(0))
        }
        val mode = Spinner(this).apply {
            adapter = ArrayAdapter(this@FloorPlanEditorActivity, android.R.layout.simple_spinner_dropdown_item, FloorPlanRoomModes.ALL)
            setSelection(FloorPlanRoomModes.ALL.indexOf(room.mode).coerceAtLeast(0))
        }
        val height = number("Altezza ambiente m", room.height)
        val helper = TextView(this).apply {
            textSize = 12f
            setTextColor(Ge360Brand.TextSecondary)
            setPadding(0, dp(5), 0, dp(8))
        }

        val length = number("Lunghezza m", room.length)
        val width = number("Larghezza m", room.width)
        val sizeGroup = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(length, lp(50))
            addView(width, lp(50))
        }

        val cutW = number("Larghezza rientro m", room.cutWidth)
        val cutH = number("Profondità rientro m", room.cutHeight)
        val lGroup = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(cutW, lp(50))
            addView(cutH, lp(50))
        }

        val floor = number("Pavimento m²", room.manualFloor)
        val ceiling = number("Soffitto m²", room.manualCeiling)
        val walls = number("Pareti lorde m²", room.manualWalls)
        val perimeter = number("Perimetro ml", room.manualPerimeter)
        val manualGroup = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(floor, lp(48))
            addView(ceiling, lp(48))
            addView(walls, lp(48))
            addView(perimeter, lp(48))
        }

        root.addView(name, lp(50))
        root.addView(type, lp(50))
        root.addView(mode, lp(50))
        root.addView(height, lp(50))
        root.addView(helper)
        root.addView(sizeGroup)
        root.addView(lGroup)
        root.addView(manualGroup)
        val preview = geSignatureText("Inserisci le misure", GeType.H3, true)
        root.addView(MaterialCardView(this).apply {
            applyGe360Card()
            addView(preview.apply { setPadding(dp(12), dp(12), dp(12), dp(12)) })
        })

        fun draft(): FloorPlanRoom {
            fun parse(field: EditText, label: String): Double =
                SmartSurveyMetrics.number(field.text.toString()) ?: error("Misura non valida: $label")
            val selected = mode.selectedItem.toString()
            val h = parse(height, "altezza")
            val l = if (selected == FloorPlanRoomModes.WALLS) room.length else parse(length, "lunghezza")
            val w = if (selected == FloorPlanRoomModes.WALLS) room.width else parse(width, "larghezza")
            val candidate = room.copy(name = name.text.toString().trim(), roomType = type.selectedItem.toString(),
                mode = selected, length = l, width = w, height = h,
                cutWidth = if (selected == FloorPlanRoomModes.L_SHAPE) parse(cutW, "rientro larghezza") else room.cutWidth,
                cutHeight = if (selected == FloorPlanRoomModes.L_SHAPE) parse(cutH, "rientro profondità") else room.cutHeight,
                manualFloor = if (selected == FloorPlanRoomModes.MANUAL) parse(floor, "pavimento") else room.manualFloor,
                manualCeiling = if (selected == FloorPlanRoomModes.MANUAL) parse(ceiling, "soffitto") else room.manualCeiling,
                manualWalls = if (selected == FloorPlanRoomModes.MANUAL) parse(walls, "pareti") else room.manualWalls,
                manualPerimeter = if (selected == FloorPlanRoomModes.MANUAL) parse(perimeter, "perimetro") else room.manualPerimeter)
            SmartSurveyMetrics.validate(candidate)
            return candidate
        }
        fun redrawPreview() {
            preview.text = runCatching {
                val candidate = draft()
                if (candidate.mode == FloorPlanRoomModes.WALLS) "Salva e completa il profilo delle pareti."
                else "Anteprima dimensioni · senza detrazioni\n" + SmartSurveyMetrics.room(candidate, emptyList())
            }.getOrElse { it.message ?: "Controlla le misure" }
        }

        fun updateModeUi() {
            when (mode.selectedItem?.toString()) {
                FloorPlanRoomModes.RECTANGULAR -> {
                    helper.text = "Metodo veloce: inserisci lunghezza, larghezza e altezza."
                    sizeGroup.visibility = View.VISIBLE
                    lGroup.visibility = View.GONE
                    manualGroup.visibility = View.GONE
                }
                FloorPlanRoomModes.L_SHAPE -> {
                    helper.text = "Inserisci l'ingombro esterno e le due misure del rientro."
                    sizeGroup.visibility = View.VISIBLE
                    lGroup.visibility = View.VISIBLE
                    manualGroup.visibility = View.GONE
                }
                FloorPlanRoomModes.MANUAL -> {
                    helper.text = "Per forme strane: inserisci direttamente le quantità reali. L × W è facoltativo e serve solo all'ingombro grafico."
                    sizeGroup.visibility = View.VISIBLE
                    lGroup.visibility = View.GONE
                    manualGroup.visibility = View.VISIBLE
                }
                else -> {
                    helper.text = "Metodo da cantiere: salva l'ambiente e poi inserisci una parete alla volta. Lunghezza e larghezza verranno calcolate dal profilo."
                    sizeGroup.visibility = View.GONE
                    lGroup.visibility = View.GONE
                    manualGroup.visibility = View.GONE
                }
            }
            redrawPreview()
        }
        mode.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) = updateModeUi()
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        listOf(height, length, width, cutW, cutH, floor, ceiling, walls, perimeter).forEach { field ->
            field.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = redrawPreview()
                override fun afterTextChanged(s: Editable?) = Unit
            })
        }
        updateModeUi()

        val builder = AlertDialog.Builder(this)
            .setTitle(if (existing == null) "Nuovo ambiente" else room.name)
            .setView(ScrollView(this).apply { addView(root) })
            .setPositiveButton("Salva", null)
            .setNegativeButton("Annulla", null)
        val dialog = builder.create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val cleanName = name.text.toString().trim()
                if (cleanName.isBlank()) {
                    name.error = "Inserisci il nome"
                    return@setOnClickListener
                }
                val updated = runCatching { draft() }.getOrElse {
                    Toast.makeText(this, it.message ?: "Controlla le misure", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                val room = updated
                val selectedMode = room.mode
                if (room.mode != FloorPlanRoomModes.WALLS || store.walls(room.ge360Id).isEmpty()) {
                    room.drawWidth = room.length.takeIf { it > 0.0 } ?: room.footprintWidth()
                    room.drawHeight = room.width.takeIf { it > 0.0 } ?: room.footprintHeight()
                }
                if (existing == null) autoPosition(room)
                store.saveRoom(room)
                if (room.mode == FloorPlanRoomModes.WALLS && store.walls(room.ge360Id).isNotEmpty()) store.syncRoomFromWalls(room)
                plan.updatedAt = System.currentTimeMillis()
                store.save(plan)
                dialog.dismiss()
                refresh()
                if (selectedMode == FloorPlanRoomModes.WALLS) openWallEditor(room)
            }
        }
        dialog.show()
    }

    /**
     * Inserimento veloce da cantiere: nome, lunghezza, larghezza, altezza.
     * L'altezza riprende dall'ultima stanza. «Salva e nuova» tiene aperto il modulo
     * per la stanza successiva. Forme diverse si fanno con il modulo completo.
     */
    private var drawBack: (Double?, Double?) -> Unit = { _, _ -> }
    private val drawLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == RESULT_OK && data != null) {
            drawBack(data.getDoubleExtra("length", 0.0).takeIf { it > 0.0 }, data.getDoubleExtra("width", 0.0).takeIf { it > 0.0 })
        } else drawBack(null, null)
    }

    private fun quickRoomDialog(height: Double? = null, presetName: String? = null, presetLength: Double? = null, presetWidth: Double? = null) {
        val count = store.rooms(plan.ge360Id).size
        val quickTypes = listOf("Cucina", "Bagno", "Camera", "Corridoio")
        var dialogRef: AlertDialog? = null
        val startHeight = height ?: store.rooms(plan.ge360Id).lastOrNull()?.height ?: 0.0
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(4), dp(18), dp(4))
        }
        val name = EditText(this).apply {
            hint = "Nome ambiente"
            isSingleLine = true
            setText(presetName ?: "Stanza ${count + 1}")
            setSelectAllOnFocus(true)
        }
        root.addView(name, lp(50))
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            quickTypes.forEach { label ->
                addView(MaterialButton(this@FloorPlanEditorActivity).apply {
                    text = label
                    textSize = 12f
                    setOnClickListener { name.setText(label) }
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
            }
        }, lp(48))
        fun field(hint: String, value: Double) = geInput(
            hint = hint,
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL,
            initial = if (value == 0.0) "" else value.toString().replace('.', ',')
        ).apply { setSelectAllOnFocus(true) }
        val length = field("Lunghezza m", presetLength ?: 0.0)
        val width = field("Larghezza m", presetWidth ?: 0.0)
        val heightField = field("Altezza m", startHeight)
        root.addView(length, lp(54))
        root.addView(width, lp(54))
        root.addView(heightField, lp(54))
        val preview = TextView(this).apply {
            textSize = 15f
            setTextColor(Ge360Brand.Text)
            setPadding(0, dp(10), 0, dp(6))
        }
        root.addView(preview)
        root.addView(gePrimaryButton("Disegna a mano") {
            val keptName = name.text.toString()
            val keptHeight = SmartSurveyMetrics.number(heightField.text.toString())
            drawBack = { l, w -> quickRoomDialog(keptHeight, keptName, l, w) }
            dialogRef?.dismiss()
            drawLauncher.launch(Intent(this, DrawRoomActivity::class.java))
        }, lp(48))
        root.addView(geSecondaryButton("Forma diversa (L, pareti, manuale)") { dialogRef?.dismiss(); roomDialog(null) }, lp(48))

        fun draft(): FloorPlanRoom {
            val l = SmartSurveyMetrics.number(length.text.toString()) ?: error("Inserisci la lunghezza")
            val w = SmartSurveyMetrics.number(width.text.toString()) ?: error("Inserisci la larghezza")
            val h = SmartSurveyMetrics.number(heightField.text.toString()) ?: error("Inserisci l'altezza")
            val room = FloorPlanRoom(
                floorPlanId = plan.ge360Id,
                sortOrder = count,
                name = name.text.toString().trim(),
                roomType = name.text.toString().trim().takeIf { it in quickTypes } ?: "Stanza",
                mode = FloorPlanRoomModes.RECTANGULAR,
                length = l,
                width = w,
                height = h
            )
            room.drawWidth = l
            room.drawHeight = w
            SmartSurveyMetrics.validate(room)
            return room
        }
        fun redraw() {
            preview.text = runCatching {
                "Anteprima · " + SmartSurveyMetrics.room(draft(), emptyList())
            }.getOrElse { it.message ?: "Inserisci le misure" }
        }
        listOf(name, length, width, heightField).forEach { field ->
            field.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = redraw()
                override fun afterTextChanged(s: Editable?) = Unit
            })
        }
        redraw()

        val dialog = AlertDialog.Builder(this)
            .setTitle("Nuovo ambiente")
            .setView(ScrollView(this).apply { addView(root) })
            .setPositiveButton("Salva", null)
            .setNeutralButton("Salva e nuova", null)
            .setNegativeButton("Chiudi", null)
            .create()
        dialogRef = dialog

        fun save(thenNew: Boolean) {
            if (name.text.toString().isBlank()) {
                name.error = "Inserisci il nome"
                return
            }
            val room = runCatching { draft() }.getOrElse {
                Toast.makeText(this, it.message ?: "Controlla le misure", Toast.LENGTH_LONG).show()
                return
            }
            autoPosition(room)
            store.saveRoom(room)
            plan.updatedAt = System.currentTimeMillis()
            store.save(plan)
            dialog.dismiss()
            refresh()
            if (thenNew) quickRoomDialog(room.height)
        }
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { save(false) }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { save(true) }
        }
        dialog.show()
    }

    /** Affianca il nuovo ambiente agli altri secondo le sue misure vere, senza sovrapporlo. */
    private fun autoPosition(room: FloorPlanRoom) {
        val others = store.rooms(plan.ge360Id).filterNot { it.ge360Id == room.ge360Id }
        val (x, y) = RoomAutoPlacement.place(others, room.footprintWidth(), room.footprintHeight())
        room.drawX = x
        room.drawY = y
    }

    private fun planMenu() {
        AlertDialog.Builder(this)
            .setTitle(plan.title)
            .setItems(arrayOf("Modifica dati rilievo", "Elimina rilievo")) { _, which ->
                if (which == 0) editPlanDialog() else AlertDialog.Builder(this)
                    .setTitle("Eliminare il rilievo?")
                    .setMessage("Viene eliminato il rilievo locale e i suoi ambienti. Eventuali cantieri o preventivi collegati restano invariati.")
                    .setPositiveButton("Elimina") { _, _ -> store.delete(plan); finish() }
                    .setNegativeButton("Annulla", null)
                    .show()
            }
            .setNegativeButton("Chiudi", null)
            .show()
    }

    private fun editPlanDialog() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(8), dp(18), dp(8)) }
        val title = EditText(this).apply { setText(plan.title); isSingleLine = true }
        val kind = Spinner(this).apply {
            adapter = ArrayAdapter(this@FloorPlanEditorActivity, android.R.layout.simple_spinner_dropdown_item, FloorPlanKinds.ALL)
            setSelection(FloorPlanKinds.ALL.indexOf(plan.kind).coerceAtLeast(0))
        }
        val client = EditText(this).apply { hint = "Cliente"; setText(plan.clientName); isSingleLine = true }
        val notes = EditText(this).apply { hint = "Note"; setText(plan.notes); minLines = 3 }
        root.addView(title, lp(50))
        root.addView(kind, lp(50))
        root.addView(client, lp(50))
        root.addView(notes, lp(90))
        AlertDialog.Builder(this)
            .setTitle("Dati rilievo")
            .setView(root)
            .setPositiveButton("Salva") { _, _ ->
                plan.title = title.text.toString().trim().ifBlank { plan.title }
                plan.kind = kind.selectedItem.toString()
                plan.clientName = client.text.toString().trim()
                plan.notes = notes.text.toString().trim()
                store.save(plan)
                refresh()
            }
            .setNegativeButton("Annulla", null)
            .show()
    }

    private fun linkMenu() {
        val options = mutableListOf<String>()
        if (plan.jobsiteId.isBlank()) {
            options += "Collega a cantiere esistente"
            options += "Crea nuovo cantiere dal rilievo"
        } else {
            options += "Cambia cantiere collegato"
            options += "Apri cantieri"
            options += "Scollega dal cantiere"
        }
        val linkedIds = linkedEstimateIds().ifEmpty { listOf(plan.estimateId).filter { it.isNotBlank() } }
        options += if (linkedIds.isEmpty()) "Crea preventivo dagli ambienti" else "Apri preventivi"

        AlertDialog.Builder(this)
            .setTitle("Cantiere / Preventivo")
            .setItems(options.toTypedArray()) { _, which ->
                when (options[which]) {
                    "Collega a cantiere esistente", "Cambia cantiere collegato" -> chooseExistingJobsite()
                    "Crea nuovo cantiere dal rilievo" -> createJobsite()
                    "Scollega dal cantiere" -> {
                        plan.jobsiteId = ""
                        store.save(plan)
                        refresh()
                    }
                    "Crea preventivo dagli ambienti" -> createEstimate()
                    "Apri preventivi" -> startActivity(Intent(this, EstimatesActivity::class.java)
                        .putExtra(EstimatesActivity.EXTRA_ESTIMATE_ID, linkedIds.firstOrNull().orEmpty()))
                    "Apri cantieri" -> startActivity(Intent(this, JobsitesActivity::class.java))
                }
            }
            .setNegativeButton("Chiudi", null)
            .show()
    }

    private fun chooseExistingJobsite() {
        val jobs = JobsiteStore(applicationContext)
        val rows = jobs.list()
        if (rows.isEmpty()) {
            jobs.close()
            Toast.makeText(this, "Non ci sono cantieri da collegare", Toast.LENGTH_LONG).show()
            return
        }
        val labels = rows.map { "${it.code} · ${it.displayTitle()} · ${it.status}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Scegli cantiere")
            .setItems(labels) { _, index ->
                plan.jobsiteId = rows[index].ge360Id
                store.save(plan)
                jobs.close()
                refresh()
            }
            .setOnCancelListener { jobs.close() }
            .show()
    }

    private fun createJobsite() {
        val jobs = JobsiteStore(applicationContext)
        try {
            val job = JobsiteRecord(
                clientName = plan.clientName,
                title = plan.title,
                workType = plan.kind,
                status = JobsiteRecord.STATUS_INSPECTION,
                notes = buildString {
                    append("Creato dal rilievo GE360 ").append(plan.ge360Id)
                    if (plan.notes.isNotBlank()) append("\n\n").append(plan.notes)
                }
            )
            jobs.save(job)
            plan.jobsiteId = job.ge360Id
            store.save(plan)
            refresh()
            Toast.makeText(this, "Creato e collegato ${job.code}", Toast.LENGTH_LONG).show()
        } finally {
            jobs.close()
        }
    }

    private fun createEstimate() {
        val rooms = store.rooms(plan.ge360Id)
        if (rooms.isEmpty()) {
            Toast.makeText(this, "Aggiungi almeno un ambiente prima del preventivo", Toast.LENGTH_LONG).show()
            return
        }
        val invalidProfiles = rooms.filter {
            it.mode == FloorPlanRoomModes.WALLS && !FloorPlanWallGeometry.isValidClosedProfile(store.walls(it.ge360Id))
        }
        if (invalidProfiles.isNotEmpty()) {
            Toast.makeText(
                this,
                "Completa o correggi prima le pareti di: ${invalidProfiles.joinToString { it.name }}",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        val estimates = EstimateStore(applicationContext)
        val estimateRooms = EstimateRoomStore(applicationContext)
        val custom = PreventiviCustomizationStore(applicationContext)
        try {
            val estimate = EstimateRecord(
                clientName = plan.clientName,
                jobsiteId = plan.jobsiteId,
                title = plan.title,
                workType = inferWorkType(rooms),
                status = EstimateStatuses.DRAFT,
                documentType = "Provvisorio",
                generalDescription = "Preventivo generato dal rilievo GE360 ${plan.ge360Id}.",
                finalNotes = "Rilievo sorgente: ${plan.title}."
            )
            estimates.save(estimate)
            rooms.forEachIndexed { index, source ->
                val roomId = UUID.randomUUID().toString()
                val target = EstimateRoom(
                    ge360Id = roomId,
                    estimateGe360Id = estimate.ge360Id,
                    name = source.name,
                    type = estimateRoomType(source),
                    length = source.length,
                    width = source.width,
                    height = source.height,
                    pricingMode = RoomPricing.MEASURE,
                    sortOrder = index
                )
                estimateRooms.save(target)
                if (source.mode != FloorPlanRoomModes.RECTANGULAR) {
                    custom.saveManualMeasures(
                        roomId,
                        ManualRoomMeasures(
                            enabled = true,
                            floor = source.floorArea(),
                            ceiling = source.ceilingArea(),
                            walls = source.wallArea(),
                            perimeter = source.perimeter()
                        )
                    )
                }
            }
            plan.estimateId = estimate.ge360Id
            store.save(plan)
            refresh()
            Toast.makeText(this, "Creato preventivo ${estimate.number} con ${rooms.size} ambienti", Toast.LENGTH_LONG).show()
            startActivity(Intent(this, EstimatesActivity::class.java)
                .putExtra(EstimatesActivity.EXTRA_ESTIMATE_ID, estimate.ge360Id))
        } finally {
            estimates.close()
            estimateRooms.close()
        }
    }

    private fun estimateRoomType(room: FloorPlanRoom): String = when {
        room.roomType.contains("Bagno", true) -> RoomTypes.BATHROOM
        room.roomType.contains("Cucina", true) -> RoomTypes.KITCHEN
        room.roomType.contains("Balcone", true) || room.roomType.contains("Terraz", true) -> RoomTypes.BALCONY
        room.roomType in listOf("Stanza", "Camera", "Corridoio") -> RoomTypes.ROOM
        else -> RoomTypes.OTHER
    }

    private fun inferWorkType(rooms: List<FloorPlanRoom>): String = when {
        rooms.size > 1 -> "Ristrutturazione intero appartamento"
        rooms.first().roomType.contains("Bagno", true) -> "Ristrutturazione bagno"
        rooms.first().roomType.contains("Cucina", true) -> "Ristrutturazione cucina"
        rooms.first().roomType.contains("Balcone", true) || rooms.first().roomType.contains("Terraz", true) -> "Terrazze e balconi"
        else -> "Lavorazioni personalizzate"
    }

    private fun lp(h: Int) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(h)).apply { bottomMargin = dp(7) }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    companion object {
        const val EXTRA_PLAN_ID = "floor_plan_id"
    }
}
