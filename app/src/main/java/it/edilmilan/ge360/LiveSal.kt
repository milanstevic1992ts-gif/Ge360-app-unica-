package it.edilmilan.ge360

import android.net.Uri
import android.view.View
import android.widget.CheckBox
import android.widget.DatePicker
import it.edilmilan.ge360.cantieri.JobsiteMilestone as Sal
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.core.common.economy.EconomicEngine as Money
import it.edilmilan.ge360.core.common.ui.*
import it.edilmilan.ge360.spese.FinanceRecord
import it.edilmilan.ge360.spese.FinanceStore
import it.edilmilan.ge360.spese.FinanceType
import java.time.LocalDate

internal fun LiveJobsite.requestSal(data: LiveDataSet, sal: Sal) = with(screen) {
    val cents = Money.cents(sal.amount)
    if (cents <= 0 || sal.title.isBlank()) return@with alert("Completa il SAL in Avanzamento e SAL")
    val due = LiveRules.date(sal.dueDate)?.format(liveDate) ?: "da completare"
    val message = LiveRules.sal(data.client?.firstName.orEmpty(), sal.title, cents,
        data.progress, data.done, data.next, PaymentRates.threshold(sal.note) != null)
    geBottomSheet("Richiedi · ${sal.title}", "Avanzamento · ${data.progress?.let { "$it%" } ?: "da completare"}") { body, sheet ->
        body.addView(geStatusRow(sal.title, "Scadenza · $due", LiveRules.euro(cents), GeTone.ACCENT))
        body.addView(geSectionLabel("Messaggio"))
        body.addView(geSignatureText(message, GeType.BODY, true))
        val photos = CheckBox(screen).apply {
            minHeight = dp(GeTouch.MINIMUM)
            text = "+ ${data.photos.size} foto di oggi"
        }
        if (data.photos.isNotEmpty()) body.addView(photos)
        fun request(send: Boolean) {
            val images = if (photos.isChecked) data.photos.map { Uri.parse(it.localUri) } else emptyList()
            if (send && !whatsapp(data, message, images)) return
            write({
                JobsiteStore(context).use { it.advanceMilestone(sal, Sal.STATUS_REQUESTED) }
            }) { sheet.dismiss() }
        }
        body.addView(gePrimaryButton("Invia su WhatsApp") { request(true) })
        body.addView(geSecondaryButton("Segna come richiesto") { request(false) })
        body.addView(geSecondaryButton("Segna pagato") { sheet.dismiss(); payment(data, sal) })
    }.show()
}

internal fun LiveJobsite.payment(data: LiveDataSet, sal: Sal) = with(screen) {
    val site = data.site
    val key = LiveRules.receipt(site.ge360Id, sal.ge360Id)
    val existing = data.receipts[key]
    val amount = LiveRules.euro(Money.cents(sal.amount))
    geBottomSheet("Segna pagato", listOf(site.clientName, site.displayTitle()).filter { it.isNotBlank() }.joinToString(" · ")) { body, sheet ->
        body.addView(geStatusRow(sal.title, site.code, amount, GeTone.SUCCESS))
        if (PaymentRates.threshold(sal.note) != null) body.addView(geSignatureText(
            "Importo senza IVA: nel cantiere si registra questo, così il totale torna con il preventivo.", GeType.BODY_SM))
        var date = LocalDate.now(LiveJobsite.zone)
        val methods = listOf("Bonifico", "Contanti", "Assegno")
        var method = methods.first()
        if (existing == null) {
            val picker = DatePicker(screen).apply {
                visibility = View.GONE
                maxDate = System.currentTimeMillis()
            }
            val change = geSecondaryButton("Data di incasso · ${date.format(liveDate)} ›") {
                picker.visibility = if (picker.visibility == View.GONE) View.VISIBLE else View.GONE
            }
            picker.init(date.year, date.monthValue - 1, date.dayOfMonth) { _, y, m, d ->
                date = LocalDate.of(y, m + 1, d)
                change.text = "Data di incasso · ${date.format(liveDate)} ›"
                picker.visibility = View.GONE
            }
            body.addView(change)
            body.addView(picker)
            body.addView(geSectionLabel("Metodo di pagamento"))
            body.addView(geFilterRow(methods, method) { method = it })
            body.addView(geSignatureText("La conferma chiude il SAL e registra una sola entrata nel cantiere."))
        } else body.addView(geSignatureText("Entrata già presente · ${existing.date}. Chiudi il SAL senza duplicarla."))
        body.addView(gePrimaryButton(if (existing == null) "Conferma incasso di $amount" else "Chiudi SAL") {
            val record = FinanceRecord(ge360Id = key, type = FinanceType.INCOME,
                amount = sal.amount, category = "SAL e acconti", date = date.toString(),
                jobsiteId = site.ge360Id, jobsiteTitle = site.displayTitle(), jobsiteCode = site.code,
                note = "${sal.title} · $method")
            write({
                JobsiteStore(context).use { jobs ->
                    jobs.advanceMilestone(sal, Sal.STATUS_CLOSED) {
                        // Database distinti: dopo un'interruzione si riusa la stessa entrata.
                        FinanceStore(context).use { ledger ->
                            val old = ledger.getByGe360Id(key)
                            if (old == null) {
                                require(existing == null) { "Entrata rimossa, verifica Spese" }
                                ledger.save(record)
                            } else require(old.type == FinanceType.INCOME && old.jobsiteId == site.ge360Id &&
                                Money.cents(old.amount) == Money.cents(record.amount)) { "Entrata diversa, verifica Spese" }
                        }
                    }
                }
            }) { sheet.dismiss(); alert("SAL chiuso") }
        })
        body.addView(geSecondaryButton("Annulla") { sheet.dismiss() })
    }.show()
}
