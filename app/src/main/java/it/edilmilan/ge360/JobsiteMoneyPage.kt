package it.edilmilan.ge360

import android.view.View
import android.widget.LinearLayout
import it.edilmilan.ge360.cantieri.JobsiteMilestone as Sal
import it.edilmilan.ge360.cantieri.JobsiteProgressActivity
import it.edilmilan.ge360.centrocantiere.JobsiteCostAnalyticsActivity
import it.edilmilan.ge360.core.common.economy.EconomicEngine as Money
import it.edilmilan.ge360.core.common.ui.*
import it.edilmilan.ge360.LiveRules.euro
import it.edilmilan.ge360.giornata.CompensationActivity
import it.edilmilan.ge360.giornata.JobsiteLaborActivity
import it.edilmilan.ge360.preventivi.EstimatesActivity
import it.edilmilan.ge360.spese.ExpensesActivity
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

internal val liveDate = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ITALY)
internal fun stampText(at: Long): String = Instant.ofEpochMilli(at).atZone(LiveJobsite.zone).format(liveDate)

/** «Soldi»: quanto manca da incassare, le rate, quanto resta, i lavori aggiunti o tolti. */
internal fun LiveJobsite.renderMoney(body: LinearLayout, data: LiveDataSet) = with(screen) {
    val site = data.site
    val board = data.board
    fun section(label: String) = body.addView(geSectionLabel(label))
    fun hint(text: String) = body.addView(geSignatureText(text, GeType.BODY))
    val hero = geHeroCard()
    hero.show("Da incassare", euro(board.remaining), detailText = if (data.quote == null)
        "Collega al cantiere un solo preventivo base accettato."
        else "Incassato ${euro(board.paid)} su ${euro(board.total)}")
    hero.action.visibility = View.GONE
    board.total?.takeIf { it > 0 }?.let { total ->
        hero.extra.addView(geProgressLine((board.paid * 100 / total).toInt().coerceIn(0, 100), 100, Ge360Brand.Primary))
    }
    body.addView(hero.root)
    fun tile(label: String, amount: Long?, signed: Boolean = false) =
        geStatTile(label) { value, detail ->
            value.text = (if (signed && amount != null && amount > 0) "+" else "") + euro(amount)
            value.textSize = GeType.H2
            detail.visibility = View.GONE
        }
    body.addView(geStatRow(tile("Preventivo", board.quote), tile("Aggiunte e tolte", board.extras.takeIf { board.quote != null }, true)), geButtonParams(GeSpace.SM))
    body.addView(geStatRow(tile("Speso", board.spent), tile("Margine stimato", board.margin)), geButtonParams(GeSpace.SM))
    if (data.labor > 0) hint("Squadra: ${JobsiteToday.hours(data.laborHours)}, ${euro(data.labor)}. Non è compresa nello speso né nel margine.")

    section("Rate")
    val priority = LiveRules.highlight(data.milestones.map {
        LiveRules.Due(it.ge360Id, it.status, LiveRules.date(it.dueDate))
    }, data.today)
    if (data.milestones.isEmpty()) {
        hint("Nessuna rata. Arrivano da sole quando segni accettato il preventivo.")
        body.addView(geSecondaryButton("Aggiungi a mano") { openOn(site, JobsiteProgressActivity::class.java) }, geButtonParams(GeSpace.SM))
    }
    for (sal in data.milestones) {
        val tone = when {
            sal.status == Sal.STATUS_CLOSED -> GeTone.SUCCESS
            sal.ge360Id == priority -> GeTone.ACCENT
            sal.status == Sal.STATUS_REQUESTED -> GeTone.INFO
            else -> GeTone.NEUTRAL
        }
        val due = LiveRules.date(sal.dueDate)?.format(liveDate) ?: "scadenza da completare"
        val receipt = sal.ge360Id.takeIf { it.isNotBlank() }?.let { data.receipts[LiveRules.receipt(site.ge360Id, it)] }
        val share = PaymentRates.threshold(sal.note)?.takeIf { sal.status == Sal.STATUS_PLANNED }?.let { " · ${JobsiteToday.at(it)} dei lavori" }.orEmpty()
        val info = if (receipt == null) "${sal.status}$share · $due"
            else "Incasso ${receipt.date} · ${receipt.note.substringAfterLast(" · ")}"
        val open = sal.ge360Id.isNotBlank() && sal.status !in listOf(Sal.STATUS_CLOSED, Sal.STATUS_CANCELLED) && sal.amount > 0
        val asked = sal.status == Sal.STATUS_REQUESTED || receipt != null
        body.addView(geStatusRow(sal.title, info, euro(Money.cents(sal.amount)), tone,
            if (!open) null else ({ if (asked) payment(data, sal) else requestSal(data, sal) })))
        if (open && (sal.ge360Id == priority || asked)) {
            val paid = geSecondaryButton("Segna pagato") { payment(data, sal) }
            if (asked) body.addView(paid)
            else body.addView(geActionBar(gePrimaryButton("Richiedi su WhatsApp") { requestSal(data, sal) }, paid))
        }
    }

    section("Lavori aggiunti e tolti")
    if (data.changes.isEmpty()) hint("Nessuna variazione registrata")
    for (change in data.changes) {
        val sign = if (change.amount < 0) "−" else "+"
        body.addView(geStatusRow("$sign ${change.title}", change.detail,
            (if (change.amount > 0) "+" else "") + euro(change.amount),
            if (!change.accepted) GeTone.NEUTRAL else if (change.amount < 0) GeTone.DANGER else GeTone.SUCCESS))
        change.pending?.let { row ->
            body.addView(geActionBar(geSecondaryButton("WhatsApp") {
                val total = board.proposed(row.amount).total
                if (total == null || total < 0) alert("Verifica il totale")
                else whatsapp(data, LiveRules.extra(data.client?.firstName.orEmpty(), row.work,
                    "${row.quantity} ${row.unit}", row.price, row.amount, total))
            }, geSecondaryButton("Confermato") { confirmChange(data, change) }))
        }
    }

    // Arancione solo «Richiedi su WhatsApp»: in questa pagina e' l'azione che conta.
    if (data.quote != null) body.addView(geActionBar(
        geSecondaryButton("+ Lavoro aggiunto") { extra(data, false) },
        geSecondaryButton("− Lavoro tolto") { extra(data, true) }))

    section("Ultimi movimenti")
    val moves = data.recentMoney
    if (moves.isEmpty()) hint("Nessun movimento registrato")
    for (move in moves) body.addView(geStatusRow(move.title,
        listOf(stampText(move.at), move.detail).filter { it.isNotBlank() }.joinToString(" · "), euro(move.amount)))
    body.addView(geActionBar(
        geSecondaryButton("+ Spesa") { openNewExpense(site) },
        geSecondaryButton("+ Entrata") { openOn(site, ExpensesActivity::class.java) {
            putExtra(ExpensesActivity.EXTRA_NEW_EXPENSE, true)
            putExtra(ExpensesActivity.EXTRA_AS_INCOME, true)
        } }))

    section("Apri tutto")
    body.addView(linkRow("Preventivi", "Preventivi e varianti del cantiere") { openOn(site, EstimatesActivity::class.java) })
    body.addView(linkRow("Registro spese", "Tutti i movimenti") { openOn(site, ExpensesActivity::class.java) })
    body.addView(linkRow("Ore e squadra", "Presenze e costi di ogni giorno") { openOn(site, JobsiteLaborActivity::class.java) })
    body.addView(linkRow("Compensi", "Pagamenti ai collaboratori") { openOn(site, CompensationActivity::class.java) })
    body.addView(linkRow("Costi e statistiche", "Dove vanno i soldi") { openOn(site, JobsiteCostAnalyticsActivity::class.java) })
}
