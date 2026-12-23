package it.edilmilan.ge360

import android.widget.LinearLayout
import it.edilmilan.ge360.JobsiteToday.Kind
import it.edilmilan.ge360.centrocantiere.JobsiteCenterActivity
import it.edilmilan.ge360.centrocantiere.JobsiteTaskPlanActivity
import it.edilmilan.ge360.centrocantiere.JobsiteTodoActivity
import it.edilmilan.ge360.core.common.JobsiteFlow
import it.edilmilan.ge360.core.common.WorkCalendar
import it.edilmilan.ge360.core.common.ui.*
import it.edilmilan.ge360.scanner.FirActivity
import java.time.temporal.ChronoUnit

/**
 * «Oggi»: la pagina che si apre per prima. Dall'alto: cosa fare, cosa serve, quattro tasti
 * per registrare, appunti, solo gli avvisi che chiedono qualcosa, chiusura giornata.
 */
internal fun LiveJobsite.renderToday(body: LinearLayout, data: JobsiteDayStore.Read) = with(screen) {
    val site = data.live.site
    val today = data.live.today
    val focus = data.focus

    // 1. Cosa fare
    data.live.progress?.let { percent ->
        body.addView(geSignatureText("Avanzamento $percent%", GeType.BODY, true).apply { setPadding(0, dp(GeSpace.MD), 0, 0) })
        body.addView(geProgressLine(percent, 100, Ge360Brand.Primary))
    }
    focus.current.forEach { phase ->
        body.addView(taskCard(phase.phase, phase.dayLabel.replaceFirstChar { it.uppercase() } + if (phase.done) " · fatta" else "", phase.tasks) { card ->
            card.addView(geSecondaryButton("Materiali e fine fase") { startActivity(SiteDayPhaseActivity.launch(this, id, today, phase.phase)) })
        })
    }
    if (focus.undated.isNotEmpty()) body.addView(taskCard(focus.undated.first().phase, "Fasi senza date: questa è la prima da fare", focus.undated) { card ->
        card.addView(geSecondaryButton("Metti le date") { openOn(site, JobsiteTaskPlanActivity::class.java) })
    })
    if (focus.late.isNotEmpty()) body.addView(taskCard("Rimasti indietro", "Spunta quelli già fatti", focus.late, showPhase = true) { card ->
        card.addView(geSecondaryButton("Sposta le date") { openOn(site, JobsiteTaskPlanActivity::class.java) })
    })
    if (focus.current.isEmpty() && focus.undated.isEmpty()) {
        val next = focus.next
        val free = WorkCalendar.closureAt(today)
        when {
            free != null -> body.addView(geStatusRow("Oggi non si lavora: ${free.label}",
                next?.let { "Si riprende con ${it.phase}, ${it.first.format(pageDay)}" }.orEmpty(), "", GeTone.INFO))
            next != null -> body.addView(geStatusRow("Oggi nessuna fase in programma",
                "Prossima: ${next.phase}, ${next.first.format(pageDay)}" + when (val days = ChronoUnit.DAYS.between(today, next.first)) {
                    1L -> " (domani)"
                    else -> " (tra $days giorni)"
                }, "", GeTone.INFO))
            JobsiteToday.works(data.site).tasks.isEmpty() -> body.addView(geStatusRow("Nessun lavoro in lista",
                "Accetta un preventivo, oppure crea la checklist", "Crea", GeTone.ACCENT) { openOn(site, JobsiteCenterActivity::class.java) })
        }
    }

    // 2. Cosa serve, poi registra
    body.addView(needsCard(site, data.needs))
    body.addView(geSectionLabel("Registra"))
    val present = data.people.filter { it.timer || (it.hours ?: 0.0) > 0 }
    body.addView(geResponsiveTiles(listOf(
        geQuickTile("Foto", if (data.photos == 0) "Nessuna oggi" else "${data.photos} oggi", R.drawable.ic_today_photo) { openCamera(site) },
        geQuickTile("Presenze", if (present.isEmpty()) "Da segnare" else present.joinToString(", ") { person ->
            person.record.name + if (person.timer) "" else " " + JobsiteToday.hours(person.hours ?: 0.0)
        }, R.drawable.ic_today_people) { presenceSheet(data) },
        geQuickTile("Spesa", if (data.spent > 0) LiveRules.euro(data.spent) + " oggi" else "Nessuna oggi", R.drawable.ic_today_expense) { openNewExpense(site) },
        geQuickTile("Nota", if (data.openTodos == 0) "Appunto" else "${data.openTodos} da fare", R.drawable.ic_today_note) { noteSheet(site) })))

    notesBlock(body, site, data)

    // 3. Solo quello che serve
    body.addView(geSectionLabel("Serve la tua attenzione"))
    // I ritardi e le poche cose da fare sono gia' in alto, con le voci da spuntare.
    val alerts = data.alerts.filterNot { it.kind == Kind.LATE || it.kind == Kind.TODO && data.todos.size <= MAX_TODOS }
    if (alerts.isEmpty()) body.addView(geStatusRow("Niente in sospeso", "Nessuna rata, acquisto o documento da seguire", "", GeTone.SUCCESS))
    alerts.forEach { alert ->
        body.addView(geStatusRow(alert.title, alert.detail, alert.value.ifBlank { "›" }, if (alert.urgent) GeTone.DANGER else GeTone.ACCENT) {
            when (alert.kind) {
                Kind.LATE -> openOn(site, JobsiteTaskPlanActivity::class.java)
                Kind.RATE, Kind.EXTRA -> openPage(JobsiteFlow.MONEY)
                Kind.FIR -> openOn(site, FirActivity::class.java)
                Kind.BUY -> startActivity(PhaseSuppliesActivity.launch(this, id))
                Kind.TODO -> JobsiteTodoActivity.open(this, site)
                Kind.FINISH -> JobsiteFlow.closing?.invoke(this, id)
            }
        })
    }

    // 4. Fine giornata
    val close = { startActivity(CloseDayActivity.launch(this, id)) }
    body.addView(if (data.closed) geSecondaryButton(data.idle?.let { "Non lavorato: $it" } ?: "Giornata chiusa · rivedi") { close() } else gePrimaryButton("Chiudi la giornata") { close() },
        geButtonParams(GeSpace.XL))
}

/** Il pannello delle presenze si ridisegna dopo ogni tocco, senza chiudersi. */
private fun LiveJobsite.presenceSheet(data: JobsiteDayStore.Read) = with(screen) {
    val site = data.live.site
    val day = data.live.today
    geBottomSheet("Chi ha lavorato oggi?", site.displayTitle()) { body, sheet ->
        val rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(rows)
        body.addView(geCompactRow(
            geSecondaryButton("Altri giorni e ore") { sheet.dismiss(); openOn(site, it.edilmilan.ge360.giornata.JobsiteLaborActivity::class.java) },
            gePrimaryButton("Fatto") { sheet.dismiss() }))
        val works = JobsiteToday.dayWorks(data.site, day)
        lateinit var panel: LiveJobsite
        fun load() = geLoad({ JobsiteDayStore.people(context, id, day) }) { result ->
            result.onSuccess { people -> rows.removeAllViews(); panel.presenceRows(rows, site, people, day, works) }.onFailure { alert(it.message ?: "Squadra non leggibile") }
        }
        panel = LiveJobsite(this, rows, id, onChanged = { load() })
        panel.presenceRows(rows, site, data.people, day, works)
        // Le modifiche cambiano anche il riquadro «Presenze» della pagina.
        sheet.setOnDismissListener { reload() }
    }.show()
}
