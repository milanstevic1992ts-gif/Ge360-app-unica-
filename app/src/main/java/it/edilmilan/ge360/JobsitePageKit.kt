package it.edilmilan.ge360

import android.app.Activity
import android.content.Intent
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import androidx.core.widget.doAfterTextChanged
import it.edilmilan.ge360.attrezzi.JobResource
import it.edilmilan.ge360.attrezzi.ResourceKind
import it.edilmilan.ge360.cantieri.JobsiteProgressActivity
import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.centrocantiere.JobsiteTodoActivity
import it.edilmilan.ge360.centrocantiere.JobsiteTodoPolicy
import it.edilmilan.ge360.centrocantiere.JobsiteWorkflowStore
import it.edilmilan.ge360.core.common.Ge360Contracts
import it.edilmilan.ge360.core.common.ui.*
import it.edilmilan.ge360.galleria.GalleryActivity
import it.edilmilan.ge360.giornata.JobsiteLaborActivity
import it.edilmilan.ge360.spese.ExpensesActivity
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

// Pezzi comuni alle quattro pagine del cantiere e alla chiusura giornata.

internal val pageDay = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ITALIAN)

/** Apre una schermata gia' esistente su questo cantiere. */
internal fun Activity.openOn(site: JobsiteRecord, target: Class<*>, extras: Intent.() -> Unit = {}) =
    startActivity(Intent(this, target)
        .putExtra(Ge360Contracts.EXTRA_JOBSITE_ID, site.ge360Id)
        .putExtra(Ge360Contracts.EXTRA_JOBSITE_LOCAL_ID, site.id)
        .putExtra(Ge360Contracts.EXTRA_JOBSITE_CODE, site.code)
        .putExtra(JobsiteProgressActivity.EXTRA_JOB_ID, site.ge360Id)
        .apply(extras))

internal fun Activity.openCamera(site: JobsiteRecord) =
    openOn(site, GalleryActivity::class.java) { putExtra(GalleryActivity.EXTRA_CAPTURE_NOW, true) }

internal fun Activity.openNewExpense(site: JobsiteRecord) =
    openOn(site, ExpensesActivity::class.java) { putExtra(ExpensesActivity.EXTRA_NEW_EXPENSE, true) }

/** Card con le voci da spuntare direttamente in pagina. */
internal fun LiveJobsite.taskCard(title: String, subtitle: String, tasks: List<SiteDayPlanner.Task>, showPhase: Boolean = false,
                                  extra: (LinearLayout) -> Unit = {}): View =
    screen.geSectionCard(title, subtitle) { card ->
        tasks.forEach { task ->
            val detail = listOf(if (showPhase) task.phase + (task.start?.let { (if ((task.end ?: it).isBefore(SiteDayStore.today())) " · era per " else " · entro ") + (task.end ?: it).format(pageDay) } ?: "") else "",
                if (task.status == BLOCKED) "Bloccata" else "",
                if (task.photoRequired && !task.done) "Serve una foto" else "",
                if (task.documentRequired && !task.done) "Serve un documento, per esempio il FIR" else "").filter { it.isNotBlank() }.joinToString(" · ")
            card.addView(screen.geCheckRow(task.title, detail, task.done) {
                write({ SiteDayStore.setTaskDone(context, id, task.id, !task.done) }) {}
            })
        }
        extra(card)
    }.apply { layoutParams = screen.geButtonParams(GeSpace.MD) }

private const val BLOCKED = "Bloccato"

/** Una persona per volta: assente, mezza o intera, poi che lavoro ha fatto. Disegno: Figma, «Chi ha fatto cosa». */
internal fun LiveJobsite.presenceRows(body: LinearLayout, site: JobsiteRecord, people: List<JobsiteDayStore.Person>, day: LocalDate,
                                      works: JobsiteToday.DayWorks) = with(screen) {
    if (people.isEmpty()) body.addView(geSignatureText("Nessun operatore attivo. Aggiungilo da Collaboratori.", GeType.BODY))
    val choices = linkedMapOf("Assente" to 0.0, "Mezza" to JobsiteToday.HALF, "Intera" to JobsiteToday.FULL)
    people.forEach { person ->
        val state = when {
            person.timer -> "Ore già registrate con il timer"
            person.hours != null -> "Segnata: " + JobsiteToday.hours(person.hours)
            person.planned -> "Previsto oggi, da segnare"
            else -> "Non segnato"
        }
        body.addView(geSectionCard(person.record.name, state) { card ->
            when {
                person.timer -> card.addView(geSecondaryButton("Vedi ore") { openOn(site, JobsiteLaborActivity::class.java) })
                !person.rated -> {
                    card.addView(geSignatureText("Manca la paga giornaliera.", GeType.BODY_SM))
                    card.addView(geSecondaryButton("Imposta paga e presenza") { openOn(site, JobsiteLaborActivity::class.java) })
                }
                else -> {
                    val work = JobsiteToday.workOf(person.note, works.all)
                    card.addView(geFilterRow(choices.keys.toList(), choices.entries.firstOrNull { it.value == person.hours }?.key.orEmpty()) { choice ->
                        val hours = choices.getValue(choice)
                        // Con una sola fase in programma il lavoro e' gia' chiaro: si puo' sempre cambiare.
                        val only = works.today.singleOrNull()?.takeIf { work.isBlank() && person.hours == null }
                        if (hours > 0 || person.hours != null) write({
                            JobsiteDayStore.setPresence(context, site, person.record, day, hours, works.all, only)
                        }) {}
                    })
                    val hours = person.hours ?: 0.0
                    if (hours > 0 && works.all.isNotEmpty()) {
                        card.addView(geFieldLabel("Che lavoro ha fatto?"))
                        card.addView(geFilterRow(works.all, work) { choice ->
                            write({ JobsiteDayStore.setPresence(context, site, person.record, day, hours, works.all, choice) }) {}
                        })
                    }
                }
            }
        }.apply { layoutParams = geButtonParams(GeSpace.SM) })
    }
}

/**
 * «Serve in cantiere»: si scrive tutto su una riga e diventa una lista da spuntare.
 * Il tasto a destra dice se va portato o comprato, e lo cambia.
 */
internal fun LiveJobsite.needsCard(site: JobsiteRecord, needs: List<JobResource>): View = with(screen) {
    val siteId = site.ge360Id // dentro le righe «id» sarebbe quello della View
    val open = needs.count { !SiteDayStore.needDone(it) }
    geSectionCard("Serve in cantiere", if (open == 0) "Scrivi tutto insieme: colla, metro, cacciavite" else if (open == 1) "1 cosa" else "$open cose") { card ->
        val input = geInput("Cosa serve?", inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, initial = needsDraft)
        fun add() {
            val text = input.text.toString()
            if (text.isBlank()) { input.error = "Scrivi cosa serve"; return }
            write({
                val rows = NeedsText.parse(text, SiteDayStore.knownNames(context))
                require(rows.isNotEmpty()) { "Scrivi cosa serve" }
                SiteDayStore.addNeeds(context, site, rows)
                needsDraft = ""
            }) {}
        }
        input.doAfterTextChanged { needsDraft = it.toString() }
        input.imeOptions = EditorInfo.IME_ACTION_DONE
        input.setOnEditorActionListener { _, action, _ -> if (action == EditorInfo.IME_ACTION_DONE) { add(); true } else false }
        card.addView(input, geButtonParams(GeSpace.SM))
        card.addView(geSoftButton("Aggiungi") { add() }, geButtonParams(GeSpace.SM))
        needs.forEach { row ->
            val done = SiteDayStore.needDone(row)
            val state = SiteDayPlanner.stateOf(row.status)
            val quantity = if (row.quantity == 1.0 && row.unit == "pz") "" else SiteDayPlanner.number(row.quantity) + " " + row.unit
            card.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                addView(geCheckRow(row.name, quantity, done) {
                    val back = if (row.kind == ResourceKind.TOOL) SiteDayPlanner.State.TO_LOAD else SiteDayPlanner.State.TO_BUY
                    write({ SiteDayStore.setNeed(context, siteId, row.id, if (done) back else SiteDayPlanner.State.ON_SITE) }) {}
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                if (!done) addView(geLinkButton(if (state == SiteDayPlanner.State.TO_LOAD) "Da portare" else state.label) { needSheet(row, state) },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            })
        }
    }.apply { layoutParams = geButtonParams(GeSpace.MD) }
}

private fun LiveJobsite.needSheet(row: JobResource, state: SiteDayPlanner.State) = with(screen) {
    geBottomSheet(row.name, "Dove la prendi?") { body, sheet ->
        listOf(SiteDayPlanner.State.TO_LOAD to "Ce l'ho, è da portare", SiteDayPlanner.State.TO_BUY to "È da comprare").forEach { (choice, label) ->
            body.addView((if (choice == state) gePrimaryButton("✓ $label") { sheet.dismiss() } else geSecondaryButton(label) {
                write({ SiteDayStore.setNeed(context, id, row.id, choice) }) { sheet.dismiss() }
            }), geButtonParams(GeSpace.SM))
        }
        body.addView(geLinkButton("Togli dalla lista") { write({ SiteDayStore.removeNeed(context, id, row.id) }) { sheet.dismiss() } }, geButtonParams(GeSpace.MD))
    }.show()
}

/** Gli appunti si leggono in pagina: prima le cose da fare, poi gli ultimi due appunti. */
internal fun LiveJobsite.notesBlock(body: LinearLayout, site: JobsiteRecord, data: JobsiteDayStore.Read) = with(screen) {
    if (data.todos.isEmpty() && data.notes.isEmpty()) return@with
    body.addView(geSectionLabel("Appunti e da fare"))
    if (data.todos.isNotEmpty()) body.addView(taskCard("Da fare", "", data.todos.take(MAX_TODOS), showPhase = true))
    data.notes.take(MAX_NOTES).forEach { note ->
        body.addView(geStatusRow(note.text, (if (note.pinned) "Importante · " else "") + stampText(note.updatedAt), "›",
            if (note.pinned) GeTone.ACCENT else GeTone.NEUTRAL) { JobsiteTodoActivity.open(this, site) })
    }
    val hidden = maxOf(0, data.todos.size - MAX_TODOS) + maxOf(0, data.notes.size - MAX_NOTES)
    if (hidden > 0) body.addView(geLinkButton("Vedi tutti (altri $hidden)") { JobsiteTodoActivity.open(this, site) })
}

internal const val MAX_TODOS = 3
private const val MAX_NOTES = 2

/** Appunto veloce, o cosa da fare che resta in lista finche' non la spunti. */
internal fun LiveJobsite.noteSheet(site: JobsiteRecord) = with(screen) {
    geBottomSheet("Nota", site.displayTitle()) { body, sheet ->
        val kinds = listOf("Appunto", "Cosa serve", "Da fare", "Burocrazia")
        var kind = kinds.first()
        body.addView(geFilterRow(kinds, kind) { kind = it })
        val text = geInput("Scrivi qui", singleLine = false, inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        body.addView(text, geButtonParams(GeSpace.MD))
        body.addView(gePrimaryButton("Salva") {
            val value = text.text.toString().trim()
            if (value.isBlank()) { text.error = "Scrivi qualcosa"; return@gePrimaryButton }
            val chosen = kind
            write({
                if (chosen == "Cosa serve") SiteDayStore.addNeeds(context, site, NeedsText.parse(value, SiteDayStore.knownNames(context)))
                else JobsiteWorkflowStore(context).use { store ->
                    if (chosen == kinds.first()) store.addNote(site.ge360Id, value)
                    else store.addTodo(site, value, if (chosen == "Burocrazia") JobsiteTodoPolicy.PHASE_PAPER else JobsiteTodoPolicy.PHASE_PRACTICAL, null)
                }
            }) { sheet.dismiss() }
        }, geButtonParams(GeSpace.MD))
    }.show()
}

/** Riga che porta a una schermata. */
internal fun Activity.linkRow(title: String, detail: String, value: String = "›", onClick: () -> Unit): View =
    geStatusRow(title, detail, value, GeTone.NEUTRAL, onClick)

internal fun LinearLayout.gap(space: Int = GeSpace.SM) = addView(View(context), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, context.dp(space)))
