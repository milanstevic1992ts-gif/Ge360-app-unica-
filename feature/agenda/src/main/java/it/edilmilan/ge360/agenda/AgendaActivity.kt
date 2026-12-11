package it.edilmilan.ge360.agenda

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.HorizontalScrollView
import android.graphics.Typeface
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import it.edilmilan.ge360.core.common.ui.applyGe360Input
import it.edilmilan.ge360.core.common.ui.geChoiceButton
import it.edilmilan.ge360.core.common.ui.geAdvancedSection
import it.edilmilan.ge360.core.common.ui.geSearchChoice
import it.edilmilan.ge360.core.common.ui.GeSmartEntryPolicy
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.clienti.ClientStore
import it.edilmilan.ge360.clienti.ClientsActivity
import it.edilmilan.ge360.core.common.Ge360Contracts
import android.content.Intent
import kotlin.concurrent.thread
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import it.edilmilan.ge360.core.common.ui.geScreen
import it.edilmilan.ge360.core.common.ui.gePrimaryButton
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import it.edilmilan.ge360.core.common.ui.geSearchInput
import it.edilmilan.ge360.core.common.ui.geSignatureText
import it.edilmilan.ge360.core.common.ui.geLabeledField
import it.edilmilan.ge360.core.common.ui.GeSpace
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.applyGe360Card
import it.edilmilan.ge360.core.common.ui.geActionBar
import it.edilmilan.ge360.core.common.ui.buildScreenHeaderWithSubtitle
import it.edilmilan.ge360.core.common.ui.applyGe360Secondary
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Primo incremento: note, attivita' e appuntamenti locali.
 * Nessuna notifica o integrazione calendario esterno e' ancora attivata.
 */
class AgendaActivity : AppCompatActivity() {
    private val calendarLink = CalendarLink(this)
    private val store by lazy { AgendaStore(applicationContext) }
    private lateinit var list: LinearLayout
    private lateinit var search: EditText
    private lateinit var viewButton: MaterialButton
    private val modes get() = (if (hasContext) listOf("Collegati") else emptyList()) +
        listOf("Oggi", "Settimana", "Mese", "Attivita'", "Note", "Agenda")
    private fun modeLabel(mode: String) = when (mode) {
        "Attivita'" -> "Attività"
        "Agenda" -> "Appuntamenti"
        else -> mode
    }
    private fun selectMode(mode: String) {
        filter = mode
        selectedDay = null
        refresh()
    }
    private val clientContext by lazy { intent.getStringExtra(Ge360Contracts.EXTRA_CLIENT_ID).orEmpty() }
    private val jobsiteContext by lazy { intent.getStringExtra(Ge360Contracts.EXTRA_JOBSITE_ID).orEmpty() }
    private val contextLabel by lazy { intent.getStringExtra(Ge360Contracts.EXTRA_AGENDA_CONTEXT_LABEL).orEmpty() }
    private val hasContext get() = clientContext.isNotBlank() || jobsiteContext.isNotBlank()
    private var filter = "Oggi"
    private var sourceSnapshot = AgendaSourceResult(emptyList(), emptyList())
    private var sourceLoading = false
    private var sourceGeneration = 0
    private var periodAnchor = System.currentTimeMillis()
    private var selectedDay: Long? = null
    private val formatter = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.ITALY)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (hasContext) filter = "Collegati"
        filter = savedInstanceState?.getString("agenda_filter")?.takeIf { it in modes } ?: filter
        periodAnchor = savedInstanceState?.getLong("agenda_anchor", periodAnchor) ?: periodAnchor
        selectedDay = savedInstanceState?.getLong("agenda_day", 0L)?.takeIf { it > 0L }
        setContentView(buildScreen())
        search.setText(savedInstanceState?.getString("agenda_query").orEmpty())
        refresh()
        if (savedInstanceState == null) {
            val kind = intent.getStringExtra(EXTRA_CREATE_KIND).orEmpty()
            val uuid = intent.getStringExtra(EXTRA_EDIT_ENTRY_ID).orEmpty()
            when {
                kind in setOf(AgendaEntry.NOTE, AgendaEntry.TASK, AgendaEntry.EVENT) ->
                    edit(newEntry(kind))
                uuid.isNotBlank() -> {
                    val item = runCatching { store.list().firstOrNull { it.id == uuid } }.getOrNull()
                    if (item == null) message("Appunto non disponibile nell'archivio locale")
                    else edit(item)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (::list.isInitialized) refresh()
        reloadSources()
        runCatching { AgendaReminderScheduler.reschedule(applicationContext) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("agenda_filter", filter)
        outState.putString("agenda_query", search.text.toString())
        outState.putLong("agenda_anchor", periodAnchor)
        outState.putLong("agenda_day", selectedDay ?: 0L)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        sourceGeneration++
        super.onDestroy()
    }

    private fun newEntry(kind: String) = AgendaEntry(
        kind = kind, clientGe360Id = clientContext, jobsiteGe360Id = jobsiteContext,
        dueAt = if (kind == AgendaEntry.NOTE) 0L
            else intent.getLongExtra(EXTRA_INITIAL_DUE_AT, 0L).coerceAtLeast(0L)
    )

    // A client may own multiple jobsites: a jobsite view must not leak their other notes.
    private fun relevant(entry: AgendaEntry): Boolean = when {
        jobsiteContext.isNotBlank() -> entry.jobsiteGe360Id == jobsiteContext
        clientContext.isNotBlank() -> entry.clientGe360Id == clientContext
        else -> true
    }

    private fun reloadSources() {
        val generation = ++sourceGeneration
        val client = clientContext
        val jobsite = jobsiteContext
        sourceLoading = true
        thread(name = "ge360-agenda-source-projection", isDaemon = true) {
            val result = AgendaSourceProjection.read(applicationContext, client, jobsite)
            runOnUiThread {
                if (isFinishing || isDestroyed || generation != sourceGeneration) return@runOnUiThread
                sourceSnapshot = result
                sourceLoading = false
                refresh()
            }
        }
    }

    private fun buildScreen(): View {
        val root = geScreen()
        root.isFocusableInTouchMode = true
        root.addView(buildScreenHeaderWithSubtitle(this, "Note e Agenda",
            if (hasContext) "Collegati a " + contextLabel.ifBlank { "questa scheda" } else "Il tuo taccuino di lavoro",
            onBack = { finish() }))
        search = geSearchInput("Cerca note e impegni…").apply {
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = refresh()
                override fun afterTextChanged(s: Editable?) = Unit
            })
        }
        root.addView(search)
        root.addView(geSecondaryButton("Google Calendar") { calendarLink.settings() })
        viewButton = geChoiceButton("Vista: ${modeLabel(filter)} ▾", "Scegli vista",
            options = { modes.map(::modeLabel) }, selectedIndex = { modes.indexOf(filter) }) { index ->
            selectMode(modes[index])
        }
        root.addView(viewButton, LinearLayout.LayoutParams(-1,-2))
        root.addView(geSecondaryButton("Calendario lavorazioni") {
            startActivity(Intent(this, OperationsPlanningActivity::class.java).apply {
                putExtra(Ge360Contracts.EXTRA_JOBSITE_ID, jobsiteContext)
                putExtra(Ge360Contracts.EXTRA_CLIENT_ID, clientContext)
            })
        })
        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(12))
        }
        root.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(-1,0,1f))
        val create = gePrimaryButton("+ Nuova nota") { edit(newEntry(AgendaEntry.NOTE)) }
        val other = geSecondaryButton("+ Impegno") {
            MaterialAlertDialogBuilder(this).setTitle("Nuovo impegno")
                .setItems(arrayOf("Attività da fare","Appuntamento")) { _, index ->
                    edit(newEntry(if (index == 0) AgendaEntry.TASK else AgendaEntry.EVENT))
                }.setNegativeButton("Annulla", null).show()
        }
        root.addView(LinearLayout(this).apply {
            orientation = if (resources.configuration.screenWidthDp >= 360 && resources.configuration.fontScale <= 1.25f)
                LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            val wide = orientation == LinearLayout.HORIZONTAL
            addView(create, if (wide) LinearLayout.LayoutParams(0,-2,1f).apply { marginEnd = dp(4) } else LinearLayout.LayoutParams(-1,-2))
            addView(other, if (wide) LinearLayout.LayoutParams(0,-2,1f) else LinearLayout.LayoutParams(-1,-2))
        })
        root.requestFocus()
        return root
    }

    private fun refresh() {
        if (!::list.isInitialized || !::search.isInitialized) return
        viewButton.text = "Vista: ${modeLabel(filter)} ▾"
        list.removeAllViews()
        val now = System.currentTimeMillis()
        val query = search.text.toString().trim()
        val entries = runCatching { store.list() }.getOrElse {
            message("Archivio non leggibile. Nessun dato è stato cancellato.")
            return
        }
        val calendarMode = filter == "Settimana" || filter == "Mese"
        if (calendarMode) {
            list.addView(AgendaCalendar.panel(
                context = this, mode = filter, anchor = periodAnchor, selected = selectedDay,
                items = entries.filter(::relevant),
                sourceDates = sourceSnapshot.deadlines.map { it.dateAt },
                onMove = { offset ->
                    periodAnchor = AgendaCalendar.moved(filter, periodAnchor, offset)
                    selectedDay = null
                    refresh()
                },
                onSelect = { day -> selectedDay = day; refresh() }
            ))
        }
        val rows: List<AgendaOccurrence> = if (calendarMode) {
            val (begin, end) = AgendaCalendar.bounds(filter, periodAnchor)
            entries.flatMap { AgendaCalendar.occurrences(it, begin, end) }
                .filter { selectedDay == null || AgendaCalendar.midnight(it.at) == selectedDay }
        } else entries.map { AgendaOccurrence(it, it.dueAt) }
        val filtered = rows.filter { (entry, at) ->
            relevant(entry) && (query.isBlank() || listOf(entry.title, entry.body).any { it.contains(query, true) }) &&
                when (filter) {
                    "Note" -> entry.kind == AgendaEntry.NOTE
                    "Attivita'" -> entry.kind == AgendaEntry.TASK
                    "Agenda" -> entry.kind == AgendaEntry.EVENT
                    "Settimana", "Mese" -> entry.kind != AgendaEntry.NOTE
                    "Collegati" -> true
                    else -> entry.kind != AgendaEntry.NOTE && !entry.completed &&
                        at > 0 && at < AgendaCalendar.nextDay(now)
                }
        }.sortedWith(compareBy<AgendaOccurrence> { if (it.at > 0) it.at else Long.MAX_VALUE }
            .thenByDescending { it.entry.priority == AgendaEntry.HIGH })
        val header = when (filter) {
            "Oggi" -> "SCADENZE E IMPEGNI"
            "Collegati" -> "APPUNTI E ATTIVITÀ COLLEGATE"
            "Settimana" -> "PROGRAMMA SETTIMANALE"
            "Mese" -> "PROGRAMMA MENSILE"
            "Attivita'" -> "ATTIVITÀ"
            "Note" -> "APPUNTI"
            else -> "APPUNTAMENTI"
        }
        list.addView(TextView(this).apply {
            text = header + " · " + filtered.size
            textSize = GeType.EYEBROW
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Ge360Brand.PrimaryDark)
            setPadding(0, dp(10), 0, dp(8))
        })
        if (filtered.isEmpty()) list.addView(TextView(this).apply {
            text = if (filter == "Oggi") "Nessun impegno da ricordare oggi."
                else if (filter == "Note") "Nessuna nota. Tocca + Nuova nota per iniziare."
                else "Nessun elemento per questa selezione."
            textSize = GeType.BODY
            setTextColor(Ge360Brand.TextSecondary)
            setPadding(dp(13), dp(18), dp(13), dp(18))
        })
        filtered.forEach { occurrence ->
            list.addView(entryCard(occurrence.entry, now, occurrence.at), LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(9) })
        }
        renderSources(query, now)
    }

    private fun renderSources(query: String, now: Long) {
        if (sourceLoading) list.addView(TextView(this).apply {
            text = "Aggiornamento scadenze da Clienti e Cantieri…"
            textSize = GeType.BODY_SM
        })
        sourceSnapshot.warnings.forEach { warning ->
            list.addView(TextView(this).apply {
                text = warning + " · i dati locali non sono stati modificati"
                textSize = GeType.BODY_SM
                setTextColor(Ge360Brand.PrimaryDark)
            })
        }
        val sources = sourceSnapshot.deadlines.filter { source ->
            (query.isBlank() || listOf(source.title, source.subtitle).any { it.contains(query, true) }) &&
                when (filter) {
                    "Settimana", "Mese" -> {
                        val (first, last) = AgendaCalendar.bounds(filter, periodAnchor)
                        source.dateAt >= first && source.dateAt < last &&
                            (selectedDay == null || AgendaCalendar.midnight(source.dateAt) == selectedDay)
                    }
                    "Oggi" -> source.dateAt > 0 && source.dateAt < AgendaCalendar.nextDay(now)
                    "Note" -> source.sourceType == AgendaSourceDeadline.JOB_WORKFLOW_NOTE
                    "Attivita'" -> source.sourceType != AgendaSourceDeadline.JOB_WORKFLOW_NOTE
                    "Agenda" -> source.dateAt > 0
                    else -> true
                }
        }
        if (sources.isEmpty()) return
        list.addView(TextView(this).apply {
            text = "SCADENZE GIÀ REGISTRATE · " + sources.size
            textSize = GeType.EYEBROW
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Ge360Brand.PrimaryDark)
            setPadding(0, dp(16), 0, dp(7))
        })
        sources.forEach { source ->
            list.addView(MaterialCardView(this).apply {
                applyGe360Card()
                isClickable = true
                isFocusable = true
                setOnClickListener { openOriginal(source) }
                addView(LinearLayout(this@AgendaActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(14), dp(12), dp(14), dp(12))
                    addView(TextView(this@AgendaActivity).apply {
                        text = source.title
                        setTypeface(typeface, Typeface.BOLD)
                        textSize = 15f
                        setTextColor(Ge360Brand.ForestDark)
                    })
                    addView(TextView(this@AgendaActivity).apply {
                        text = (if (source.dateAt > 0L) SimpleDateFormat("dd/MM/yyyy", Locale.ITALY).format(Date(source.dateAt)) else "Senza data") +
                            " · " + source.subtitle + "\nApri scheda originale ›"
                        textSize = GeType.BODY_SM
                        setTextColor(Ge360Brand.TextSecondary)
                    })
                })
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(9) })
        }
    }

    private fun openOriginal(source: AgendaSourceDeadline) {
        val destination = if (source.sourceType == AgendaSourceDeadline.CLIENT_FACT) {
            Intent(this, ClientsActivity::class.java)
                .putExtra(Ge360Contracts.EXTRA_CLIENT_ID, source.clientGe360Id)
        } else {
            Intent(Ge360Contracts.ACTION_OPEN_JOBSITE).apply {
                setPackage(packageName)
                putExtra(Ge360Contracts.EXTRA_JOBSITE_ID, source.jobsiteGe360Id)
            }
        }
        if (destination.resolveActivity(packageManager) != null) startActivity(destination)
        else message("Scheda originale non disponibile in questa versione")
    }

    private fun entryCard(entry: AgendaEntry, now: Long, shownAt: Long = entry.dueAt): View = MaterialCardView(this).apply {

        applyGe360Card()
        isClickable = true
        isFocusable = true
        setOnClickListener { edit(entry) }
        setOnLongClickListener { actions(entry); true }
        val inner = LinearLayout(this@AgendaActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(14))
        }
        inner.addView(TextView(this@AgendaActivity).apply {
            text = entry.title + if (entry.completed) "  ✓" else ""
            textSize = 16f
            setTextColor(Ge360Brand.ForestDark)
            setTypeface(typeface, Typeface.BOLD)
        })
        if (entry.body.isNotBlank()) inner.addView(TextView(this@AgendaActivity).apply {
            text = entry.body
            maxLines = 3
            textSize = 13f
            setTextColor(Ge360Brand.TextSecondary)
            setPadding(0, dp(3), 0, dp(7))
        })
        val meta = mutableListOf(
            when (entry.kind) {
                AgendaEntry.NOTE -> "Nota"
                AgendaEntry.TASK -> "Attivita'"
                else -> "Appuntamento"
            }
        )
        if (shownAt > 0) meta.add(formatter.format(Date(shownAt)))
        if (entry.repeat != AgendaEntry.REPEAT_NONE) meta.add("Ricorrente")
        if (entry.reminderEnabled) meta.add("Avviso attivo")
        if (shownAt in 1 until now && !entry.completed) meta.add("IN RITARDO")
        if (entry.priority == AgendaEntry.HIGH) meta.add("Priorita' alta")
        if (entry.scope == AgendaEntry.PRIVATE) meta.add("Privato")
        if (entry.clientGe360Id.isNotEmpty()) meta.add("Cliente collegato")
        if (entry.jobsiteGe360Id.isNotEmpty()) meta.add("Cantiere collegato")
        inner.addView(TextView(this@AgendaActivity).apply {
            text = meta.joinToString("  ·  ")
            textSize = GeType.EYEBROW
            setTextColor(Ge360Brand.PrimaryDark)
        })
        inner.addView(geSecondaryButton("⋯ Opzioni") { actions(entry) })
        addView(inner)
    }

    private fun actions(entry: AgendaEntry) {
        val options = mutableListOf("Modifica")
        if (entry.kind != AgendaEntry.NOTE) options += if (entry.completed) "Riapri" else if (entry.repeat != AgendaEntry.REPEAT_NONE) "Completa la prossima occorrenza" else "Completa"
        if (entry.kind == AgendaEntry.NOTE) options += "Trasforma in attivita'"
        options += "Elimina"
        MaterialAlertDialogBuilder(this)
            .setTitle(entry.title)
            .setItems(options.toTypedArray()) { _, index ->
                when (options[index]) {
                    "Modifica" -> edit(entry)
                    "Completa", "Completa la prossima occorrenza" -> runAction { store.setCompleted(entry.id, true) }
                    "Riapri" -> runAction { store.setCompleted(entry.id, false) }
                    "Trasforma in attivita'" -> runAction {
                        store.promoteNote(entry.id)
                        filter = "Attivita'"
                    }
                    "Elimina" -> MaterialAlertDialogBuilder(this)
                        .setTitle("Eliminare questo elemento?")
                        .setMessage("Questa operazione non si puo' annullare. La nota originale non viene eliminata convertendola in attivita'.")
                        .setNegativeButton("Annulla", null)
                        .setPositiveButton("Elimina") { _, _ -> runAction { store.delete(entry.id) } }
                        .show()
                }
            }.show()
    }

    private fun runAction(action: () -> Unit) {
        runCatching(action).onFailure { message(it.message ?: "Impossibile completare l'operazione") }
        refresh()
    }

    private fun edit(entry: AgendaEntry) {
        var dueAt = entry.dueAt
        var durationMinutes = entry.durationMinutes
        var clientId = entry.clientGe360Id
        var jobsiteId = entry.jobsiteGe360Id
        var repeatRule = entry.repeat
        var leadMinutes = entry.reminderLeadMinutes
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(GeSpace.LG), dp(GeSpace.SM), dp(GeSpace.LG), dp(GeSpace.MD))
        }
        val title = EditText(this).apply {
            applyGe360Input()
            hint = if (entry.kind == AgendaEntry.NOTE) "Cosa vuoi ricordare?" else if (entry.kind == AgendaEntry.EVENT) "Con chi o dove?" else "Cosa devi fare?"
            isSingleLine = true
            setText(entry.title)
        }
        form.geLabeledField("Titolo", title)
        val advanced = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val body = EditText(this).apply {
            applyGe360Input()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 2
            maxLines = 6
            gravity = Gravity.TOP
            setText(entry.body)
        }
        form.geLabeledField("Dettagli (facoltativi)", body)
        val dateButton = MaterialButton(this).apply {
            text = if (dueAt == 0L) "＋ Imposta data e ora" else formatter.format(Date(dueAt))
            isAllCaps = false
        }
        val removeDate = geSecondaryButton("Rimuovi data") {}
        fun updateDateControls() {
            dateButton.text = if (dueAt == 0L) "＋ Imposta data e ora" else formatter.format(Date(dueAt))
            removeDate.visibility = if (dueAt > 0L) View.VISIBLE else View.GONE
        }
        removeDate.setOnClickListener { dueAt = 0L; updateDateControls() }
        dateButton.setOnClickListener {
            val c = Calendar.getInstance().apply { if (dueAt > 0) timeInMillis = dueAt }
            DatePickerDialog(this, { _, year, month, day ->
                val selected = Calendar.getInstance().apply {
                    set(year, month, day, 9, 0, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                TimePickerDialog(this, { _, hour, minute ->
                    selected.set(Calendar.HOUR_OF_DAY, hour)
                    selected.set(Calendar.MINUTE, minute)
                    dueAt = selected.timeInMillis
                    updateDateControls()
                }, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), true).show()
            }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).show()
        }
        dateButton.applyGe360Secondary()
        val quickDates = geSecondaryButton("Oggi / domani") {
            val zone = java.time.ZoneId.systemDefault()
            val now = System.currentTimeMillis()
            val values = listOf(0L, 1L).map { GeSmartEntryPolicy.quickDueAt(now, dueAt, it, zone) }
            val labels = arrayOf("Oggi · " + formatter.format(Date(values[0])),
                "Domani · " + formatter.format(Date(values[1])))
            MaterialAlertDialogBuilder(this).setTitle("Scegli una scadenza")
                .setItems(labels) { _, i ->
                    dueAt = values[i]
                    updateDateControls()
                }.setNegativeButton("Annulla", null).show()
        }
        val durationButton = geSecondaryButton("Durata: " + (if(durationMinutes==0) "non impostata" else "$durationMinutes min")) {}
        durationButton.setOnClickListener {
            val choices = listOf(0,15,30,45,60,90,120,180,240,480,1440,2880,4320,10080)
            MaterialAlertDialogBuilder(this).setTitle("Durata impegno")
                .setItems(choices.map { if(it==0) "Non impostata" else if(it>=1440) "${it/1440} giorni" else "$it min" }.toTypedArray()) { _,i ->
                    durationMinutes=choices[i]
                    durationButton.text="Durata: "+(if(durationMinutes==0) "non impostata" else "$durationMinutes min")
                }.setNegativeButton("Annulla",null).show()
        }
        val dateGroup = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(dateButton)
            addView(quickDates)
            if (entry.kind != AgendaEntry.NOTE) addView(durationButton)
            if (entry.kind != AgendaEntry.EVENT) addView(removeDate)
        }
        if (entry.kind == AgendaEntry.NOTE && dueAt == 0L) advanced.addView(dateGroup) else form.addView(dateGroup)
        updateDateControls()
        val high = CheckBox(this).apply { text = "Priorita' alta"; isChecked = entry.priority == AgendaEntry.HIGH }
        val privateScope = CheckBox(this).apply { text = "Privato (non inviare al Data Hub)"; isChecked = entry.scope == AgendaEntry.PRIVATE }
        advanced.addView(high)
        form.addView(privateScope)
        val notifyMe = CheckBox(this).apply {
            text = "Notifica sul telefono"
            isChecked = entry.reminderEnabled ||
                (entry.kind == AgendaEntry.EVENT && entry.title.isBlank())
        }
        if (entry.kind != AgendaEntry.NOTE) {
            val labels = arrayOf("Non ripetere", "Ogni giorno", "Ogni settimana", "Ogni mese")
            val options = AgendaEntry.REPEAT_OPTIONS
            advanced.addView(MaterialButton(this).apply {
                applyGe360Secondary()
                text = "Ripeti: " + labels[options.indexOf(repeatRule).coerceAtLeast(0)]
                isAllCaps = false
                setOnClickListener {
                    val control = this
                    MaterialAlertDialogBuilder(this@AgendaActivity)
                        .setTitle("Ripetizione")
                        .setItems(labels) { _, index ->
                            repeatRule = options[index]
                            control.text = "Ripeti: " + labels[index]
                        }.show()
                }
            })
            form.addView(notifyMe)
            val times = listOf(0, 15, 60, 1440)
            val descriptions = arrayOf("All'orario", "15 minuti prima", "1 ora prima", "1 giorno prima")
            advanced.addView(MaterialButton(this).apply {
                applyGe360Secondary()
                text = "Avvisa: " + descriptions[times.indexOf(leadMinutes).coerceAtLeast(0)]
                isAllCaps = false
                setOnClickListener {
                    val control = this
                    MaterialAlertDialogBuilder(this@AgendaActivity)
                        .setTitle("Anticipo del promemoria")
                        .setItems(descriptions) { _, index ->
                            leadMinutes = times[index]
                            control.text = "Avvisa: " + descriptions[index]
                        }.show()
                }
            })
        }
        val clientButton = MaterialButton(this).apply { text = if (clientId.isEmpty()) "Collega cliente (facoltativo)" else "Cliente collegato ✓" }
        clientButton.setOnClickListener {
            runCatching {
                val clients = ClientStore(this)
                val options = try { clients.search().filter { it.ge360Id.isNotBlank() } } finally { clients.close() }
                val labels = listOf("Nessuno") + options.map {
                    listOf(it.fullName(), it.phone, it.address).filter { part -> part.isNotBlank() }.joinToString(" · ")
                }
                val selected = if (clientId.isBlank()) 0 else options.indexOfFirst { it.ge360Id == clientId }.let { if (it < 0) -1 else it + 1 }
                geSearchChoice("Collega cliente", labels, selected, fixedCount = 1) { idx ->
                    clientId = if (idx == 0) "" else options[idx - 1].ge360Id
                    clientButton.text = if (idx == 0) "Collega cliente (facoltativo)" else options[idx - 1].fullName()
                }
            }.onFailure { message("Clienti non disponibili") }
        }
        clientButton.applyGe360Secondary()
        advanced.addView(clientButton)
        val jobButton = MaterialButton(this).apply { text = if (jobsiteId.isEmpty()) "Collega cantiere (facoltativo)" else "Cantiere collegato ✓" }
        jobButton.setOnClickListener {
            runCatching {
                val jobs = JobsiteStore(this)
                val options = try { jobs.list().filter { it.ge360Id.isNotBlank() } } finally { jobs.close() }
                val labels = listOf("Nessuno") + options.map {
                    listOf(it.displayTitle(), it.code, it.address).filter { part -> part.isNotBlank() }.distinct().joinToString(" · ")
                }
                val selected = if (jobsiteId.isBlank()) 0 else options.indexOfFirst { it.ge360Id == jobsiteId }.let { if (it < 0) -1 else it + 1 }
                geSearchChoice("Collega cantiere", labels, selected, fixedCount = 1) { idx ->
                    jobsiteId = if (idx == 0) "" else options[idx - 1].ge360Id
                    jobButton.text = if (idx == 0) "Collega cantiere (facoltativo)" else options[idx - 1].displayTitle()
                }
            }.onFailure { message("Cantieri non disponibili") }
        }
        jobButton.applyGe360Secondary()
        advanced.addView(jobButton)
        val hasAdvanced = entry.priority == AgendaEntry.HIGH || entry.repeat != AgendaEntry.REPEAT_NONE ||
            entry.reminderLeadMinutes > 0 || entry.clientGe360Id.isNotBlank() || entry.jobsiteGe360Id.isNotBlank()
        geAdvancedSection(form, advanced, hasAdvanced, "Collegamenti e priorità")
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle((if (entry.title.isBlank()) "Nuovo" else "Modifica") + when (entry.kind) {
                AgendaEntry.NOTE -> " · Nota"
                AgendaEntry.TASK -> " · Attività"
                else -> " · Appuntamento"
            })
            .setView(ScrollView(this).apply { addView(form) })
            .setPositiveButton("Salva", null)
            .setNegativeButton("Annulla", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val textTitle = title.text.toString().trim().ifEmpty {
                    body.text.toString().trim().lineSequence().firstOrNull().orEmpty().take(80)
                }
                if (textTitle.isBlank()) { title.error = "Inserisci un testo"; return@setOnClickListener }
                if (entry.kind == AgendaEntry.EVENT && dueAt == 0L) {
                    message("Scegli data e ora dell'appuntamento")
                    return@setOnClickListener
                }
                if (repeatRule != AgendaEntry.REPEAT_NONE && dueAt <= 0) {
                    message("Imposta una data per la ripetizione")
                    return@setOnClickListener
                }
                if (entry.kind != AgendaEntry.NOTE && notifyMe.isChecked && dueAt <= 0) {
                    message("Imposta una data per ricevere l'avviso")
                    return@setOnClickListener
                }
                val day = if (repeatRule == AgendaEntry.REPEAT_MONTHLY && dueAt > 0) {
                    entry.repeatAnchorDay.takeIf { it in 1..31 && entry.dueAt == dueAt }
                        ?: Calendar.getInstance().apply { timeInMillis = dueAt }.get(Calendar.DAY_OF_MONTH)
                } else 0
                runCatching {
                    store.save(entry.copy(
                        title = textTitle, body = body.text.toString().trim(),
                        dueAt = dueAt, durationMinutes = if(dueAt>0 && entry.kind!=AgendaEntry.NOTE) durationMinutes else 0, priority = if (high.isChecked) AgendaEntry.HIGH else AgendaEntry.NORMAL,
                        scope = if (privateScope.isChecked) AgendaEntry.PRIVATE else AgendaEntry.WORK,
                        clientGe360Id = clientId, jobsiteGe360Id = jobsiteId,
                        repeat = repeatRule, repeatAnchorDay = day,
                        reminderEnabled = entry.kind != AgendaEntry.NOTE && notifyMe.isChecked,
                        reminderLeadMinutes = leadMinutes
                    ))
                }.onSuccess {
                        filter = if (hasContext) "Collegati" else when (entry.kind) {
                            AgendaEntry.NOTE -> "Note"
                            AgendaEntry.TASK -> "Attivita'"
                            else -> "Agenda"
                        }
                        dialog.dismiss()
                        refresh()
                        if (entry.kind != AgendaEntry.NOTE && notifyMe.isChecked &&
                            Build.VERSION.SDK_INT >= 33 &&
                            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
                        }
                    }
                    .onFailure { message(it.message ?: "Salvataggio non riuscito") }
            }
        }
        dialog.show()
    }

    private fun message(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    private fun dp(v: Int) = (resources.displayMetrics.density * v).toInt()

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_NOTIFICATIONS) {
            runCatching { AgendaReminderScheduler.reschedule(applicationContext) }
            if (!AgendaReminderScheduler.notificationsAllowed(this)) {
                message("Le notifiche sono disattivate, ma gli impegni restano salvati.")
            }
        }
    }

    companion object {
        const val EXTRA_CREATE_KIND = Ge360Contracts.EXTRA_AGENDA_CREATE_KIND
        const val EXTRA_EDIT_ENTRY_ID = "ge360.agenda.edit_entry_id"
        const val EXTRA_INITIAL_DUE_AT = "ge360.agenda.initial_due_at"
        private const val REQUEST_NOTIFICATIONS = 7004
    }
}
