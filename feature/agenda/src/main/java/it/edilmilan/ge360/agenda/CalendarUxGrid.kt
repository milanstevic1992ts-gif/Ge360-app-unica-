package it.edilmilan.ge360.agenda

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.DragEvent
import android.widget.LinearLayout
import android.widget.TextView
import it.edilmilan.ge360.core.common.ui.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Compact grid: count and a few stable site markers, never a dense text wall. */
internal object CalendarUxGrid {
    fun siteColor(key:String):Int = listOf(Ge360Brand.TechnicalBlue,Ge360Brand.Accent,
        Ge360Brand.Success,Ge360Brand.Danger,Ge360Brand.Forest,Ge360Brand.Warning)[CalendarUxPolicy.colorSlot(key)]

    fun panel(context:Context,mode:OperationsPeriod,anchor:LocalDate,selected:LocalDate?,
              marks:Map<LocalDate,CalendarDayMark>,onDrop:((LocalDate,PlanningRow)->Unit)?=null,onSelect:(LocalDate)->Unit):View {
        fun dp(n:Int)=context.dp(n)
        val root=LinearLayout(context).apply { orientation=LinearLayout.VERTICAL }
        val labels=LinearLayout(context)
        listOf("Lun","Mar","Mer","Gio","Ven","Sab","Dom").forEach { day ->
            labels.addView(TextView(context).apply {
                text=day; textSize=11f; gravity=Gravity.CENTER; setTextColor(Ge360Brand.TextSecondary)
            },LinearLayout.LayoutParams(0,dp(24),1f))
        }
        root.addView(labels)
        val today=LocalDate.now()
        val (from,until)=OperationsPlanningPolicy.bounds(mode,anchor)
        val format=DateTimeFormatter.ofPattern("EEEE d MMMM yyyy",Locale.ITALY)
        CalendarUxPolicy.gridDays(mode,anchor).chunked(7).forEach { week ->
            val line=LinearLayout(context)
            week.forEach { day ->
                val active=day>=from && day<until
                val mark=marks[day]
                val chosen=day==selected
                val cell=LinearLayout(context).apply {
                    orientation=LinearLayout.VERTICAL; gravity=Gravity.CENTER
                    minimumHeight=dp(52)
                    background=context.brandRounded(
                        if(chosen) Ge360Brand.PrimarySoft else Ge360Brand.Surface,
                        if(day==today) Ge360Brand.Accent else Ge360Brand.Border,8,if(day==today) 2 else 1)
                    alpha=if(active) 1f else .45f
                    isClickable=active; isFocusable=active
                    contentDescription=day.format(format)+", "+(mark?.count ?: 0)+" impegni"+
                        (if(day==today) ", oggi" else "")+(if(chosen) ", selezionato" else "")
                    addView(TextView(context).apply {
                        text=day.dayOfMonth.toString(); textSize=15f
                        setTextColor(if(chosen) Ge360Brand.PrimaryDark else Ge360Brand.Text)
                        if(chosen || day==today) setTypeface(typeface,Typeface.BOLD)
                        gravity=Gravity.CENTER
                    })
                    if(mark!=null) {
                        addView(TextView(context).apply {
                            text=mark.count.toString(); textSize=10f; gravity=Gravity.CENTER
                            setTextColor(Ge360Brand.TextSecondary)
                        })
                        addView(LinearLayout(context).apply {
                            gravity=Gravity.CENTER
                            mark.siteKeys.take(3).forEach { key ->
                                addView(View(context).apply {
                                    background=context.brandRounded(siteColor(key),siteColor(key),4,0)
                                },LinearLayout.LayoutParams(dp(6),dp(6)).apply { marginEnd=dp(2) })
                            }
                        })
                    }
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
                line.addView(cell,LinearLayout.LayoutParams(0,-2,1f).apply { marginEnd=dp(1); bottomMargin=dp(1) })
            }
            root.addView(line)
        }
        return root
    }
}
