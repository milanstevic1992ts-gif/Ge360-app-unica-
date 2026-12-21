package it.edilmilan.ge360.core.common.ui

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView

/**
 * Blocchi GE360 — Fase 0 del restyling.
 *
 * Sono i pezzi che le schermate rifacevano a mano ognuna a modo suo:
 *
 * - [geStatusRow]: riga di lista con pallino di stato, testo e importo;
 * - [geHeroCard]: card scura in cima alla schermata, per la cosa che conta adesso;
 * - [geProgressLine]: barra di avanzamento (es. DDT trovati su DDT attesi);
 * - [geBottomSheet]: pannello che sale dal basso, al posto dei popup nei
 *   flussi quotidiani.
 *
 * Regola: nessun colore e nessuna misura scritti a mano. Tutto arriva da
 * [Ge360Brand], [GeSpace], [GeType], [GeRadius] e [GeTouch], quindi il tema
 * scuro e il testo ingrandito funzionano da soli.
 */

// ---------------------------------------------------------------------------
// Toni di stato
// ---------------------------------------------------------------------------

/** Significato di un elemento: decide il colore del pallino, mai la decorazione. */
enum class GeTone { NEUTRAL, ACCENT, INFO, SUCCESS, DANGER }

/** Colore di un tono, preso dalla palette corrente (chiara o scura). */
fun GeTone.color(): Int = when (this) {
    GeTone.NEUTRAL -> Ge360Brand.TextSecondary
    GeTone.ACCENT -> Ge360Brand.Primary
    GeTone.INFO -> Ge360Brand.TechnicalBlue
    GeTone.SUCCESS -> Ge360Brand.Success
    GeTone.DANGER -> Ge360Brand.Danger
}

/** Parola letta da TalkBack al posto del colore: il colore da solo non basta. */
private fun GeTone.spoken(): String = when (this) {
    GeTone.DANGER -> "urgente"
    GeTone.SUCCESS -> "fatto"
    GeTone.ACCENT -> "da fare"
    else -> ""
}

// ---------------------------------------------------------------------------
// Riga di stato
// ---------------------------------------------------------------------------

/**
 * Riga di lista: pallino colorato, titolo, dettaglio e valore a destra.
 *
 * Toccabile per intero quando [onClick] non e' nullo. Il valore non si spezza
 * mai su due righe: e' il dato che l'occhio cerca per primo (un importo, un'ora).
 */
fun Context.geStatusRow(
    title: String,
    detail: String = "",
    value: String = "",
    tone: GeTone = GeTone.NEUTRAL,
    onClick: (() -> Unit)? = null
): MaterialCardView = MaterialCardView(this).apply {
    Ge360Brand.sync(context)
    applyGe360Card(radiusDp = GeRadius.CONTROL)
    contentDescription = listOf(title, detail, value, tone.spoken()).filter { it.isNotBlank() }.joinToString(", ")
    if (onClick != null) {
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }
    addView(LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(GeTouch.COMFORTABLE)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        setPadding(dp(GeSpace.MD), dp(GeSpace.SM), dp(GeSpace.MD), dp(GeSpace.SM))

        addView(View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(tone.color())
            }
        }, LinearLayout.LayoutParams(dp(GeSpace.SM + 2), dp(GeSpace.SM + 2)).apply {
            marginEnd = dp(GeSpace.MD)
        })

        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(geSignatureText(title, GeType.H3, true).apply {
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            })
            if (detail.isNotBlank()) addView(geSignatureText(detail, GeType.BODY_SM).apply {
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            })
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        if (value.isNotBlank()) addView(geSignatureText(value, GeType.H3, true).apply {
            isSingleLine = true
            setPadding(dp(GeSpace.SM), 0, 0, 0)
        })
    })
    layoutParams = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { topMargin = dp(GeSpace.SM) }
}

// ---------------------------------------------------------------------------
// Card principale scura
// ---------------------------------------------------------------------------

/**
 * Card in evidenza a fondo invertito (scura nel tema chiaro, chiara nel tema
 * scuro). Si costruisce una volta e si aggiorna dai campi, senza ricrearla a
 * ogni lettura: [value] e [extra] spariscono da soli quando sono vuoti.
 */
class GeHeroCard internal constructor(
    val root: MaterialCardView,
    val eyebrow: TextView,
    val title: TextView,
    val value: TextView,
    val detail: TextView,
    /** Spazio libero per bottoni secondari (es. elenco cantieri). */
    val extra: LinearLayout,
    val action: MaterialButton
) {
    /** Aggiorna i testi in un colpo solo; testo vuoto = vista nascosta. */
    fun show(eyebrowText: String, titleText: String, valueText: String = "", detailText: String = "") {
        eyebrow.text = eyebrowText.uppercase()
        title.text = titleText
        value.text = valueText
        value.visibility = if (valueText.isBlank()) View.GONE else View.VISIBLE
        detail.text = detailText
        detail.visibility = if (detailText.isBlank()) View.GONE else View.VISIBLE
    }

    /** Cambia testo e destinazione del bottone principale. */
    fun setAction(label: String, onClick: () -> Unit) {
        action.text = label
        action.contentDescription = label
        action.setOnClickListener { onClick() }
    }
}

fun Context.geHeroCard(): GeHeroCard {
    Ge360Brand.sync(this)
    val eyebrow = TextView(this).apply {
        textSize = GeType.EYEBROW
        letterSpacing = 0.08f
        setTextColor(Ge360Brand.Primary)
        setTypeface(typeface, Typeface.BOLD)
    }
    val title = TextView(this).apply {
        textSize = GeType.H2
        setTextColor(Ge360Brand.OnInverse)
        setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(GeSpace.XS), 0, 0)
    }
    val value = TextView(this).apply {
        textSize = GeType.DISPLAY
        setTextColor(Ge360Brand.OnInverse)
        setTypeface(typeface, Typeface.BOLD)
        includeFontPadding = false
        setPadding(0, dp(GeSpace.SM), 0, 0)
        visibility = View.GONE
    }
    val detail = TextView(this).apply {
        textSize = GeType.BODY_SM
        setTextColor(Ge360Brand.OnInverse)
        alpha = 0.82f
        setPadding(0, dp(GeSpace.XS), 0, 0)
        visibility = View.GONE
    }
    val extra = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val action = MaterialButton(this).apply {
        applyGe360Primary()
        minimumHeight = dp(GeTouch.COMFORTABLE)
        textSize = GeType.H3
    }
    val root = MaterialCardView(this).apply {
        applyGe360Card(fill = Ge360Brand.Inverse, stroke = Ge360Brand.Inverse)
        addView(LinearLayout(this@geHeroCard).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(GeSpace.LG), dp(GeSpace.LG), dp(GeSpace.LG), dp(GeSpace.LG))
            addView(eyebrow)
            addView(title)
            addView(value)
            addView(detail)
            addView(extra)
            addView(action, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(GeSpace.MD) })
        })
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(GeSpace.MD) }
    }
    return GeHeroCard(root, eyebrow, title, value, detail, extra, action)
}

// ---------------------------------------------------------------------------
// Barra di avanzamento
// ---------------------------------------------------------------------------

/**
 * Barra orizzontale "fatto su totale". Il numero va sempre scritto accanto:
 * la barra e' un aiuto per l'occhio, non l'unica informazione.
 */
fun Context.geProgressLine(done: Int, total: Int, fill: Int = Ge360Brand.PrimaryDark): View =
    LinearLayout(this).apply {
        Ge360Brand.sync(context)
        orientation = LinearLayout.HORIZONTAL
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        background = brandRounded(Ge360Brand.Surface, Ge360Brand.Border, GeRadius.SMALL, 1)
        val safeTotal = total.coerceAtLeast(1)
        val safeDone = done.coerceIn(0, safeTotal)
        if (safeDone > 0) addView(View(context).apply {
            background = brandRounded(fill, fill, GeRadius.SMALL, 0)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, safeDone.toFloat()))
        if (safeTotal - safeDone > 0) addView(View(context),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, (safeTotal - safeDone).toFloat()))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(GeSpace.SM)).apply {
            topMargin = dp(GeSpace.SM)
            bottomMargin = dp(GeSpace.XS)
        }
    }

// ---------------------------------------------------------------------------
// Pannello dal basso
// ---------------------------------------------------------------------------

/**
 * Pannello che sale dal basso, aperto del tutto, con maniglia e titolo.
 *
 * Sostituisce i popup centrati nei flussi quotidiani: si raggiunge con il
 * pollice, non copre la schermata sotto e si chiude trascinando giu'.
 * [content] riceve la colonna in cui aggiungere campi e azioni; il pannello si
 * chiude con `dismiss()` dal codice dell'azione.
 */
fun Context.geBottomSheet(
    title: String,
    subtitle: String? = null,
    content: (body: LinearLayout, sheet: BottomSheetDialog) -> Unit
): BottomSheetDialog {
    Ge360Brand.sync(this)
    val sheet = BottomSheetDialog(this)
    val radius = dp(GeRadius.CARD + GeSpace.XS).toFloat()
    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(GeSpace.LG), dp(GeSpace.SM), dp(GeSpace.LG), dp(GeSpace.XL))
        background = GradientDrawable().apply {
            setColor(Ge360Brand.Surface)
            cornerRadii = floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f)
        }
        // Maniglia: dice "si trascina", non e' un controllo da toccare.
        addView(View(context).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            background = brandRounded(Ge360Brand.BorderStrong, Ge360Brand.BorderStrong, GeRadius.SMALL, 0)
        }, LinearLayout.LayoutParams(dp(GeSpace.XXL + GeSpace.MD), dp(GeSpace.XS)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(GeSpace.MD)
        })
        addView(geSignatureText(title, GeType.H2, true))
        if (!subtitle.isNullOrBlank()) addView(geSignatureText(subtitle, GeType.BODY_SM).apply {
            setPadding(0, dp(GeSpace.XS), 0, 0)
        })
    }
    val body = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(GeSpace.SM), 0, 0)
    }
    content(body, sheet)
    column.addView(body)
    sheet.setContentView(ScrollView(this).apply {
        isFillViewport = true
        addView(column)
    })
    sheet.setOnShowListener {
        // Il contenitore di Material ha un fondo suo: lo togliamo per vedere gli angoli.
        sheet.findViewById<FrameLayout>(com.google.android.material.R.id.design_bottom_sheet)
            ?.setBackgroundColor(android.graphics.Color.TRANSPARENT)
    }
    sheet.behavior.skipCollapsed = true
    sheet.behavior.state = BottomSheetBehavior.STATE_EXPANDED
    return sheet
}
