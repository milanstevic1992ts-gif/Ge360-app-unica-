package it.edilmilan.ge360.core.common.ui

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.card.MaterialCardView
import it.edilmilan.ge360.core.common.ClientMind
import it.edilmilan.ge360.core.common.ClientReading

/** Colore della temperatura: lo stesso in Preventivi, scheda cliente e strategia. */
fun ClientReading.Heat.tone(): GeTone = when (this) {
    ClientReading.Heat.HOT -> GeTone.SUCCESS
    ClientReading.Heat.WARM -> GeTone.ACCENT
    ClientReading.Heat.COLD -> GeTone.DANGER
    ClientReading.Heat.UNKNOWN -> GeTone.NEUTRAL
}

fun ClientMind.Mood.tone(): GeTone = when (this) {
    ClientMind.Mood.HAPPY -> GeTone.SUCCESS
    ClientMind.Mood.CALM -> GeTone.INFO
    ClientMind.Mood.TENSE -> GeTone.DANGER
    ClientMind.Mood.UNKNOWN -> GeTone.NEUTRAL
}

fun Context.geHeatDot(heat: ClientReading.Heat, of: String, onClick: () -> Unit): View =
    geTemperatureDot(heat.tone(), heat.label, of, onClick)

/** Pallino della temperatura: piccolo da vedere, ma con un'area da toccare di misura piena. */
fun Context.geTemperatureDot(tone: GeTone, label: String, of: String, onClick: () -> Unit): View = FrameLayout(this).apply {
    Ge360Brand.sync(context)
    contentDescription = "Temperatura $label, $of. Tocca per i dettagli"
    addView(View(context).apply {
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(tone.color()) }
    }, FrameLayout.LayoutParams(dp(GeSpace.MD), dp(GeSpace.MD), Gravity.CENTER))
    minimumWidth = dp(GeTouch.MINIMUM)
    minimumHeight = dp(GeTouch.MINIMUM)
    val ripple = TypedValue()
    if (context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true) && ripple.resourceId != 0)
        setBackgroundResource(ripple.resourceId)
    setOnClickListener { onClick() }
}

/**
 * Riga di una trattativa: pallino toccabile (temperatura), nome e dettaglio
 * (tocco sul resto della riga), importo a destra. Disegno: Figma, "Preventivi · Da chiudere".
 */
fun Context.geDealRow(title: String, detail: String, value: String, heat: ClientReading.Heat,
                      onDot: () -> Unit, onClick: () -> Unit): MaterialCardView = MaterialCardView(this).apply {
    Ge360Brand.sync(context)
    applyGe360Card(stroke = Ge360Brand.Surface, radiusDp = GeRadius.ROW)
    strokeWidth = 0
    isClickable = true
    isFocusable = true
    contentDescription = listOf(title, detail, value).filter { it.isNotBlank() }.joinToString(", ")
    setOnClickListener { onClick() }
    addView(LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(GeTouch.COMFORTABLE)
        setPadding(0, dp(GeSpace.XS), dp(GeSpace.MD + 2), dp(GeSpace.XS))
        addView(geHeatDot(heat, title, onDot), LinearLayout.LayoutParams(dp(GeTouch.MINIMUM), dp(GeTouch.MINIMUM)))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            setPadding(0, dp(GeSpace.SM), 0, dp(GeSpace.SM))
            addView(TextView(context).apply {
                text = title
                textSize = GeType.BODY
                setTextColor(Ge360Brand.Text)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            })
            addView(TextView(context).apply {
                text = detail
                textSize = GeType.CAPTION
                setTextColor(Ge360Brand.TextSecondary)
                setPadding(0, dp(GeSpace.XS / 2), 0, 0)
                maxLines = 3
                ellipsize = TextUtils.TruncateAt.END
            })
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (value.isNotBlank()) addView(TextView(context).apply {
            text = value
            textSize = GeType.BODY
            setTextColor(Ge360Brand.Text)
            setTypeface(typeface, Typeface.BOLD)
            isSingleLine = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setPadding(dp(GeSpace.SM), 0, 0, 0)
        })
    })
    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        .apply { topMargin = dp(GeSpace.SM) }
}
