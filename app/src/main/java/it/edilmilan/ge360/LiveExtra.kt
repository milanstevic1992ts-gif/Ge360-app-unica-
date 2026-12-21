package it.edilmilan.ge360

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.text.InputType
import android.view.View
import android.widget.LinearLayout
import androidx.core.widget.doAfterTextChanged
import it.edilmilan.ge360.core.common.ClientFlow
import it.edilmilan.ge360.core.common.economy.EconomicEngine as Money
import it.edilmilan.ge360.core.common.ui.*
import it.edilmilan.ge360.preventivi.EstimateLifecycleStore
import it.edilmilan.ge360.preventivi.SiteExtra
import it.edilmilan.ge360.LiveRules.euro

internal fun LiveJobsite.whatsapp(data: LiveDataSet, text: String, images: List<Uri> = emptyList()): Boolean {
    val number = ClientFlow.whatsappNumber(data.client?.phone.orEmpty())
    if (number.isEmpty()) {
        alert("Numero cliente da completare")
        return false
    }
    for (pkg in listOf("com.whatsapp", "com.whatsapp.w4b")) {
        val intent = if (images.isEmpty()) Intent(Intent.ACTION_VIEW,
            Uri.parse("https://wa.me/$number?text=${Uri.encode(text)}"))
        else Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "image/*"
            putExtra("jid", "$number@s.whatsapp.net")
            putExtra(Intent.EXTRA_TEXT, text)
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(images))
            clipData = ClipData.newRawUri("Foto cantiere", images.first()).apply {
                images.drop(1).forEach { addItem(ClipData.Item(it)) }
            }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        if (runCatching { screen.startActivity(intent.setPackage(pkg)) }.isSuccess) return true
    }
    alert("WhatsApp non disponibile")
    return false
}

internal fun LiveJobsite.confirmChange(data: LiveDataSet, change: LiveChange) {
    val quote = data.quote ?: return
    write({
        val fresh = LiveJobsite.contract(context, data.site.ge360Id)
        require(fresh.first == quote && fresh.second == data.changes) { "Preventivo aggiornato, ricontrolla" }
        require(requireNotNull(data.board.proposed(change.amount).total) >= 0) { "Totale negativo" }
        EstimateLifecycleStore(context).use { it.confirmExtra(quote.ge360Id, data.site.ge360Id, change.id) }
    }) { alert("Conferma registrata") }
}

internal fun LiveJobsite.extra(data: LiveDataSet, subtract: Boolean) = with(screen) {
    val quote = data.quote ?: return@with
    geBottomSheet("Lavoro aggiunto o tolto", "Il preventivo accettato resta invariato.") { body, sheet ->
        val modes = listOf("+ Aggiunto", "− Tolto")
        var minus = subtract
        var method = SiteExtra.CHAT
        val numeric = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        val work = geInput("Descrizione del lavoro")
        val quantity = geInput("Quantità", inputType = numeric, initial = "1")
        val unit = geInput("Unità", initial = "a corpo")
        val price = geInput("Prezzo unitario in €", inputType = numeric)
        val reason = geInput("Motivo della rimozione (facoltativo)")
        val summary = geSignatureText("", GeType.H3, true)
        val id = java.util.UUID.randomUUID().toString()
        fun candidate() = runCatching {
            val rate = price.text.toString().trim().replace(',', '.')
            require(rate.matches(Regex("""[0-9]{1,9}(\.[0-9]{1,2})?""")))
            val row = SiteExtra(data.site.ge360Id, quote.ge360Id, work.text.toString().trim(),
                quantity.text.toString().trim().replace(',', '.'), unit.text.toString().trim(),
                Money.cents(rate.toBigDecimal()), minus, if (minus) reason.text.toString().trim() else "", method, id)
            val board = data.board.proposed(row.amount)
            require(requireNotNull(board.total) >= 0)
            row to board
        }.getOrNull()
        fun refresh() {
            reason.visibility = if (minus) View.VISIBLE else View.GONE
            val board = candidate()?.second
            summary.text = if (board == null) "Completa i dati e controlla gli importi"
                else (if (method == SiteExtra.CHAT) "Se confermato · " else "") +
                    "Nuovo totale lavori ${euro(board.total)}\nDa incassare ${euro(board.remaining)}"
        }
        body.addView(geFilterRow(modes, modes[if (minus) 1 else 0]) { minus = it == modes.last(); refresh() })
        body.geLabeledField("Cosa", work)
        body.addView(geStatRow(quantity, unit))
        body.geLabeledField("Prezzo unitario", price)
        body.addView(reason)
        body.addView(geSectionLabel("Come lo ha accettato"))
        val send = gePrimaryButton("Salva e chiedi conferma su WhatsApp") {}
        body.addView(geFilterRow(SiteExtra.methods, method) {
            method = it
            send.visibility = if (it == SiteExtra.CHAT) View.VISIBLE else View.GONE
            refresh()
        })
        body.addView(summary)
        listOf(work, quantity, unit, price).forEach { it.doAfterTextChanged { refresh() } }
        refresh()
        fun save(share: Boolean) {
            val (row, board) = candidate() ?: return alert("Controlla descrizione, quantità, prezzo e totale")
            write({
                val fresh = LiveJobsite.contract(context, data.site.ge360Id)
                require(fresh.first == quote && fresh.second == data.changes) { "Preventivo aggiornato, ricontrolla" }
                EstimateLifecycleStore(context).use { it.addExtra(row) }
            }) {
                sheet.dismiss()
                if (share) whatsapp(data, LiveRules.extra(data.client?.firstName.orEmpty(), row.work,
                    "${row.quantity} ${row.unit}", row.price, row.amount, requireNotNull(board.total)))
            }
        }
        send.setOnClickListener { save(true) }
        body.addView(send)
        body.addView(geSecondaryButton("Salva senza inviare") { save(false) })
    }.show()
}
