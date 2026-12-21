package it.edilmilan.ge360

import android.app.Activity
import android.content.Intent
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import it.edilmilan.ge360.cantieri.JobsiteProgressActivity
import it.edilmilan.ge360.cantieri.JobsiteRecord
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
            val detail = listOf(if (showPhase) task.phase + (task.start?.let { " · era per " + (task.end ?: it).format(pageDay) } ?: "") else "",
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

/** Una persona per volta: assente, mezza o intera, con un tocco. */
internal fun LiveJobsite.presenceRows(body: LinearLayout, site: JobsiteRecord, people: List<JobsiteDayStore.Person>, day: LocalDate) = with(screen) {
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
                else -> card.addView(geFilterRow(choices.keys.toList(), choices.entries.firstOrNull { it.value == person.hours }?.key.orEmpty()) { choice ->
                    val hours = choices.getValue(choice)
                    if (hours > 0 || person.hours != null) write({ JobsiteDayStore.setPresence(context, site, person.record, day, hours) }) {}
                })
            }
        }.apply { layoutParams = geButtonParams(GeSpace.SM) })
    }
}

/** Appunto veloce, o cosa da fare che resta in lista finche' non la spunti. */
internal fun LiveJobsite.noteSheet(site: JobsiteRecord) = with(screen) {
    geBottomSheet("Nota", site.displayTitle()) { body, sheet ->
        val kinds = listOf("Appunto", "Da fare", "Burocrazia")
        var kind = kinds.first()
        body.addView(geFilterRow(kinds, kind) { kind = it })
        val text = geInput("Scrivi qui", singleLine = false, inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        body.addView(text, geButtonParams(GeSpace.MD))
        body.addView(gePrimaryButton("Salva") {
            val value = text.text.toString().trim()
            if (value.isBlank()) { text.error = "Scrivi qualcosa"; return@gePrimaryButton }
            val chosen = kind
            write({
                JobsiteWorkflowStore(context).use { store ->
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
