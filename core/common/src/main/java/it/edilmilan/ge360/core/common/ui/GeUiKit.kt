package it.edilmilan.ge360.core.common.ui

import android.content.Context
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import it.edilmilan.ge360.core.common.R

/** Converte dp in pixel usando la densità del device corrente. */
fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

/** Un'azione mostrata come icona nell'header di una schermata (es. "+", "⋮"). */
data class HeaderAction(
    val icon: Int,
    val description: String,
    val onClick: () -> Unit
)

/** Separate navigation controls from titles. Keep the whole width for the job or client name. */
fun buildScreenHeader(
    context: Context,
    title: String,
    onBack: (() -> Unit)? = null,
    actions: List<HeaderAction> = emptyList()
): LinearLayout = context.gePageHeader(title, null, onBack, actions, null, null)

fun buildScreenHeaderWithSubtitle(
    context: Context,
    title: String,
    subtitle: String? = null,
    onBack: () -> Unit,
    trailingLabel: String? = null,
    onTrailingClick: (() -> Unit)? = null
): LinearLayout = context.gePageHeader(title, subtitle, onBack, emptyList(), trailingLabel, onTrailingClick)

fun Context.gePageHeader(
    caption: String, detail: String? = null, back: (() -> Unit)? = null,
    actions: List<HeaderAction> = emptyList(), trailing: String? = null, runAction: (() -> Unit)? = null
): LinearLayout {
    Ge360Brand.sync(this)
    val config = resources.configuration
    val compact = GeVisualPolicy.stackedHeader(config.screenWidthDp, config.fontScale)
    val shortScreen = config.screenHeightDp in 1..540
    val root = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0,0,0,dp(GeSpace.MD))
    }
    val rail = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(GeTouch.MINIMUM)
    }
    fun icon(res: Int, label: String, tap: () -> Unit) = ImageButton(this).apply {
        setImageResource(res)
        setColorFilter(Ge360Brand.Forest)
        background = RippleDrawable(geFeedbackColor(Ge360Brand.Forest),
            brandRounded(fill = Ge360Brand.Surface, radiusDp = GeRadius.CONTROL, strokeDp = 0), null)
        contentDescription = label
        setOnClickListener { tap() }
    }
    fun square() = LinearLayout.LayoutParams(dp(GeTouch.MINIMUM),dp(GeTouch.MINIMUM))
    if (back != null) rail.addView(icon(R.drawable.ic_ge360_back,"Indietro",back),square())
    rail.addView(geSignatureText(if (shortScreen) caption else "GE360",GeType.H3,true).apply {
        if (shortScreen) androidx.core.view.ViewCompat.setAccessibilityHeading(this,true)
        setTextColor(Ge360Brand.Forest)
    }, LinearLayout.LayoutParams(0,-2,1f).apply { if (back != null) marginStart = dp(GeSpace.MD) })
    root.addView(rail)
    if (actions.isNotEmpty()) {
        val buttons = LinearLayout(this)
        actions.forEach { action ->
            buttons.addView(icon(action.icon,action.description,action.onClick),square().apply { marginStart = dp(GeSpace.XS) })
        }
        val host = android.widget.HorizontalScrollView(this).apply { addView(buttons) }
        if (actions.size > 2 || compact) root.addView(host) else rail.addView(host)
    } else if (trailing != null && runAction != null) {
        val button = geSecondaryButton(trailing, runAction).apply {
            minimumWidth = dp(100)
            minimumHeight = dp(52)
        }
        if (compact || trailing.length > 16) root.addView(button,LinearLayout.LayoutParams(-1,-2))
        else rail.addView(button, LinearLayout.LayoutParams(-2,-2))
    } else if (!compact && !shortScreen) {
        rail.addView(ge360Eyebrow("Edil Milan Stevic").apply { textSize = GeType.MICRO })
    }
    if (!shortScreen) root.addView(TextView(this).apply {
        text = caption
        applyGe360Title(if (compact) GeType.TITLE else GeType.DISPLAY)
        androidx.core.view.ViewCompat.setAccessibilityHeading(this,true)
        setPadding(0,dp(GeSpace.LG),0,0)
    })
    if (!detail.isNullOrBlank()) root.addView(geSignatureText(detail,GeType.BODY).apply {
        setPadding(0,dp(GeSpace.XS),0,0)
    })
    return root
}

/** Riepilogo aggiornabile sopra i filtri. Su schermi bassi lascia spazio alla lista. */
fun Context.geArchiveSummary(value: String): TextView {
    val small = resources.configuration.screenHeightDp in 1..620
    return geSignatureText(value, if (small) GeType.BODY else 21f, true).apply {
        background = brandRounded(Ge360Brand.Inverse, radiusDp = GeRadius.CARD, strokeDp = 0)
        setTextColor(Ge360Brand.OnInverse)
        gravity = Gravity.CENTER_VERTICAL
        val inset = dp(if (small) 10 else 18)
        setPadding(inset, inset, inset, inset)
        minimumHeight = dp(if (small) 48 else 68)
    }
}
