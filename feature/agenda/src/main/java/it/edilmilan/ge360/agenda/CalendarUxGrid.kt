package it.edilmilan.ge360.agenda

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.view.DragEvent
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import it.edilmilan.ge360.core.common.WorkCalendar
import it.edilmilan.ge360.core.common.ui.*
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Compact grid: today is a filled circle, one coloured dot per kind of commitment. */
internal object CalendarUxGrid {
    fun siteColor(key:String):Int = listOf(Ge360Brand.TechnicalBlue,Ge360Brand.Accent,
        Ge360Brand.Success,Ge360Brand.Danger,Ge360Brand.Forest,Ge360Brand.Warning)[CalendarUxPolicy.colorSlot(key)]

    fun panel(context:Context,mode:OperationsPeriod,anchor:LocalDate,selected:LocalDate?,
              marks:Map<LocalDate,Map<CalendarLayer,Int>>,onDrop:((LocalDate,PlanningRow)->Unit)?=null,onSelect:(LocalDate)->Unit):View {
        fun dp(n:Int)=context.dp(n)
        val root=LinearLayout(context).apply {
            orientation=LinearLayout.VERTICAL
            background=context.brandRounded(Ge360Brand.Surface,Ge360Brand.Border,GeRadius.CARD,1)
            setPadding(dp(6),dp(GeSpace.SM),dp(6),dp(GeSpace.SM))
        }
        val labels=LinearLayout(context)
        listOf("Lun","Mar","Mer","Gio","Ven","Sab","Dom").forEach { day ->
            labels.addView(TextView(context).apply {
                text=day; textSize=GeType.CAPTION; gravity=Gravity.CENTER; setTextColor(Ge360Brand.TextSecondary)
            },LinearLayout.LayoutParams(0,-2,1f).apply { bottomMargin=dp(GeSpace.XS) })
        }
        root.addView(labels)
        val today=LocalDate.now()
        val (from,until)=OperationsPlanningPolicy.bounds(mode,anchor)
        val format=DateTimeFormatter.ofPattern("EEEE d MMMM yyyy",Locale.ITALY)
        val scale=context.resources.configuration.fontScale.coerceAtLeast(1f)
        val circle=(dp(30)*scale).toInt()
        CalendarUxPolicy.gridDays(mode,anchor).chunked(7).forEach { week ->
            val line=LinearLayout(context)
            week.forEach { day ->
                val active=day>=from && day<until
                val mark=marks[day].orEmpty()
                val chosen=day==selected
                // Natale, Pasqua e ferie: fondo verde tenue, si vedono senza aprire il giorno.
                val free=WorkCalendar.closureAt(day)
                val cell=LinearLayout(context).apply {
                    orientation=LinearLayout.VERTICAL; gravity=Gravity.CENTER_HORIZONTAL
                    minimumHeight=dp(52)
                    setPadding(0,dp(GeSpace.XS),0,dp(GeSpace.XS))
                    background=context.brandRounded(if(chosen) Ge360Brand.PrimarySoft else if(free!=null) Ge360Brand.ForestSoft else Color.TRANSPARENT,
                        if(chosen) Ge360Brand.PrimaryDark else Color.TRANSPARENT,GeRadius.SMALL,if(chosen) 2 else 0)
                    alpha=if(active) 1f else .35f
                    isClickable=active; isFocusable=active
                    contentDescription=day.format(format)+", "+
                        (if(mark.isEmpty()) "nessun impegno" else mark.entries.joinToString(", ") { it.key.label+" "+it.value })+
                        (if(free!=null) ", libero: "+free.label else "")+
                        (if(day==today) ", oggi" else "")+(if(chosen) ", selezionato" else "")
                    addView(TextView(context).apply {
                        text=day.dayOfMonth.toString(); textSize=GeType.BODY
                        gravity=Gravity.CENTER
                        setTextColor(when {
                            day==today -> Ge360Brand.OnPrimary
                            chosen -> Ge360Brand.PrimaryDark
                            day.dayOfWeek==DayOfWeek.SUNDAY || free!=null -> Ge360Brand.Danger
                            else -> Ge360Brand.Text
                        })
                        if(chosen || day==today) setTypeface(typeface,Typeface.BOLD)
                        if(day==today) background=context.brandRounded(Ge360Brand.PrimaryDark,Ge360Brand.PrimaryDark,60,0)
                    },LinearLayout.LayoutParams(circle,circle))
                    if(mark.isNotEmpty()) addView(LinearLayout(context).apply {
                        gravity=Gravity.CENTER
                        CalendarLayer.values().filter { (mark[it] ?: 0)>0 }.forEach { layer ->
                            addView(CalendarCards.dot(context,CalendarCards.color(layer)),
                                LinearLayout.LayoutParams(dp(6),dp(6)).apply { marginStart=dp(1); marginEnd=dp(1) })
                        }
                    },LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(3) })
                    if(active) setOnClickListener { onSelect(day) }
                    if(active && onDrop!=null) setOnDragListener { _,event ->
                        val row=event.localState as? PlanningRow
                        if(row==null || !row.item.isOpen) false else when(event.action) {
                            DragEvent.ACTION_DRAG_STARTED -> true
                            DragEvent.ACTION_DRAG_ENTERED -> { alpha=.65f; true }
                            DragEvent.ACTION_DRAG_EXITED,DragEvent.ACTION_DRAG_ENDED -> { alpha=1f; true }
                            DragEvent.ACTION_DROP -> { alpha=1f; onDrop(day,row); true }
                            else -> true
                        }
                    }
                }
                line.addView(cell,LinearLayout.LayoutParams(0,-1,1f).apply { marginEnd=dp(1); bottomMargin=dp(1) })
            }
            root.addView(line,LinearLayout.LayoutParams(-1,-2))
        }
        return root
    }
}
