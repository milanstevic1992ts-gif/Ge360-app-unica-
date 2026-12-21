package it.edilmilan.ge360

import android.Manifest
import android.app.TimePickerDialog
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Toast
import com.google.android.material.switchmaterial.SwitchMaterial
import it.edilmilan.ge360.clienti.ClientStore
import it.edilmilan.ge360.core.common.GreetingCalendar
import it.edilmilan.ge360.core.common.GreetingFixedDay
import it.edilmilan.ge360.core.common.GreetingMessage
import it.edilmilan.ge360.core.common.GreetingSettings
import it.edilmilan.ge360.core.common.GreetingSettingsStore
import it.edilmilan.ge360.core.common.ui.BaseGeActivity
import it.edilmilan.ge360.core.common.ui.GeSpace
import it.edilmilan.ge360.core.common.ui.GeTone
import it.edilmilan.ge360.core.common.ui.GeTouch
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.buildScreenHeader
import it.edilmilan.ge360.core.common.ui.dp
import it.edilmilan.ge360.core.common.ui.geActionBar
import it.edilmilan.ge360.core.common.ui.geBottomSheet
import it.edilmilan.ge360.core.common.ui.geDivider
import it.edilmilan.ge360.core.common.ui.geInput
import it.edilmilan.ge360.core.common.ui.geIsAlive
import it.edilmilan.ge360.core.common.ui.geLabeledField
import it.edilmilan.ge360.core.common.ui.geLoad
import it.edilmilan.ge360.core.common.ui.gePrimaryButton
import it.edilmilan.ge360.core.common.ui.geScreen
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import it.edilmilan.ge360.core.common.ui.geSectionCard
import it.edilmilan.ge360.core.common.ui.geSectionLabel
import it.edilmilan.ge360.core.common.ui.geSignatureText
import it.edilmilan.ge360.core.common.ui.geStatusRow
import it.edilmilan.ge360.messaggi.MessagesActivity
import java.time.LocalDate
import java.time.MonthDay
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Passo 6 — "Impostazioni auguri": ricorrenze attive, date fisse aggiunte da
 * Milan, orario della notifica, chi riceve gli auguri, firma e modelli.
 * Ogni scelta si salva subito e riprogramma la sveglia.
 * Disegno: Figma, "Passo 6 · Auguri", P6·3a.
 */
class GreetingSettingsActivity : BaseGeActivity() {
    private val dayMonth = DateTimeFormatter.ofPattern("d MMMM", Locale.ITALIAN)
    private val fullDate = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ITALIAN)
    private lateinit var body: LinearLayout
    private var settings = GreetingSettings()
    /** Clienti con un compleanno leggibile; null finche' non e' letto. */
    private var birthdays: Int? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = geScreen()
        root.addView(buildScreenHeader(this, "Impostazioni auguri", onBack = { finish() }))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dp(GeSpace.XXL)) }
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    private fun load() {
        geLoad({
            GreetingSettingsStore.load(this) to runCatching {
                ClientStore(this).use { store ->
                    store.search().count { c -> c.greetingsEnabled && GreetingCalendar.parseBirthday(c.birthday) != null }
                }
            }.getOrNull()
        }) { result ->
            if (!geIsAlive()) return@geLoad
            result.onSuccess { (s, b) -> settings = s; birthdays = b; render() }
                .onFailure { toast("Impostazioni non leggibili: " + (it.message ?: "riprova")) }
        }
    }

    private fun save(next: GreetingSettings) {
        geLoad({ GreetingSettingsStore.save(this, next) }) { result ->
            if (!geIsAlive()) return@geLoad
            result.onSuccess { settings = next; render() }
                .onFailure { toast("Non salvato: " + (it.message ?: "riprova")); render() }
        }
    }

    private fun render() {
        body.removeAllViews()
        val s = settings
        val today = LocalDate.now(GreetingCalendar.ROME)

        if (!GreetingReminders.canNotify(this)) body.addView(geStatusRow("Notifiche spente",
            "Senza permesso non arriva l'avviso del giorno degli auguri", "Attiva", GeTone.DANGER) { askNotifications() })

        // Ricorrenze.
        body.addView(geSectionLabel("Ricorrenze"))
        body.addView(geSectionCard { box ->
            s.fixedDays.forEach { day ->
                val date = MonthDay.of(day.month, day.day).atYear(today.year)
                val detail = date.format(dayMonth) + when {
                    day.key == GreetingCalendar.CHRISTMAS -> ", la mattina della vigilia"
                    day.builtIn -> ""
                    else -> " · aggiunta da te"
                }
                box.addView(switchRow(day.label, detail, day.enabled) { on ->
                    save(settings.copy(fixedDays = settings.fixedDays.map { if (it.key == day.key) it.copy(enabled = on) else it }))
                })
                if (!day.builtIn) box.addView(geSecondaryButton("Togli ${day.label}") {
                    save(settings.copy(fixedDays = settings.fixedDays.filterNot { it.key == day.key }))
                })
                box.addView(geDivider())
            }
            val easter = GreetingCalendar.easterSunday(today.year).let { if (it.isBefore(today)) GreetingCalendar.easterSunday(today.year + 1) else it }
            box.addView(switchRow("Pasqua", "Domenica mattina · prossima ${easter.format(fullDate)}", s.easter) { save(settings.copy(easter = it)) })
            box.addView(geDivider())
            box.addView(switchRow("Compleanni", "La mattina stessa · " + when (val n = birthdays) {
                null -> "clienti con data non verificati"
                1 -> "1 cliente con data valida"
                else -> "$n clienti con data valida"
            }, s.birthdays) { save(settings.copy(birthdays = it)) })
            box.addView(geDivider())
            box.addView(switchRow("Anniversario del lavoro", "Un anno dopo la chiusura del cantiere: «tutto bene?»", s.anniversaries) {
                save(settings.copy(anniversaries = it))
            })
            box.addView(geSecondaryButton("+ Aggiungi una data fissa") { addFixedDay() },
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.SM) })
        })

        // Notifica.
        body.addView(geSectionLabel("Notifica"))
        body.addView(geStatusRow("Orario", "Ora di Roma, anche col cambio dell'ora legale",
            "%d:%02d ›".format(s.hour, s.minute), GeTone.ACCENT) { pickTime() })
        body.addView(geSecondaryButton("Prova la notifica adesso") { testNotification() },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.SM) })

        // Chi riceve gli auguri.
        body.addView(geSectionLabel("Chi riceve gli auguri"))
        body.addView(geSectionCard { box ->
            val group = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
            val acquired = RadioButton(this).apply {
                id = View.generateViewId()
                text = "Solo clienti acquisiti\nAlmeno un cantiere chiuso o un preventivo accettato"
                textSize = GeType.BODY
                minimumHeight = dp(GeTouch.MINIMUM)
            }
            val estimates = RadioButton(this).apply {
                id = View.generateViewId()
                text = "Anche chi ha ricevuto un preventivo\nAllarga la lista ai preventivi non accettati"
                textSize = GeType.BODY
                minimumHeight = dp(GeTouch.MINIMUM)
            }
            group.addView(acquired)
            group.addView(estimates)
            group.check(if (s.includeEstimateOnly) estimates.id else acquired.id)
            group.setOnCheckedChangeListener { _, checked ->
                val include = checked == estimates.id
                if (include != settings.includeEstimateOnly) save(settings.copy(includeEstimateOnly = include))
            }
            box.addView(group)
            box.addView(geDivider())
            box.addView(switchRow("Includi clienti freddi o tesi",
                "Di solito esclusi: temperatura Freddo o ultima impressione Tesa", s.includeColdOrTense) {
                save(settings.copy(includeColdOrTense = it))
            })
        })
        body.addView(geSignatureText("Chi ha «Invia auguri» spento nella sua scheda non compare mai, qualunque scelta qui sopra. " +
            "Serve anche un numero di telefono valido.", GeType.BODY_SM))

        // Messaggi.
        body.addView(geSectionLabel("Messaggi"))
        body.addView(geStatusRow("Firma", s.signature, "›", GeTone.NEUTRAL) { editSignature() })
        body.addView(geStatusRow("Modelli degli auguri", "3 toni per ogni ricorrenza · in Messaggi, categoria «Auguri»", "›",
            GeTone.NEUTRAL) { startActivity(Intent(this, MessagesActivity::class.java)) })
    }

    private fun switchRow(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(GeTouch.COMFORTABLE)
            val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            texts.addView(geSignatureText(title, GeType.H3, true))
            texts.addView(geSignatureText(detail, GeType.BODY_SM))
            addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(SwitchMaterial(context).apply {
                isChecked = checked
                contentDescription = title
                setOnCheckedChangeListener { _, on -> onChange(on) }
            })
        }

    private fun pickTime() {
        TimePickerDialog(this, { _, hour, minute -> save(settings.copy(hour = hour, minute = minute)) },
            settings.hour, settings.minute, true).show()
    }

    private fun addFixedDay() {
        val name = geInput(hint = "Es. Ferragosto")
        val day = geInput(hint = "Giorno (1-31)", inputType = InputType.TYPE_CLASS_NUMBER)
        val month = geInput(hint = "Mese (1-12)", inputType = InputType.TYPE_CLASS_NUMBER)
        geBottomSheet("Aggiungi una data fissa", "Ogni anno quel giorno, all'orario della notifica. Si usano i modelli «Altra festa».") { box, sheet ->
            box.geLabeledField("Nome", name)
            box.geLabeledField("Giorno", day)
            box.geLabeledField("Mese", month)
            box.addView(geActionBar(
                geSecondaryButton("Annulla") { sheet.dismiss() },
                gePrimaryButton("Aggiungi") {
                    val label = name.text.toString().trim()
                    val d = day.text.toString().toIntOrNull() ?: 0
                    val m = month.text.toString().toIntOrNull() ?: 0
                    when {
                        label.isBlank() -> toast("Scrivi il nome della festa")
                        !GreetingCalendar.validDay(m, d) -> toast("Data non valida")
                        settings.fixedDays.any { it.month == m && it.day == d } -> toast("C'è già una festa in quel giorno")
                        else -> {
                            val key = "data-" + label.lowercase(Locale.ITALIAN).filter { it.isLetterOrDigit() }.take(20) +
                                "-" + System.currentTimeMillis().toString(36)
                            sheet.dismiss()
                            save(settings.copy(fixedDays = settings.fixedDays + GreetingFixedDay(key, label, m, d)))
                        }
                    }
                }
            ))
        }.show()
    }

    private fun editSignature() {
        val input = geInput(initial = settings.signature)
        geBottomSheet("Firma", "Sostituisce {firma} in tutti i messaggi degli auguri.") { box, sheet ->
            box.geLabeledField("Firma", input)
            box.addView(geActionBar(
                geSecondaryButton("Predefinita") { input.setText(GreetingMessage.DEFAULT_SIGNATURE) },
                gePrimaryButton("Salva") {
                    val value = input.text.toString().trim()
                    if (value.isBlank()) toast("Scrivi la firma") else { sheet.dismiss(); save(settings.copy(signature = value)) }
                }
            ))
        }.show()
    }

    private fun testNotification() {
        if (!GreetingReminders.canNotify(this)) { askNotifications(); return }
        geLoad({ GreetingsReader.day(this).rows.size.also { if (it > 0) GreetingReminders.notifyToday(this) } }) { result ->
            if (!geIsAlive()) return@geLoad
            result.onSuccess { toast(if (it == 0) "Oggi non c'è nessuno da salutare: niente notifica" else "Notifica mostrata") }
                .onFailure { toast("Prova non riuscita: " + (it.message ?: "riprova")) }
        }
    }

    private fun askNotifications() {
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
    }

    @Deprecated("Deprecated in Java")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_NOTIFICATIONS) render()
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    companion object {
        private const val REQUEST_NOTIFICATIONS = 56062
    }
}
