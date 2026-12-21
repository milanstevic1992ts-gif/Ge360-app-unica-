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
    GeTone.ACCENT -> Ge360Brand.Accent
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
    // Figma GE/ListRow: card bianca senza bordo, angoli 12, pallino 10, titolo 14
    // medio, dettaglio 12, valore 14 in grassetto colorato come il pallino.
    Ge360Brand.sync(context)
    applyGe360Card(stroke = Ge360Brand.Surface, radiusDp = GeRadius.ROW)
    strokeWidth = 0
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
        setPadding(dp(GeSpace.MD + 2), dp(GeSpace.MD), dp(GeSpace.MD + 2), dp(GeSpace.MD))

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
            addView(TextView(context).apply {
                text = title
                textSize = GeType.BODY
                setTextColor(Ge360Brand.Text)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            })
            if (detail.isNotBlank()) addView(TextView(context).apply {
                text = detail
                textSize = GeType.CAPTION
                setTextColor(Ge360Brand.TextSecondary)
                setPadding(0, dp(GeSpace.XS / 2), 0, 0)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            })
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        if (value.isNotBlank()) addView(TextView(context).apply {
            text = value
            textSize = GeType.BODY
            setTextColor(if (tone == GeTone.NEUTRAL) Ge360Brand.Text else tone.color())
            setTypeface(typeface, Typeface.BOLD)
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
        textSize = GeType.HERO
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
): BottomSheetDialog = fillBottomSheet(BottomSheetDialog(this), title, subtitle, content)

internal fun <T : BottomSheetDialog> Context.fillBottomSheet(
    sheet: T,
    title: String,
    subtitle: String?,
    content: (body: LinearLayout, sheet: T) -> Unit,
    /** False when the content has its own scrolling list: no outer scroll, no drag to close. */
    scrollable: Boolean = true
): T {
    Ge360Brand.sync(this)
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
    if (scrollable) sheet.setContentView(ScrollView(this).apply {
        isFillViewport = true
        addView(column)
    }) else {
        sheet.setContentView(column)
        // The list scrolls by itself; dragging the sheet would steal its gestures.
        sheet.behavior.isDraggable = false
    }
    sheet.setOnShowListener {
        // Il contenitore di Material ha un fondo suo: lo togliamo per vedere gli angoli.
        sheet.findViewById<FrameLayout>(com.google.android.material.R.id.design_bottom_sheet)
            ?.setBackgroundColor(android.graphics.Color.TRANSPARENT)
    }
    sheet.behavior.skipCollapsed = true
    sheet.behavior.state = BottomSheetBehavior.STATE_EXPANDED
    return sheet
}

// ---------------------------------------------------------------------------
// Builder compatibile con i popup
// ---------------------------------------------------------------------------

/**
 * Stessi metodi di `MaterialAlertDialogBuilder`, ma apre un [geBottomSheet].
 *
 * Serve a portare i form dentro i popup (setView) nei pannelli dal basso
 * cambiando solo il nome del builder: titolo, vista, bottoni e listener
 * restano identici. Come in un popup, toccare un bottone chiama il listener e
 * poi chiude il pannello.
 *
 * Non sostituisce i popup di conferma o di sola lettura (setMessage senza
 * vista): quelli restano popup, e' giusto che interrompano.
 */
class GeSheetBuilder(private val context: Context) {
    private class Action(val label: CharSequence, val listener: android.content.DialogInterface.OnClickListener?, val which: Int)

    private var title: CharSequence = ""
    private var message: CharSequence? = null
    private var view: View? = null
    private var positive: Action? = null
    private var negative: Action? = null
    private var neutral: Action? = null
    private var cancelable = true
    private var onDismiss: android.content.DialogInterface.OnDismissListener? = null
    private var onCancel: android.content.DialogInterface.OnCancelListener? = null

    fun setTitle(value: CharSequence?): GeSheetBuilder = apply { title = value ?: "" }
    fun setTitle(value: Int): GeSheetBuilder = apply { title = context.getString(value) }
    fun setMessage(value: CharSequence?): GeSheetBuilder = apply { message = value }
    fun setMessage(value: Int): GeSheetBuilder = apply { message = context.getString(value) }
    fun setView(value: View?): GeSheetBuilder = apply { view = value }
    fun setCancelable(value: Boolean): GeSheetBuilder = apply { cancelable = value }
    fun setOnDismissListener(listener: android.content.DialogInterface.OnDismissListener?): GeSheetBuilder = apply { onDismiss = listener }
    fun setOnCancelListener(listener: android.content.DialogInterface.OnCancelListener?): GeSheetBuilder = apply { onCancel = listener }

    fun setPositiveButton(label: CharSequence, listener: android.content.DialogInterface.OnClickListener?): GeSheetBuilder =
        apply { positive = Action(label, listener, android.content.DialogInterface.BUTTON_POSITIVE) }
    fun setPositiveButton(label: Int, listener: android.content.DialogInterface.OnClickListener?): GeSheetBuilder =
        setPositiveButton(context.getString(label), listener)
    fun setNegativeButton(label: CharSequence, listener: android.content.DialogInterface.OnClickListener?): GeSheetBuilder =
        apply { negative = Action(label, listener, android.content.DialogInterface.BUTTON_NEGATIVE) }
    fun setNegativeButton(label: Int, listener: android.content.DialogInterface.OnClickListener?): GeSheetBuilder =
        setNegativeButton(context.getString(label), listener)
    fun setNeutralButton(label: CharSequence, listener: android.content.DialogInterface.OnClickListener?): GeSheetBuilder =
        apply { neutral = Action(label, listener, android.content.DialogInterface.BUTTON_NEUTRAL) }
    fun setNeutralButton(label: Int, listener: android.content.DialogInterface.OnClickListener?): GeSheetBuilder =
        setNeutralButton(context.getString(label), listener)

    fun create(): GeSheetDialog {
        val hasList = view?.let { containsList(it) } == true
        val sheet = context.fillBottomSheet(GeSheetDialog(context), title.toString(), null, scrollable = !hasList, content = { body, opened ->
            message?.takeIf { it.isNotBlank() }?.let { body.addView(context.geSignatureText(it.toString(), GeType.BODY)) }
            view?.let { content ->
                (content.parent as? ViewGroup)?.removeView(content)
                body.addView(content)
            }
            fun button(action: Action, primary: Boolean): MaterialButton = MaterialButton(context).apply {
                text = action.label
                if (primary) applyGe360Primary() else applyGe360Secondary()
                // Default as in a popup: listener, then close. Code that validates first
                // replaces this with getButton(which).setOnClickListener { ... }.
                setOnClickListener {
                    action.listener?.onClick(opened, action.which)
                    opened.dismiss()
                }
                opened.buttons[action.which] = this
            }
            val buttons = listOfNotNull(neutral?.let { button(it, false) }, negative?.let { button(it, false) },
                positive?.let { button(it, true) })
            if (buttons.isNotEmpty()) body.addView(context.geActionBar(*buttons.toTypedArray()))
        })
        sheet.setCancelable(cancelable)
        onDismiss?.let { sheet.setOnDismissListener(it) }
        onCancel?.let { sheet.setOnCancelListener(it) }
        return sheet
    }

    fun show(): GeSheetDialog = create().also { it.show() }

    private fun containsList(root: View): Boolean = when (root) {
        is android.widget.AbsListView, is androidx.recyclerview.widget.RecyclerView -> true
        is ViewGroup -> (0 until root.childCount).any { containsList(root.getChildAt(it)) }
        else -> false
    }
}

/**
 * Pannello creato da [GeSheetBuilder]. Come `AlertDialog`, espone [getButton]:
 * il codice che controlla i campi prima di chiudere continua a funzionare.
 */
class GeSheetDialog internal constructor(context: Context) : BottomSheetDialog(context) {
    internal val buttons = mutableMapOf<Int, MaterialButton>()

    /** Bottone del pannello; uno invisibile e scollegato se quel bottone non esiste. */
    fun getButton(which: Int): android.widget.Button =
        buttons[which] ?: MaterialButton(context).apply { visibility = View.GONE }
}

/**
 * Bottone di un popup classico o di un [GeSheetDialog], con la stessa chiamata.
 * Serve soprattutto ai test, che non devono sapere quale dei due si e' aperto.
 */
fun android.app.Dialog.geButton(which: Int): android.widget.Button? = when (this) {
    is GeSheetDialog -> getButton(which)
    is androidx.appcompat.app.AlertDialog -> getButton(which)
    is android.app.AlertDialog -> getButton(which)
    else -> null
}
