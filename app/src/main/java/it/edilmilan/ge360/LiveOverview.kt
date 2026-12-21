package it.edilmilan.ge360

import android.view.View
import android.widget.LinearLayout
import it.edilmilan.ge360.cantieri.JobsiteMilestone as Sal
import it.edilmilan.ge360.core.common.economy.EconomicEngine as Money
import it.edilmilan.ge360.core.common.ui.*
import it.edilmilan.ge360.LiveRules.euro
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

internal val liveDate = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ITALY)
internal fun stampText(at: Long): String = Instant.ofEpochMilli(at).atZone(LiveJobsite.zone).format(liveDate)

internal fun LiveJobsite.renderOverview(body: LinearLayout, data: LiveDataSet) = with(screen) {
    val site = data.site
    val board = data.board
    fun section(label: String) = body.addView(geSectionLabel(label))
    fun hint(text: String) = body.addView(geSignatureText(text, GeType.BODY_SM))
    val end = LiveRules.date(site.targetEndDate)
    val day = LiveRules.day(LiveRules.date(site.startDate), end, data.today)
    val hero = geHeroCard()
    hero.show("Avanzamento · $day", data.progress?.let { "$it%" } ?: "Avanzamento da completare",
        detailText = "Fine prevista · ${end?.format(liveDate) ?: "da completare"}\n${data.phases}")
    hero.action.visibility = View.GONE
    data.progress?.let { hero.extra.addView(geProgressLine(it, 100, Ge360Brand.Primary)) }
    body.addView(hero.root)

    section("Soldi del cantiere")
    fun tile(label: String, amount: Long?, signed: Boolean = false) =
        geStatTile(label) { value, detail ->
            value.text = (if (signed && amount != null && amount > 0) "+" else "") + euro(amount)
            value.textSize = GeType.H2
            detail.visibility = View.GONE
        }
    body.addView(geStatRow(tile("Preventivo", board.quote), tile("Extra accettati", board.extras, true)))
    body.addView(geStatRow(tile("Incassato", board.paid), tile("Da incassare", board.remaining)))
    hint("Speso finora ${euro(board.spent)} · margine stimato ${euro(board.margin)}")
    if (data.quote == null) hint("Serve un solo preventivo base accettato collegato al cantiere.")

    section("SAL e acconti")
    val priority = LiveRules.highlight(data.milestones.map {
        LiveRules.Due(it.ge360Id, it.status, LiveRules.date(it.dueDate))
    }, data.today)
    if (data.milestones.isEmpty()) hint("Nessun SAL · aggiungilo in Lavori → Avanzamento e SAL")
    for (sal in data.milestones) {
        val tone = when {
            sal.status == Sal.STATUS_CLOSED -> GeTone.SUCCESS
            sal.ge360Id == priority -> GeTone.ACCENT
            sal.status == Sal.STATUS_REQUESTED -> GeTone.INFO
            else -> GeTone.NEUTRAL
        }
        val due = LiveRules.date(sal.dueDate)?.format(liveDate) ?: "scadenza da completare"
        val receipt = data.receipts[LiveRules.receipt(site.ge360Id, sal.ge360Id)]
        val info = if (receipt == null) "${sal.status} · $due"
            else "Incasso ${receipt.date} · ${receipt.note.substringAfterLast(" · ")}"
        body.addView(geStatusRow(sal.title, info, euro(Money.cents(sal.amount)), tone))
    }

    section("Lavori aggiunti e tolti")
    if (data.changes.isEmpty()) hint("Nessuna variazione registrata")
    for (change in data.changes) {
        val sign = if (change.amount < 0) "−" else "+"
        body.addView(geStatusRow("$sign ${change.title}", change.detail,
            (if (change.amount > 0) "+" else "") + euro(change.amount),
            if (!change.accepted) GeTone.NEUTRAL else if (change.amount < 0) GeTone.DANGER else GeTone.SUCCESS))
        if (change.confirmable) body.addView(geSecondaryButton("Confermato") { confirmChange(data, change) })
    }

    if (data.quote != null) body.addView(geActionBar(
        gePrimaryButton("+ Lavoro aggiunto") { extra(data, false) },
        geSecondaryButton("− Lavoro tolto") { extra(data, true) }))

    val client = data.client
    section("Com’è ${client?.firstName?.ifBlank { null } ?: "il cliente"} oggi?")
    if (client == null) hint("Cliente da collegare") else {
        val delta = data.delta ?: 0
        body.addView(geStatusRow("${client.temperature} · polso ${client.pulse}",
            "Ultimi 7 giorni", (if (delta > 0) "+" else "") + delta,
            if (delta < 0) GeTone.DANGER else GeTone.SUCCESS))
        body.addView(impressionChoices(data))
        data.last?.let { hint("Ultima · ${it.reason} · ${stampText(it.createdAt)}") }
            ?: hint("Nessuna impressione registrata")
    }

    section("Ultimi movimenti")
    if (data.recent.isEmpty()) hint("Nessun movimento registrato")
    for (move in data.recent) body.addView(geStatusRow(move.title,
        listOf(stampText(move.at), move.detail).filter { it.isNotBlank() }.joinToString(" · "),
        move.amount?.let { euro(it) }.orEmpty()))
}
