package it.edilmilan.ge360.agenda

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import it.edilmilan.ge360.core.common.ui.*

/** Shared look of the calendar: one colour per kind of commitment, compact touch targets. */
internal object CalendarCards {
    fun color(layer: CalendarLayer): Int = when (layer) {
        CalendarLayer.APPOINTMENT -> Ge360Brand.TechnicalBlue
        CalendarLayer.WORK -> Ge360Brand.Success
        CalendarLayer.DEADLINE -> Ge360Brand.Danger
        CalendarLayer.CREW -> Ge360Brand.Accent
    }

    private fun largeText(context: Context) = context.resources.configuration.fontScale > 1.25f

    fun button(context: Context, label: String, active: Boolean = false, onClick: () -> Unit): MaterialButton =
        MaterialButton(context).apply {
            if (active) applyGe360Primary() else applyGe360Secondary()
            text = label
            textSize = GeType.BODY_SM
            minWidth = 0
            minimumWidth = 0
            setPadding(context.dp(GeSpace.XS), 0, context.dp(GeSpace.XS), 0)
            isSelected = active
            setOnClickListener { onClick() }
        }

    /** Short labels stay on one line; with enlarged text they stack instead of being cut. */
    fun row(context: Context, buttons: List<View>): LinearLayout = LinearLayout(context).apply {
        val stacked = largeText(context) && buttons.size > 1
        orientation = if (stacked) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        setPadding(0, context.dp(GeSpace.SM), 0, 0)
        buttons.forEachIndexed { index, button ->
            addView(button, LinearLayout.LayoutParams(if (stacked) -1 else 0, -2, if (stacked) 0f else 1f).apply {
                if (index > 0) { if (stacked) topMargin = context.dp(GeSpace.XS) else marginStart = context.dp(6) }
            })
        }
    }

    /** Layer switches double as the colour legend of the grid. */
    fun layerChips(context: Context, active: Set<CalendarLayer>, onToggle: (CalendarLayer) -> Unit): View =
        HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(0, context.dp(GeSpace.SM), 0, context.dp(GeSpace.XS))
            addView(LinearLayout(context).apply {
                CalendarLayer.values().forEach { layer ->
                    val on = layer in active
                    addView(LinearLayout(context).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        minimumHeight = context.dp(GeTouch.MINIMUM)
                        setPadding(context.dp(GeSpace.MD), 0, context.dp(GeSpace.MD), 0)
                        background = context.brandRounded(
                            if (on) Ge360Brand.Surface else Ge360Brand.Background,
                            if (on) color(layer) else Ge360Brand.Border, GeRadius.PILL, if (on) 2 else 1)
                        alpha = if (on) 1f else .6f
                        isClickable = true
                        isFocusable = true
                        contentDescription = layer.label + if (on) ", visibili" else ", nascosti"
                        setOnClickListener { onToggle(layer) }
                        addView(dot(context, color(layer)), dotParams(context, 10))
                        addView(context.geSignatureText(layer.label, GeType.BODY_SM, on))
                    }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = context.dp(GeSpace.SM) })
                }
            })
        }

    fun dot(context: Context, color: Int): View = View(context).apply {
        background = context.brandRounded(color, color, 6, 0)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun dotParams(context: Context, size: Int) = LinearLayout.LayoutParams(context.dp(size), context.dp(size)).apply {
        marginEnd = context.dp(6)
    }

    /** Card with a coloured edge, an optional time column and free content. */
    fun card(context: Context, color: Int, time: Pair<String, String>? = null, onClick: (() -> Unit)? = null,
             content: (LinearLayout) -> Unit): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        background = context.brandRounded(Ge360Brand.Surface, Ge360Brand.Border, GeRadius.CONTROL, 1)
        setPadding(context.dp(GeSpace.SM), context.dp(GeSpace.SM), context.dp(GeSpace.MD), context.dp(GeSpace.SM))
        addView(View(context).apply { background = context.brandRounded(color, color, 2, 0) },
            LinearLayout.LayoutParams(context.dp(4), -1).apply { marginEnd = context.dp(GeSpace.SM) })
        if (time != null) {
            val scale = context.resources.configuration.fontScale.coerceAtLeast(1f)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(context.geSignatureText(time.first, GeType.BODY, true))
                if (time.second.isNotBlank()) addView(context.geSignatureText(time.second, GeType.CAPTION))
            }, LinearLayout.LayoutParams((context.dp(52) * scale).toInt(), -2))
        }
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            content(this)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        if (onClick != null) {
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
    }

    fun title(context: Context, value: String): TextView = context.geSignatureText(value, GeType.H3, true)
    fun detail(context: Context, value: String): TextView = context.geSignatureText(value, GeType.BODY_SM)
    fun warning(context: Context, value: String): TextView = context.geSignatureText(value, GeType.BODY_SM).apply {
        setTextColor(Ge360Brand.Danger)
        setTypeface(typeface, Typeface.BOLD)
    }

    /** Jobsite name with its stable colour, so two sites on the same day are told apart. */
    fun site(context: Context, label: String, uuid: String): View = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        if (uuid.isNotBlank()) addView(dot(context, CalendarUxGrid.siteColor(uuid)), dotParams(context, 8))
        addView(detail(context, label), LinearLayout.LayoutParams(0, -2, 1f))
    }
}
