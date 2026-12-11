package it.edilmilan.ge360.agenda

import android.content.Context
import android.view.View
import android.view.DragEvent
import android.widget.LinearLayout
import android.widget.TextView
import it.edilmilan.ge360.core.common.ui.*
import java.time.LocalDate
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Readable 24-hour grid. Parallel events are stacked, not hidden under each other.
 * Unspecified duration is a start marker, never a fabricated time block. */
internal object CalendarHourGrid {
    fun label(row:CalendarTimedRow):String {
        val f=DateTimeFormatter.ofPattern("HH:mm")
        val start=row.time.format(f)
        if(row.entry.durationMinutes==0) return "$start · durata non impostata"
        val zone=ZoneId.systemDefault()
        val end=Instant.ofEpochMilli(row.endAt).atZone(zone)
        return start+" – "+(if(end.toLocalDate()>row.day) "24:00" else end.toLocalTime().format(f))
    }

    fun panel(context:Context,day:LocalDate,rows:List<CalendarTimedRow>,work:List<WorkflowHourBlock> = emptyList(),onWork:(WorkflowHourBlock)->Unit = {},onDrag:((View,WorkflowHourBlock)->Boolean)?=null,onDrop:((Int,PlanningRow)->Unit)?=null,onOpen:(CalendarTimedRow)->Unit):View {
        val root=LinearLayout(context).apply { orientation=LinearLayout.VERTICAL }
        val zone=ZoneId.systemDefault()
        val sorted=rows.sortedBy { it.at }
        for(hour in 0..23) {
            val line=LinearLayout(context).apply {
                orientation=LinearLayout.HORIZONTAL
                minimumHeight=context.dp(44)
                setPadding(0,context.dp(3),0,context.dp(3))
                background=context.brandRounded(Ge360Brand.Surface,Ge360Brand.Border,4,1)
            }
            line.addView(TextView(context).apply {
                text="%02d:00".format(java.util.Locale.ROOT,hour); textSize=12f
                setTextColor(Ge360Brand.TextSecondary)
            },LinearLayout.LayoutParams(context.dp(54),-2))
            val items=LinearLayout(context).apply { orientation=LinearLayout.VERTICAL }
            val starting=sorted.filter { it.time.hour==hour }
            val continuing=sorted.filter { row ->
                row.time.hour<hour && row.endAt>day.atTime(hour,0).atZone(zone).toInstant().toEpochMilli()
            }
            (starting+continuing).distinctBy { it.entry.id to it.occurrenceAt }.forEach { row ->
                items.addView(TextView(context).apply {
                    text=(if(row in starting) label(row) else "↳ In corso")+ " · "+row.entry.title
                    textSize=13f; setTextColor(Ge360Brand.Text)
                    setPadding(context.dp(8),context.dp(6),context.dp(8),context.dp(6))
                    background=context.brandRounded(Ge360Brand.Surface,CalendarUxGrid.siteColor(row.entry.jobsiteGe360Id),6,2)
                    isClickable=true; isFocusable=true
                    setOnClickListener { onOpen(row) }
                },LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=context.dp(3) })
            }
            work.filter { it.visibleAt(hour) }.forEach { block ->
                items.addView(TextView(context).apply {
                    text=(if(block.start/60==hour) block.item.details.timeLabel() else "↳ In corso")+" · "+block.item.title+" · Lavorazione"
                    textSize=13f; setTextColor(Ge360Brand.Text)
                    setPadding(context.dp(8),context.dp(6),context.dp(8),context.dp(6))
                    background=context.brandRounded(Ge360Brand.Surface,CalendarUxGrid.siteColor(block.item.jobsiteUuid),6,2)
                    isClickable=true; isFocusable=true
                    setOnClickListener { onWork(block) }
                    if(onDrag!=null && block.item.isOpen) setOnLongClickListener { onDrag(it,block) }
                },LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=context.dp(3) })
            }
            if(onDrop!=null) line.setOnDragListener { _,event ->
                val row=event.localState as? PlanningRow
                if(row==null || !row.item.isOpen) false else when(event.action) {
                    DragEvent.ACTION_DRAG_STARTED -> true
                    DragEvent.ACTION_DRAG_ENTERED -> { line.alpha=.65f; true }
                    DragEvent.ACTION_DRAG_EXITED,DragEvent.ACTION_DRAG_ENDED -> { line.alpha=1f; true }
                    DragEvent.ACTION_DROP -> { line.alpha=1f; onDrop(hour*60,row); true }
                    else -> true
                }
            }
            line.addView(items,LinearLayout.LayoutParams(0,-2,1f))
            root.addView(line,LinearLayout.LayoutParams(-1,-2))
        }
        return root
    }
}
