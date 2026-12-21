package it.edilmilan.ge360.clienti

import android.app.Activity
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.card.MaterialCardView
import com.google.android.material.switchmaterial.SwitchMaterial
import it.edilmilan.ge360.core.common.ClientFlow
import it.edilmilan.ge360.core.common.ClientJourneyPolicy
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import it.edilmilan.ge360.core.common.ui.GeRadius
import it.edilmilan.ge360.core.common.ui.GeSpace
import it.edilmilan.ge360.core.common.ui.GeTouch
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.applyGe360Card
import it.edilmilan.ge360.core.common.ui.brandRounded
import it.edilmilan.ge360.core.common.ui.dp
import it.edilmilan.ge360.core.common.ui.ge360Badge
import it.edilmilan.ge360.core.common.ui.ge360Eyebrow
import it.edilmilan.ge360.core.common.ui.geActionBar
import it.edilmilan.ge360.core.common.ui.geBottomSheet
import it.edilmilan.ge360.core.common.ui.geFilterRow
import it.edilmilan.ge360.core.common.ui.geLoad
import it.edilmilan.ge360.core.common.ui.gePrimaryButton
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import it.edilmilan.ge360.core.common.ui.geSignatureText
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Passo 1 — scheda cliente: intestazione, azioni rapide, "Percorso del lavoro"
 * e pannello "Fissa sopralluogo". Disegno di riferimento: Figma, pagina
 * "Passo 1 · Cliente → Cantiere".
 */
internal object ClientJourneyUi {
    private val zone: ZoneId = ZoneId.of("Europe/Rome")

    fun initials(client: ClientRecord): String =
        listOf(client.firstName, client.lastName).mapNotNull { it.trim().firstOrNull()?.uppercaseChar() }
            .joinToString("").ifBlank { "?" }

    /** Nome, indirizzo, temperatura e le tre azioni Chiama · WhatsApp · Naviga. */
    fun header(activity: Activity, client: ClientRecord): View = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(circle(activity, initials(client), Ge360Brand.Forest, Ge360Brand.OnPrimary, GeSpace.XXL * 2),
                LinearLayout.LayoutParams(activity.dp(GeSpace.XXL * 2), activity.dp(GeSpace.XXL * 2)))
            addView(LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(activity.dp(GeSpace.MD), 0, 0, 0)
                addView(activity.geSignatureText(client.fullName(), GeType.TITLE, true))
                if (client.address.isNotBlank()) addView(activity.geSignatureText(client.address, GeType.BODY_SM))
                addView(activity.ge360Badge("${client.temperature} · polso ${client.pulse}"),
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                        .apply { topMargin = activity.dp(GeSpace.XS) })
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        })
        val phone = client.phone
        val number = ClientFlow.whatsappNumber(phone)
        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, activity.dp(GeSpace.MD), 0, 0)
            val call: () -> Unit = { activity.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(phone)))) }
            val chat: () -> Unit = { openWhatsApp(activity, number, "") }
            val navigate: () -> Unit = {
                runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(client.address)))) }
                    .onFailure { Toast.makeText(activity, "Nessuna app di navigazione", Toast.LENGTH_LONG).show() }
            }
            val tiles: List<Triple<String, Boolean, () -> Unit>> = listOf(
                Triple("Chiama", phone.isNotBlank(), call),
                Triple("WhatsApp", number.isNotBlank(), chat),
                Triple("Naviga", client.address.isNotBlank(), navigate)
            )
            tiles.forEachIndexed { index, (label, enabled, action) ->
                addView(actionTile(activity, label, enabled, action), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { if (index > 0) marginStart = activity.dp(GeSpace.SM) })
            }
        })
    }

    private fun actionTile(context: Context, label: String, enabled: Boolean, action: () -> Unit): View =
        MaterialCardView(context).apply {
            applyGe360Card(radiusDp = GeRadius.CONTROL)
            isEnabled = enabled
            alpha = if (enabled) 1f else 0.45f
            contentDescription = if (enabled) label else "$label non disponibile"
            if (enabled) { isClickable = true; isFocusable = true; setOnClickListener { action() } }
            addView(context.geSignatureText(label, GeType.BODY, true).apply {
                gravity = Gravity.CENTER
                minHeight = context.dp(GeTouch.COMFORTABLE)
                setTextColor(if (label == "WhatsApp") Ge360Brand.Success else Ge360Brand.Forest)
            })
        }

    private fun circle(context: Context, text: String, fill: Int, ink: Int, sizeDp: Int): TextView = TextView(context).apply {
        this.text = text
        gravity = Gravity.CENTER
        textSize = sizeDp * 0.36f
        setTextColor(ink)
        setTypeface(typeface, Typeface.BOLD)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(fill) }
    }

    /** Card "Percorso del lavoro": si costruisce vuota e si riempie quando la lettura arriva. */
    class JourneyCard(private val activity: Activity, private val onBook: () -> Unit) {
        private val steps = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        private val next = activity.geSignatureText("Lettura del percorso…", GeType.BODY_SM)
        private val book = activity.gePrimaryButton("Fissa sopralluogo") { onBook() }.apply {
            minimumHeight = activity.dp(GeTouch.COMFORTABLE)
            visibility = View.GONE
        }
        val root: View = MaterialCardView(activity).apply {
            applyGe360Card()
            addView(LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(activity.dp(GeSpace.LG), activity.dp(GeSpace.LG), activity.dp(GeSpace.LG), activity.dp(GeSpace.LG))
                addView(activity.ge360Eyebrow("Percorso del lavoro"))
                addView(steps, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = activity.dp(GeSpace.MD) })
                addView(next, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = activity.dp(GeSpace.MD) })
                addView(book, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = activity.dp(GeSpace.MD) })
            })
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = activity.dp(GeSpace.MD) }
        }

        init { renderSteps(-1) }

        fun render(journey: ClientJourneyPolicy.Journey?) {
            if (journey == null) {
                renderSteps(-1)
                next.text = "Percorso non verificabile: archivi non leggibili. Nessun dato cancellato."
                book.visibility = View.VISIBLE
                return
            }
            renderSteps(journey.current)
            next.text = journey.next
            book.visibility = if (journey.canBookVisit) View.VISIBLE else View.GONE
        }

        private fun renderSteps(current: Int) {
            steps.removeAllViews()
            ClientJourneyPolicy.LABELS.forEachIndexed { index, label ->
                val done = current >= 0 && index < current
                val now = index == current
                val fill = when { done -> Ge360Brand.Success; now -> Ge360Brand.PrimaryDark; else -> Ge360Brand.Border }
                val ink = if (done || now) Ge360Brand.OnPrimary else Ge360Brand.TextSecondary
                steps.addView(LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    contentDescription = label + when { done -> ", fatto"; now -> ", passo attuale"; else -> "" }
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                    addView(circle(activity, if (done) "✓" else (index + 1).toString(), fill, ink, GeSpace.XXL),
                        LinearLayout.LayoutParams(activity.dp(GeSpace.XXL), activity.dp(GeSpace.XXL)))
                    addView(activity.geSignatureText(label, GeType.MICRO, now).apply {
                        gravity = Gravity.CENTER
                        maxLines = 1
                        setPadding(0, activity.dp(GeSpace.XS), 0, 0)
                        if (now) setTextColor(Ge360Brand.Text)
                    })
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
        }
    }

    /** Legge il percorso in background e lo mostra nella card. */
    fun loadJourney(activity: Activity, client: ClientRecord, card: JourneyCard) {
        if (client.ge360Id.isBlank()) { card.render(null); return }
        activity.geLoad({ ClientFlow.facts(activity, client.ge360Id)?.let { ClientJourneyPolicy.journey(it) } }) { result ->
            card.render(result.getOrNull())
        }
    }

    fun openWhatsApp(activity: Activity, number: String, text: String) {
        if (number.isBlank()) { Toast.makeText(activity, "Numero di telefono mancante", Toast.LENGTH_LONG).show(); return }
        val url = "https://wa.me/$number" + if (text.isBlank()) "" else "?text=" + Uri.encode(text)
        runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            .onFailure { Toast.makeText(activity, "Impossibile aprire WhatsApp", Toast.LENGTH_LONG).show() }
    }

    /**
     * Pannello "Fissa sopralluogo": giorno e ora a un tocco, controllo degli
     * impegni gia' in agenda, due promemoria e, se c'e' il numero, il messaggio
     * di conferma su WhatsApp. [onSaved] parte solo dopo un salvataggio riuscito.
     */
    fun showVisitSheet(activity: Activity, client: ClientRecord, onSaved: () -> Unit) {
        if (client.ge360Id.isBlank()) {
            Toast.makeText(activity, "Salva prima il cliente", Toast.LENGTH_LONG).show(); return
        }
        val today = LocalDate.now(zone)
        val dayFormat = DateTimeFormatter.ofPattern("EEE d", Locale.ITALIAN)
        val days = (1..3).map { today.plusDays(it.toLong()) }
        val dayLabels = days.mapIndexed { i, d -> if (i == 0) "Domani" else d.format(dayFormat) } + "Altra data…"
        val times = listOf(LocalTime.of(9, 0), LocalTime.of(11, 0), LocalTime.of(14, 30), LocalTime.of(17, 0))
        val timeLabels = times.map { it.format(DateTimeFormatter.ofPattern("H:mm")) } + "Altra ora…"
        var day = days.first()
        var time = times[0]
        var saving = false

        val summary = activity.geSignatureText("", GeType.H3, true)
        val check = activity.geSignatureText("", GeType.BODY_SM).apply {
            setPadding(activity.dp(GeSpace.MD), activity.dp(GeSpace.SM), activity.dp(GeSpace.MD), activity.dp(GeSpace.SM))
        }
        fun startAt(): Long = day.atTime(time).atZone(zone).toInstant().toEpochMilli()
        fun refresh() {
            summary.text = ClientJourneyPolicy.whenLabel(startAt(), zone).replaceFirstChar { it.uppercase() }
            check.text = "Controllo l'agenda…"
            check.setTextColor(Ge360Brand.TextSecondary)
            check.background = activity.brandRounded(Ge360Brand.Background, Ge360Brand.Background, GeRadius.SMALL, 0)
            val at = startAt()
            activity.geLoad({ ClientFlow.busy(activity, at, at + 60 * 60_000L) }) { result ->
                if (at != startAt()) return@geLoad // the choice changed meanwhile
                val busy = result.getOrNull()
                val (text, ink, soft) = when {
                    at <= System.currentTimeMillis() -> Triple("Orario gia' passato: scegline un altro", Ge360Brand.Danger, Ge360Brand.DangerSoft)
                    busy == null -> Triple("Agenda non verificabile: controlla tu gli impegni", Ge360Brand.Warning, Ge360Brand.WarningSoft)
                    busy.isEmpty() -> Triple("✓ Libero in agenda", Ge360Brand.Success, Ge360Brand.SuccessSoft)
                    else -> Triple("Si sovrappone a: " + busy.joinToString(", ") { it.title }, Ge360Brand.Danger, Ge360Brand.DangerSoft)
                }
                check.text = text
                check.setTextColor(ink)
                check.background = activity.brandRounded(soft, soft, GeRadius.SMALL, 0)
            }
        }

        val evening = SwitchMaterial(activity).apply {
            text = "Promemoria la sera prima, alle 19:00"; isChecked = true
            minHeight = activity.dp(GeTouch.MINIMUM); textSize = GeType.BODY
        }
        val hour = SwitchMaterial(activity).apply {
            text = "Promemoria 1 ora prima"; isChecked = true
            minHeight = activity.dp(GeTouch.MINIMUM); textSize = GeType.BODY
        }
        val number = ClientFlow.whatsappNumber(client.phone)
        val firstName = client.firstName.trim()

        activity.geBottomSheet("Fissa sopralluogo", client.fullName()) { body, sheet ->
            body.addView(activity.ge360Eyebrow("Giorno"))
            body.addView(activity.geFilterRow(dayLabels, dayLabels.first()) { label ->
                val index = dayLabels.indexOf(label)
                if (index in days.indices) { day = days[index]; refresh() }
                else DatePickerDialog(activity, { _, y, m, d -> day = LocalDate.of(y, m + 1, d); refresh() },
                    day.year, day.monthValue - 1, day.dayOfMonth).apply {
                    datePicker.minDate = System.currentTimeMillis()
                }.show()
            })
            body.addView(activity.ge360Eyebrow("Ora").apply { setPadding(0, activity.dp(GeSpace.MD), 0, 0) })
            body.addView(activity.geFilterRow(timeLabels, timeLabels.first()) { label ->
                val index = timeLabels.indexOf(label)
                if (index in times.indices) { time = times[index]; refresh() }
                else TimePickerDialog(activity, { _, h, min -> time = LocalTime.of(h, min); refresh() },
                    time.hour, time.minute, true).show()
            })
            body.addView(summary, LinearLayout.LayoutParams(-1, -2).apply { topMargin = activity.dp(GeSpace.MD) })
            if (client.address.isNotBlank()) body.addView(activity.geSignatureText(client.address, GeType.BODY_SM))
            body.addView(check, LinearLayout.LayoutParams(-1, -2).apply { topMargin = activity.dp(GeSpace.SM) })
            body.addView(evening, LinearLayout.LayoutParams(-1, -2).apply { topMargin = activity.dp(GeSpace.SM) })
            body.addView(hour, LinearLayout.LayoutParams(-1, -2))

            fun save(notify: Boolean) {
                if (saving) return
                val at = startAt()
                if (at <= System.currentTimeMillis()) { Toast.makeText(activity, "Scegli un orario futuro", Toast.LENGTH_LONG).show(); return }
                saving = true
                val visit = ClientFlow.Visit(client.ge360Id, client.fullName(), client.address, at,
                    remindEveningBefore = evening.isChecked, remindHourBefore = hour.isChecked)
                activity.geLoad({ ClientFlow.saveVisit(activity, visit) }) { result ->
                    saving = false
                    result.onSuccess {
                        sheet.dismiss()
                        Toast.makeText(activity, "Sopralluogo fissato · " + ClientJourneyPolicy.whenLabel(at, zone), Toast.LENGTH_LONG).show()
                        if (notify) openWhatsApp(activity, number, ClientJourneyPolicy.visitMessage(firstName, at, client.address, zone))
                        onSaved()
                    }.onFailure { Toast.makeText(activity, "Non salvato: " + (it.message ?: "riprova"), Toast.LENGTH_LONG).show() }
                }
            }
            if (number.isNotBlank()) body.addView(activity.gePrimaryButton(
                "Fissa e avvisa " + firstName.ifBlank { "il cliente" } + " su WhatsApp") { save(true) }.apply {
                    minimumHeight = activity.dp(GeTouch.COMFORTABLE)
                    backgroundTintList = android.content.res.ColorStateList.valueOf(Ge360Brand.Success)
                }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = activity.dp(GeSpace.MD) })
            body.addView(activity.geActionBar(
                activity.geSecondaryButton("Annulla") { sheet.dismiss() },
                if (number.isBlank()) activity.gePrimaryButton("Fissa sopralluogo") { save(false) }
                else activity.geSecondaryButton("Fissa senza avvisare") { save(false) }
            ))
        }.show()
        refresh()
    }
}
