package it.edilmilan.ge360.agenda

import android.content.Context
import android.graphics.Typeface
import android.view.DragEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import it.edilmilan.ge360.core.common.ui.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Readable hour grid that opens on the working day. Parallel events are stacked, never hidden.
 * Unspecified duration is a start marker, never a fabricated time block. */
internal object CalendarHourGrid {
    fun label(row:CalendarTimedRow):String {
        val f=DateTimeFormatter.ofPattern("HH:mm")
        val start=row.time.format(f)
        if(row.entry.durationMinutes==0) return start
        val end=Instant.ofEpochMilli(row.endAt).atZone(ZoneId.systemDefault())
        return start+" – "+(if(end.toLocalDate()>row.day) "24:00" else end.toLocalTime().format(f))
    }

    /** [nowHour] is null when the shown day is not today. */
    fun panel(context:Context,day:LocalDate,rows:List<CalendarTimedRow>,work:List<WorkflowHourBlock>,
              overlaps:Set<String>,nowHour:Int?,allHours:Boolean,onToggleHours:()->Unit,onSlot:(Int)->Unit,
              detail:(CalendarTimedRow)->String,workDetail:(WorkflowHourBlock)->String,
              onWork:(WorkflowHourBlock)->Unit,onDrag:(View,WorkflowHourBlock)->Boolean,
              onDrop:(Int,PlanningRow)->Unit,onOpen:(CalendarTimedRow)->Unit):View {
        val root=LinearLayout(context).apply {
            orientation=LinearLayout.VERTICAL
            background=context.brandRounded(Ge360Brand.Surface,Ge360Brand.Border,GeRadius.CARD,1)
            setPadding(context.dp(GeSpace.SM),context.dp(GeSpace.XS),context.dp(GeSpace.SM),context.dp(GeSpace.XS))
        }
        val zone=ZoneId.systemDefault()
        val sorted=rows.sortedBy { it.at }
        val hours=CalendarUxPolicy.visibleHours(rows,work,allHours)
        val labelWidth=(context.dp(50)*context.resources.configuration.fontScale.coerceAtLeast(1f)).toInt()
        for(hour in hours) {
            val isNow=hour==nowHour
            if(hour!=hours.first) root.addView(View(context).apply {
                setBackgroundColor(if(isNow) Ge360Brand.Danger else Ge360Brand.Border)
            },LinearLayout.LayoutParams(-1,context.dp(if(isNow) 2 else 1)))
            val line=LinearLayout(context).apply {
                orientation=LinearLayout.HORIZONTAL
                minimumHeight=context.dp(GeTouch.MINIMUM)
                setPadding(0,context.dp(GeSpace.XS),0,context.dp(GeSpace.XS))
                isClickable=true; isFocusable=true
                contentDescription="Ore $hour, tocca per aggiungere un impegno"
                setOnClickListener { onSlot(hour*60) }
            }
            line.addView(TextView(context).apply {
                text="%02d:00".format(Locale.ROOT,hour); textSize=GeType.BODY_SM
                setTextColor(if(isNow) Ge360Brand.Danger else Ge360Brand.TextSecondary)
                if(isNow) setTypeface(typeface,Typeface.BOLD)
            },LinearLayout.LayoutParams(labelWidth,-2))
            val items=LinearLayout(context).apply { orientation=LinearLayout.VERTICAL }
            val starting=sorted.filter { it.time.hour==hour }
            val continuing=sorted.filter { row ->
                row.time.hour<hour && row.endAt>day.atTime(hour,0).atZone(zone).toInstant().toEpochMilli()
            }
            (starting+continuing).distinctBy { it.entry.id to it.occurrenceAt }.forEach { row ->
                val first=row in starting
                items.addView(block(context,CalendarCards.color(CalendarLayer.APPOINTMENT),
                    if(first) label(row)+" · "+row.entry.title else "↳ "+row.entry.title,
                    if(first) detail(row) else "",first && row.entry.id in overlaps) { onOpen(row) },blockParams(context))
            }
            work.filter { it.visibleAt(hour) }.forEach { item ->
                val first=item.start/60==hour
                val view=block(context,CalendarCards.color(CalendarLayer.WORK),
                    if(first) (item.item.details.timeLabel().orEmpty()+" · "+item.item.title) else "↳ "+item.item.title,
                    if(first) workDetail(item) else "",false) { onWork(item) }
                if(item.item.isOpen) view.setOnLongClickListener { onDrag(it,item) }
                items.addView(view,blockParams(context))
            }
            line.setOnDragListener { _,event ->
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
        root.addView(CalendarCards.button(context,if(allHours) "Mostra solo l'orario di lavoro" else "Mostra tutte le 24 ore") {
            onToggleHours()
        },LinearLayout.LayoutParams(-1,-2).apply { topMargin=context.dp(GeSpace.XS) })
        return root
    }

    private fun blockParams(context:Context)=LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=context.dp(3) }

    private fun block(context:Context,color:Int,title:String,detail:String,overlap:Boolean,onClick:()->Unit):LinearLayout =
        CalendarCards.card(context,color,onClick=onClick) { box ->
            box.addView(context.geSignatureText(title,GeType.BODY,true))
            if(detail.isNotBlank()) box.addView(CalendarCards.detail(context,detail))
            if(overlap) box.addView(CalendarCards.warning(context,"Si sovrappone a un altro impegno"))
        }
}
