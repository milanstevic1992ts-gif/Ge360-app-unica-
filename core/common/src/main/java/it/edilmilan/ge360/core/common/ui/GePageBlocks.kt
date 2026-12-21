package it.edilmilan.ge360.core.common.ui

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView

/**
 * Pezzi di pagina presi dal file Figma (pagine "Restyling" e "Passo 3"), per le
 * schermate che devono somigliare al disegno: niente barra in alto, ma
 * sopratitolo arancione + titolo grande; card scura con barra d'avanzamento;
 * titolo di gruppo; bottone tenue arancione; bottone-link blu.
 * Colori solo da [Ge360Brand], misure solo dai token: il tema scuro funziona da solo.
 */

/** Testata di pagina Figma: ‹ indietro, sopratitolo 12 arancione, titolo 26 grassetto. */
fun Context.gePageTitle(eyebrow: String, title: String, onBack: (() -> Unit)? = null): LinearLayout =
    LinearLayout(this).apply {
        Ge360Brand.sync(context)
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(GeSpace.MD), 0, dp(GeSpace.SM))
        if (onBack != null) addView(TextView(context).apply {
            text = "‹"
            textSize = GeType.HERO
            setTextColor(Ge360Brand.Forest)
            gravity = Gravity.CENTER
            contentDescription = "Indietro"
            isClickable = true
            isFocusable = true
            background = null
            setOnClickListener { onBack() }
        }, LinearLayout.LayoutParams(dp(GeTouch.MINIMUM), dp(GeTouch.MINIMUM)).apply { marginEnd = dp(GeSpace.XS) })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            if (eyebrow.isNotBlank()) addView(ge360Eyebrow(eyebrow))
            addView(TextView(context).apply {
                text = title
                textSize = GeType.DISPLAY
                setTextColor(Ge360Brand.Text)
                setTypeface(typeface, Typeface.BOLD)
                setPadding(0, dp(GeSpace.XS / 2), 0, 0)
            })
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    }

/** Card scura Figma: titolo 21, riga sotto, barra grigia con riempimento arancione. */
fun Context.geDarkProgressCard(title: String, subtitle: String, done: Int, total: Int): MaterialCardView =
    MaterialCardView(this).apply {
        Ge360Brand.sync(context)
        applyGe360Card(fill = Ge360Brand.Inverse, stroke = Ge360Brand.Inverse, radiusDp = GeRadius.CARD + 2)
        strokeWidth = 0
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(GeSpace.LG + 2), dp(GeSpace.LG), dp(GeSpace.LG + 2), dp(GeSpace.LG + 2))
            addView(TextView(context).apply {
                text = title
                textSize = GeType.TITLE - 1
                setTextColor(Ge360Brand.OnInverse)
                setTypeface(typeface, Typeface.BOLD)
            })
            if (subtitle.isNotBlank()) addView(TextView(context).apply {
                text = subtitle
                textSize = GeType.BODY
                setTextColor(Ge360Brand.OnInverse)
                setPadding(0, dp(GeSpace.XS), 0, 0)
            })
            val safeTotal = total.coerceAtLeast(1)
            val safeDone = done.coerceIn(0, safeTotal)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                background = brandRounded(Ge360Brand.TextSecondary, Ge360Brand.TextSecondary, GeSpace.XS, 0)
                if (safeDone > 0) addView(View(context).apply {
                    background = brandRounded(Ge360Brand.Primary, Ge360Brand.Primary, GeSpace.XS, 0)
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, safeDone.toFloat()))
                if (safeTotal - safeDone > 0) addView(View(context),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, (safeTotal - safeDone).toFloat()))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(GeSpace.SM)).apply {
                topMargin = dp(GeSpace.MD)
            })
        })
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(GeSpace.MD) }
    }

/** Titolo di gruppo Figma ("Bagno Rossetti" 19 grassetto + riga grigia 14). */
fun Context.geGroupTitle(title: String, subtitle: String = ""): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    setPadding(0, dp(GeSpace.XL), 0, dp(GeSpace.XS))
    addView(TextView(context).apply {
        text = title
        textSize = GeType.H2 + 1
        setTextColor(Ge360Brand.Text)
        setTypeface(typeface, Typeface.BOLD)
    })
    if (subtitle.isNotBlank()) addView(TextView(context).apply {
        text = subtitle
        textSize = GeType.BODY
        setTextColor(Ge360Brand.TextSecondary)
        setPadding(0, dp(GeSpace.XS / 2), 0, 0)
    })
}

/** Etichetta tonda Figma (GE/Chip): bordo sottile, testo 13. */
fun Context.geChip(label: String): TextView = TextView(this).apply {
    text = label
    textSize = GeType.BODY_SM
    setTextColor(Ge360Brand.Text)
    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    background = brandRounded(Ge360Brand.Surface, Ge360Brand.Border, GeRadius.PILL, 1)
    setPadding(dp(GeSpace.MD), dp(GeSpace.XS + 3), dp(GeSpace.MD), dp(GeSpace.XS + 3))
}

/** Bottone tenue Figma ("Manca qualcosa?"): fondo arancio chiaro, testo arancio scuro. */
fun Context.geSoftButton(label: String, onClick: () -> Unit): MaterialButton = MaterialButton(this).apply {
    text = label
    applyGe360Secondary()
    backgroundTintList = android.content.res.ColorStateList.valueOf(Ge360Brand.PrimarySoft)
    setTextColor(Ge360Brand.Accent)
    rippleColor = geFeedbackColor(Ge360Brand.Accent)
    setOnClickListener { onClick() }
}

/** Bottone-link Figma ("Chiudi", "Torna alla fase"): fondo bianco, testo blu. */
fun Context.geLinkButton(label: String, onClick: () -> Unit): MaterialButton = MaterialButton(this).apply {
    text = label
    applyGe360Secondary()
    backgroundTintList = android.content.res.ColorStateList.valueOf(Ge360Brand.Surface)
    setTextColor(Ge360Brand.TechnicalBlue)
    rippleColor = geFeedbackColor(Ge360Brand.TechnicalBlue)
    setOnClickListener { onClick() }
}

/** Margine standard tra un bottone e quello sopra. */
fun Context.geButtonParams(top: Int = GeSpace.SM): LinearLayout.LayoutParams =
    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        topMargin = dp(top)
    }
