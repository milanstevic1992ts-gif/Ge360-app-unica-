package it.edilmilan.ge360.preventivi

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.text.InputType
import android.widget.LinearLayout
import android.widget.Toast
import it.edilmilan.ge360.core.common.ClientFlow
import it.edilmilan.ge360.core.common.ClientJourneyPolicy
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import it.edilmilan.ge360.core.common.ui.GeRadius
import it.edilmilan.ge360.core.common.ui.GeSpace
import it.edilmilan.ge360.core.common.ui.GeTouch
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.brandRounded
import it.edilmilan.ge360.core.common.ui.dp
import it.edilmilan.ge360.core.common.ui.ge360Eyebrow
import it.edilmilan.ge360.core.common.ui.geBottomSheet
import it.edilmilan.ge360.core.common.ui.geFilterRow
import it.edilmilan.ge360.core.common.ui.geInput
import it.edilmilan.ge360.core.common.ui.geLoad
import it.edilmilan.ge360.core.common.ui.gePrimaryButton
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import it.edilmilan.ge360.core.common.ui.geSignatureText
import java.text.NumberFormat
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Testi del messaggio WhatsApp che accompagna il preventivo. Puro: testato in JVM. */
internal object EstimateMessage {
    enum class Tone(val label: String) { WARM("Cordiale"), FORMAL("Formale"), SHORT("Breve") }

    fun firstName(clientName: String): String = clientName.trim().split(Regex("\\s+")).firstOrNull().orEmpty()

    fun euro(value: Double): String = NumberFormat.getCurrencyInstance(Locale.ITALY).format(value)
        .replace(",00", "")

    fun text(tone: Tone, clientName: String, title: String, total: Double): String {
        val name = firstName(clientName)
        val what = title.trim().ifBlank { "i lavori" }.replaceFirstChar { it.lowercase() }
        val amount = if (total > 0) euro(total) else ""
        val sign = "Milan – Edil Milan Stevic"
        return when (tone) {
            Tone.WARM -> (if (name.isBlank()) "Buongiorno" else "Buongiorno $name") +
                ", come promesso le invio il preventivo per $what." +
                (if (amount.isBlank()) "" else " Il totale è $amount.") +
                " Resto a disposizione per qualsiasi domanda o modifica.\n$sign"
            Tone.FORMAL -> "Gentile " + clientName.trim().ifBlank { "Cliente" } +
                ",\nin allegato il preventivo relativo a $what" + (if (amount.isBlank()) "." else ", per un importo complessivo di $amount.") +
                "\nRimango a disposizione per chiarimenti.\nCordiali saluti,\n$sign"
            Tone.SHORT -> (if (name.isBlank()) "Buongiorno" else "Ciao $name") + ", ecco il preventivo per $what" +
                (if (amount.isBlank()) "." else ": $amount.") + " Fammi sapere!\nMilan"
        }
    }
}

/**
 * Pannello "Invia il preventivo" (Passo 1). Apre WhatsApp con PDF e testo
 * gia' pronti: l'invio lo conferma sempre l'utente dentro WhatsApp. Dopo,
 * mette in agenda il promemoria per risentire il cliente.
 */
internal object EstimateWhatsApp {
    private val zone: ZoneId = ZoneId.of("Europe/Rome")

    fun show(activity: Activity, record: EstimateRecord, pdf: Uri, onSent: () -> Unit = {}) {
        activity.geLoad({ ClientFlow.phone(activity, record.clientGe360Id) }) { result ->
            showSheet(activity, record, pdf, ClientFlow.whatsappNumber(result.getOrDefault("")), onSent)
        }
    }

    private fun showSheet(activity: Activity, record: EstimateRecord, pdf: Uri, number: String, onSent: () -> Unit) {
        var tone = EstimateMessage.Tone.WARM
        val message = activity.geInput(singleLine = false, inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES,
            initial = EstimateMessage.text(tone, record.clientName, record.title, record.finalTotal)).apply { minLines = 5 }
        val followDay = ClientJourneyPolicy.followUpDay(LocalDate.now(zone))
        val followLabel = followDay.format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ITALIAN))

        activity.geBottomSheet("Invia il preventivo",
            listOf(record.clientName, record.title, EstimateMessage.euro(record.finalTotal)).filter { it.isNotBlank() }.joinToString(" · ")) { body, sheet ->
            body.addView(activity.ge360Eyebrow("Tono"))
            body.addView(activity.geFilterRow(EstimateMessage.Tone.values().map { it.label }, tone.label) { label ->
                tone = EstimateMessage.Tone.values().first { it.label == label }
                message.setText(EstimateMessage.text(tone, record.clientName, record.title, record.finalTotal))
            })
            body.addView(message, LinearLayout.LayoutParams(-1, -2).apply { topMargin = activity.dp(GeSpace.MD) })
            body.addView(activity.geSignatureText("Allegato: " + record.number.ifBlank { "preventivo" } + ".pdf", GeType.BODY_SM).apply {
                setPadding(0, activity.dp(GeSpace.XS), 0, 0)
            })
            if (number.isBlank()) body.addView(activity.geSignatureText(
                "Numero del cliente non trovato: in WhatsApp sceglierai tu la chat.", GeType.BODY_SM).apply { setTextColor(Ge360Brand.Warning) })
            if (record.clientGe360Id.isNotBlank()) body.addView(activity.geSignatureText(
                "Dopo l'invio metto in agenda i ricontatti, al ritmo del suo profilo (il primo verso $followLabel).", GeType.BODY_SM, true).apply {
                setTextColor(Ge360Brand.Accent)
                background = activity.brandRounded(Ge360Brand.PrimarySoft, Ge360Brand.PrimarySoft, GeRadius.SMALL, 0)
                setPadding(activity.dp(GeSpace.MD), activity.dp(GeSpace.SM), activity.dp(GeSpace.MD), activity.dp(GeSpace.SM))
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = activity.dp(GeSpace.MD) })

            body.addView(activity.gePrimaryButton("Invia su WhatsApp") {
                val text = message.text.toString().trim()
                if (!send(activity, pdf, text, number)) return@gePrimaryButton
                sheet.dismiss()
                onSent()
                if (record.clientGe360Id.isNotBlank()) {
                    // Passo 2: 1° e 2° ricontatto e chiusura gentile, al ritmo del profilo del cliente.
                    val sent = ClientFlow.SentEstimate(record.clientGe360Id, record.clientName, record.ge360Id,
                        record.number, record.title, LocalDate.now(zone))
                    activity.geLoad({ ClientFlow.saveFollowUpSequence(activity, sent) }) { saved ->
                        saved.onSuccess { days ->
                            days.firstOrNull()?.let {
                                Toast.makeText(activity, "Ricontatto in agenda per " +
                                    it.format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ITALIAN)), Toast.LENGTH_LONG).show()
                            }
                        }.onFailure { Toast.makeText(activity, "Ricontatti non salvati: aggiungili in Agenda", Toast.LENGTH_LONG).show() }
                    }
                }
            }.apply {
                minimumHeight = activity.dp(GeTouch.COMFORTABLE)
                backgroundTintList = android.content.res.ColorStateList.valueOf(Ge360Brand.Success)
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = activity.dp(GeSpace.MD) })
            body.addView(activity.geSecondaryButton("Annulla") { sheet.dismiss() },
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = activity.dp(GeSpace.SM) })
        }.show()
    }

    /** WhatsApp, poi WhatsApp Business, poi la scelta di sistema. True se qualcosa si e' aperto. */
    private fun send(activity: Activity, pdf: Uri, text: String, number: String): Boolean {
        fun intent(pkg: String?) = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, pdf)
            putExtra(Intent.EXTRA_TEXT, text)
            clipData = ClipData.newRawUri("Preventivo PDF", pdf)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            // Apre direttamente la chat del cliente, dove WhatsApp lo supporta.
            if (number.isNotBlank()) putExtra("jid", "$number@s.whatsapp.net")
            if (pkg != null) setPackage(pkg)
        }
        for (pkg in listOf("com.whatsapp", "com.whatsapp.w4b")) {
            if (runCatching { activity.startActivity(intent(pkg)) }.isSuccess) return true
        }
        return runCatching { activity.startActivity(Intent.createChooser(intent(null), "Invia preventivo")) }
            .onFailure { Toast.makeText(activity, "Nessuna app per inviare il PDF", Toast.LENGTH_LONG).show() }.isSuccess
    }
}
