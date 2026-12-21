package it.edilmilan.ge360.centrocantiere

import it.edilmilan.ge360.core.common.ui.GeSheetBuilder
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.speech.RecognizerIntent
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import com.google.android.material.card.MaterialCardView
import com.google.android.material.snackbar.Snackbar
import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.core.common.Ge360Contracts
import it.edilmilan.ge360.core.common.JobsiteContextPolicy
import it.edilmilan.ge360.core.common.ui.BaseGeActivity
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import it.edilmilan.ge360.core.common.ui.GeSpace
import it.edilmilan.ge360.core.common.ui.GeTouch
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.applyGe360Card
import it.edilmilan.ge360.core.common.ui.buildScreenHeaderWithSubtitle
import it.edilmilan.ge360.core.common.ui.dp
import it.edilmilan.ge360.core.common.ui.geFilterRow
import it.edilmilan.ge360.core.common.ui.geInput
import it.edilmilan.ge360.core.common.ui.gePrimaryButton
import it.edilmilan.ge360.core.common.ui.geScreen
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import it.edilmilan.ge360.core.common.ui.geSignatureText
import java.text.DateFormat
import java.time.LocalDate
import java.util.Date

/**
 * "Da fare" del cantiere: burocrazia e pratiche, cose pratiche in cantiere, appunti.
 * Usa le attività e le note del cantiere gia' esistenti: niente archivio nuovo.
 */
class JobsiteTodoActivity : BaseGeActivity() {
    private lateinit var store: JobsiteWorkflowStore
    private lateinit var jobsite: JobsiteRecord
    private lateinit var root: LinearLayout
    private lateinit var body: LinearLayout
    private var filter = JobsiteTodoPolicy.FILTER_OPEN
    private var noteInput: EditText? = null

    private val dictation = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val text = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
        if (text.isNotBlank()) noteInput?.let { input ->
            input.setText(listOf(input.text.toString().trim(), text).filter { it.isNotBlank() }.joinToString(" "))
            input.setSelection(input.text.length)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val jobs = JobsiteStore(applicationContext).managed()
        val uuid = intent.getStringExtra(Ge360Contracts.EXTRA_JOBSITE_ID).orEmpty()
        val localId = intent.getLongExtra(Ge360Contracts.EXTRA_JOBSITE_LOCAL_ID, 0L)
        val found = JobsiteContextPolicy.resolve(uuid, localId, jobs::getByGe360Id, jobs::get)
        if (found == null) {
            finish(); return
        }
        jobsite = found
        store = JobsiteWorkflowStore(applicationContext).managed()
        filter = savedInstanceState?.getString("filter") ?: JobsiteTodoPolicy.FILTER_OPEN
        root = geScreen()
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(buildScreenHeaderWithSubtitle(this, "Da fare e appunti", jobsite.displayTitle(), onBack = { finish() }))
        root.addView(geFilterRow(FILTERS.keys.toList(), FILTERS.entries.first { it.value == filter }.key) {
            filter = FILTERS.getValue(it); render()
        })
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        if (::store.isInitialized) render()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("filter", filter)
        super.onSaveInstanceState(outState)
    }

    private fun render() {
        body.removeAllViews()
        val today = LocalDate.now()
        val tasks = store.tasks(jobsite.ge360Id)
        val visible = JobsiteTodoPolicy.visible(tasks, filter)
        JobsiteTodoPolicy.PHASES.forEach { phase ->
            val open = tasks.count { it.phase == phase && JobsiteTodoPolicy.isOpen(it) }
            val rows = visible.filter { it.phase == phase }
            body.addView(card {
                addView(geSignatureText("$phase · $open da fare", GeType.H3, true))
                if (rows.isEmpty()) addView(geSignatureText("Niente qui.", GeType.BODY_SM))
                rows.forEach { addView(todoRow(it, today)) }
            })
        }
        body.addView(gePrimaryButton("+ Aggiungi cosa da fare") { addTodoDialog(null) })

        body.addView(geSignatureText("APPUNTI DEL CANTIERE", GeType.EYEBROW, true).apply { setPadding(0, dp(GeSpace.LG), 0, dp(GeSpace.XS)) })
        val input = geInput("Scrivi o detta un appunto…", singleLine = false)
        noteInput = input
        body.addView(input)
        body.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(geSecondaryButton("🎤 Detta") { dictate() }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(GeSpace.SM) })
            addView(gePrimaryButton("Salva appunto") { saveNote(input) }, LinearLayout.LayoutParams(0, -2, 1f))
        })
        val notes = store.notes(jobsite.ge360Id)
        if (notes.isEmpty()) body.addView(geSignatureText("Nessun appunto per ora.", GeType.BODY_SM))
        notes.forEach { body.addView(noteCard(it)) }
        body.addView(View(this), LinearLayout.LayoutParams(1, dp(GeSpace.XL)))
    }

    private fun card(content: LinearLayout.() -> Unit): View = MaterialCardView(this).apply {
        applyGe360Card()
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.MD) }
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(GeSpace.LG), dp(GeSpace.MD), dp(GeSpace.LG), dp(GeSpace.SM))
            content()
        })
    }

    private fun todoRow(task: WorkflowTask, today: LocalDate): View {
        val open = JobsiteTodoPolicy.isOpen(task)
        val urgent = JobsiteTodoPolicy.urgent(task, today)
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(GeTouch.COMFORTABLE)
            isClickable = true
            isFocusable = true
            contentDescription = "${task.title}, ${if (open) "da fare" else "fatta"}"
            addView(TextView(context).apply {
                text = if (open) "☐" else "☑"
                textSize = 24f
                setTextColor(if (open) Ge360Brand.TextSecondary else Ge360Brand.Success)
                setPadding(0, 0, dp(GeSpace.MD), 0)
            })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(context).apply {
                    text = task.title
                    textSize = GeType.BODY
                    setTextColor(if (open) Ge360Brand.Text else Ge360Brand.TextSecondary)
                })
                addView(TextView(context).apply {
                    text = JobsiteTodoPolicy.dueLabel(task, today)
                    textSize = GeType.BODY_SM
                    setTextColor(if (urgent) Ge360Brand.Danger else Ge360Brand.TextSecondary)
                    if (urgent) setTypeface(typeface, Typeface.BOLD)
                })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            setOnClickListener { toggle(task) }
            setOnLongClickListener { taskMenu(task); true }
        }
    }

    private fun toggle(task: WorkflowTask) {
        val previous = task.status
        val next = if (JobsiteTodoPolicy.isOpen(task)) WorkflowStatuses.DONE else WorkflowStatuses.TODO
        runCatching { store.updateStatus(task, next) }.onFailure {
            Snackbar.make(root, it.message ?: "Non salvato", Snackbar.LENGTH_LONG).show(); render(); return
        }
        render()
        Snackbar.make(root, if (next == WorkflowStatuses.DONE) "Fatta: ${task.title.take(36)}" else "Riaperta", Snackbar.LENGTH_LONG)
            .setAction("Annulla") { runCatching { store.updateStatus(task, previous) }; render() }
            .show()
    }

    private fun taskMenu(task: WorkflowTask) {
        AlertDialog.Builder(this).setTitle(task.title)
            .setItems(arrayOf("Non serve più", "Elimina")) { _, which ->
                when (which) {
                    0 -> runCatching { store.updateStatus(task, WorkflowStatuses.NOT_NEEDED) }
                    else -> AlertDialog.Builder(this).setMessage("Eliminare «${task.title}»?")
                        .setNegativeButton("Annulla", null)
                        .setPositiveButton("Elimina") { _, _ -> runCatching { store.deleteTask(task) }; render() }.show()
                }
                render()
            }.setNegativeButton("Chiudi", null).show()
    }

    private fun addTodoDialog(prefill: String?) {
        var phase = JobsiteTodoPolicy.PHASE_PAPER
        var due: LocalDate? = null
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(GeSpace.LG), dp(GeSpace.SM), dp(GeSpace.LG), 0)
        }
        val text = geInput("Es. Mandare la CILA al Comune", initial = prefill.orEmpty())
        box.addView(geFilterRow(listOf("Burocrazia", "Pratica in cantiere"), "Burocrazia") {
            phase = if (it == "Burocrazia") JobsiteTodoPolicy.PHASE_PAPER else JobsiteTodoPolicy.PHASE_PRACTICAL
        })
        box.addView(text)
        box.addView(geSignatureText("Entro quando?", GeType.BODY_SM))
        val choices = linkedMapOf<String, () -> LocalDate?>(
            "Nessuna data" to { null }, "Oggi" to { LocalDate.now() },
            "Domani" to { LocalDate.now().plusDays(1) }, "Entro 1 settimana" to { LocalDate.now().plusDays(7) }
        )
        box.addView(geFilterRow(choices.keys.toList(), "Nessuna data") { due = choices.getValue(it)() })
        val dialog = GeSheetBuilder(this).setTitle("Cosa c'è da fare").setView(box)
            .setNegativeButton("Annulla", null).setPositiveButton("Aggiungi", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val title = text.text.toString().trim()
                if (title.isBlank()) { text.error = "Scrivi cosa c'è da fare"; return@setOnClickListener }
                runCatching { store.addTodo(jobsite, title, phase, due) }
                    .onSuccess { dialog.dismiss(); filter = JobsiteTodoPolicy.FILTER_OPEN; render() }
                    .onFailure { text.error = it.message ?: "Non salvato" }
            }
        }
        dialog.show()
    }

    private fun noteCard(note: JobsiteNote): View = card {
        val when_ = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(note.createdAt))
        addView(geSignatureText(when_ + if (note.pinned) " · in evidenza" else "", GeType.CAPTION))
        addView(geSignatureText(note.text, GeType.BODY))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            fun link(label: String, run: () -> Unit) = TextView(context).apply {
                text = label
                textSize = GeType.BODY_SM
                minHeight = dp(GeTouch.MINIMUM)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 0, dp(GeSpace.LG), 0)
                setTextColor(Ge360Brand.PrimaryDark)
                setTypeface(typeface, Typeface.BOLD)
                setOnClickListener { run() }
            }
            addView(link(if (note.pinned) "Togli evidenza" else "📌 In evidenza") {
                runCatching { store.setNotePinned(note, !note.pinned) }; render()
            })
            addView(link("→ Da fare") { addTodoDialog(note.text) })
            addView(link("Elimina") {
                AlertDialog.Builder(this@JobsiteTodoActivity).setMessage("Eliminare questo appunto?")
                    .setNegativeButton("Annulla", null)
                    .setPositiveButton("Elimina") { _, _ -> runCatching { store.deleteNote(note) }; render() }.show()
            })
        })
    }.also { if (note.pinned) (it as MaterialCardView).setCardBackgroundColor(Ge360Brand.SurfaceWarm) }

    private fun saveNote(input: EditText) {
        val text = input.text.toString().trim()
        if (text.isBlank()) { input.error = "Scrivi o detta prima l'appunto"; return }
        runCatching { store.addNote(jobsite.ge360Id, text) }
            .onSuccess { input.setText(""); render(); Snackbar.make(root, "Appunto salvato", Snackbar.LENGTH_SHORT).show() }
            .onFailure { input.error = it.message ?: "Non salvato" }
    }

    private fun dictate() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "it-IT")
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "Detta l'appunto")
        try {
            dictation.launch(intent)
        } catch (_: ActivityNotFoundException) {
            Snackbar.make(root, "Dettatura non disponibile su questo telefono", Snackbar.LENGTH_LONG).show()
        }
    }

    companion object {
        private val FILTERS = linkedMapOf(
            "Da fare" to JobsiteTodoPolicy.FILTER_OPEN,
            "Fatte" to JobsiteTodoPolicy.FILTER_DONE,
            "Tutte" to JobsiteTodoPolicy.FILTER_ALL
        )

        fun open(context: Context, jobsite: JobsiteRecord) {
            context.startActivity(Intent(context, JobsiteTodoActivity::class.java)
                .putExtra(Ge360Contracts.EXTRA_JOBSITE_ID, jobsite.ge360Id)
                .putExtra(Ge360Contracts.EXTRA_JOBSITE_LOCAL_ID, jobsite.id))
        }
    }
}
