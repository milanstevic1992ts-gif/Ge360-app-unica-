package it.edilmilan.ge360.clienti

import android.app.Activity
import android.content.Intent
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Toast
import com.google.android.material.switchmaterial.SwitchMaterial
import it.edilmilan.ge360.core.common.Ge360Contracts
import it.edilmilan.ge360.core.common.GreetingCalendar
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import it.edilmilan.ge360.core.common.ui.GeSpace
import it.edilmilan.ge360.core.common.ui.GeTone
import it.edilmilan.ge360.core.common.ui.GeTouch
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.dp
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import it.edilmilan.ge360.core.common.ui.geSectionCard
import it.edilmilan.ge360.core.common.ui.geSectionLabel
import it.edilmilan.ge360.core.common.ui.geSignatureText
import it.edilmilan.ge360.core.common.ui.geStatusRow
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Passo 6 — sezione "Auguri" della scheda cliente: interruttore «Invia auguri»,
 * compleanno letto (o "data non riconosciuta") e storico degli auguri.
 * Disegno: Figma, "Passo 6 · Auguri", P6·3b.
 */
object ClientGreetingsSection {
    private val dateLabel = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ITALIAN)

    fun addTo(activity: Activity, body: LinearLayout, client: ClientRecord, store: ClientStore, onChanged: () -> Unit) {
        body.addView(activity.geSectionLabel("Auguri"))
        body.addView(activity.geSectionCard { box ->
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = activity.dp(GeTouch.MINIMUM)
            }
            val texts = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            texts.addView(activity.geSignatureText("Invia auguri", GeType.H3, true))
            val hint = activity.geSignatureText(hintFor(client.greetingsEnabled, client.firstName), GeType.BODY_SM)
            texts.addView(hint)
            row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            // Se il salvataggio fallisce l'interruttore torna com'era, senza rilanciare il salvataggio.
            var reverting = false
            row.addView(SwitchMaterial(activity).apply {
                isChecked = client.greetingsEnabled
                contentDescription = "Invia auguri a ${client.fullName()}"
                setOnCheckedChangeListener { view, checked ->
                    if (reverting) return@setOnCheckedChangeListener
                    runCatching { store.setGreetingsEnabled(client.id, checked) }.onSuccess {
                        client.greetingsEnabled = checked
                        hint.text = hintFor(checked, client.firstName)
                        Toast.makeText(activity, if (checked) "Auguri attivi per ${client.fullName()}"
                            else "${client.fullName()} non riceverà più auguri", Toast.LENGTH_SHORT).show()
                        onChanged()
                    }.onFailure {
                        reverting = true
                        view.isChecked = !checked
                        reverting = false
                        Toast.makeText(activity, "Non salvato: " + (it.message ?: "riprova"), Toast.LENGTH_LONG).show()
                    }
                }
            })
            box.addView(row)
            box.addView(activity.geSignatureText(birthdayLine(client.birthday, LocalDate.now(GreetingCalendar.ROME)), GeType.BODY_SM).apply {
                if (client.birthday.isNotBlank() && GreetingCalendar.parseBirthday(client.birthday) == null) setTextColor(Ge360Brand.Warning)
                setPadding(0, activity.dp(GeSpace.SM), 0, 0)
            })
        })

        val history = runCatching { store.greetingSends(client.ge360Id) }.getOrNull()
        body.addView(activity.geSectionLabel("Storico auguri"))
        when {
            history == null -> body.addView(activity.geSignatureText("Storico non leggibile.", GeType.BODY_SM))
            history.isEmpty() -> body.addView(activity.geSignatureText(
                if (client.greetingsEnabled) "Ancora nessun augurio inviato." else "Nessun augurio: per questo cliente sono spenti.", GeType.BODY_SM))
            else -> history.take(12).forEach { send ->
                val day = Instant.ofEpochMilli(send.createdAt).atZone(GreetingCalendar.ROME).toLocalDate().format(dateLabel)
                val sent = send.status == GreetingSendRecord.STATUS_SENT
                body.addView(activity.geStatusRow("${send.occasionLabel} ${send.year}",
                    (if (sent) "Inviato il " else "Saltato il ") + day, send.tone,
                    if (sent) GeTone.SUCCESS else GeTone.NEUTRAL))
            }
        }
        body.addView(activity.geSecondaryButton("Impostazioni auguri") {
            runCatching {
                activity.startActivity(Intent(Ge360Contracts.ACTION_GREETING_SETTINGS).setPackage(activity.packageName))
            }.onFailure { Toast.makeText(activity, "Impostazioni auguri non disponibili in questa build", Toast.LENGTH_LONG).show() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = activity.dp(GeSpace.SM)
        })
    }

    private fun hintFor(enabled: Boolean, firstName: String): String =
        if (enabled) "Riceve gli auguri delle ricorrenze attive"
        else "Spento: ${firstName.ifBlank { "il cliente" }} non compare in liste, notifiche e anteprime"

    /** "Compleanno 12/03 · tra 81 giorni", "data non riconosciuta" o "non indicato". */
    fun birthdayLine(text: String, today: LocalDate): String {
        if (text.isBlank()) return "Compleanno non indicato: aggiungilo da «Modifica cliente»."
        val birthday = GreetingCalendar.parseBirthday(text)
            ?: return "Compleanno «${text.trim()}»: data non riconosciuta, viene ignorato. Scrivi per esempio 24/07 o 24/07/1980."
        val days = GreetingCalendar.daysToBirthday(birthday, today)
        return "Compleanno " + birthday.label() + " · " + when (days) {
            0L -> "oggi!"
            1L -> "domani"
            else -> "tra $days giorni"
        }
    }
}
