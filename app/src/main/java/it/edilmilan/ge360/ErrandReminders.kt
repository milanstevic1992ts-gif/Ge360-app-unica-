package it.edilmilan.ge360

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import it.edilmilan.ge360.core.common.WorkCalendar
import java.time.ZonedDateTime

/**
 * La segretaria due volte al giorno, solo se c'è qualcosa: la mattina la checklist di oggi, il tardo pomeriggio
 * «hai preso…?» per quello ancora aperto e l'anteprima di domani. Si risponde anche dall'avviso.
 */
internal object ErrandReminders {
    const val ACTION_ALARM = "it.edilmilan.ge360.action.ERRANDS"
    const val ACTION_DONE = "it.edilmilan.ge360.action.ERRANDS_DONE"
    const val ACTION_LATER = "it.edilmilan.ge360.action.ERRANDS_LATER"
    const val EXTRA_IDS = "ids"
    private const val CHANNEL_ID = "jarvis_errands"
    private const val NOTIFICATION_ID = 641
    private const val CODE = 64_100
    val SLOTS = listOf(6 to 45, 17 to 30)

    fun schedule(context: Context) {
        val app = context.applicationContext
        val next = SLOTS.map { (hour, minute) -> JobsiteToday.nextAt(ZonedDateTime.now(), hour, minute, SiteDayStore.ZONE) }.minBy { it.toInstant() }
        (app.getSystemService(Context.ALARM_SERVICE) as AlarmManager).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.toInstant().toEpochMilli(),
            PendingIntent.getBroadcast(app, CODE, Intent(app, ErrandReceiver::class.java).setAction(ACTION_ALARM), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
    }

    fun tell(context: Context) {
        val app = context.applicationContext
        if (!GreetingReminders.canNotify(app)) return
        val today = SiteDayStore.today()
        val morning = ZonedDateTime.now(SiteDayStore.ZONE).hour < 12
        val items = ErrandStore.list(app, today)
        // Di domenica e in ferie parla solo delle cose segnate proprio per quel giorno.
        val open = Errands.open(items, today).filter { !WorkCalendar.isOff(today) || it.due == today }
        val tomorrow = if (morning) emptyList() else Errands.forDay(items, today.plusDays(1), today).filter { it.due != null && !it.done }
        if (open.isEmpty() && tomorrow.isEmpty()) return
        val question = Errands.question(open, today)
        val title = when { open.isEmpty() -> "Per domani"; morning -> "Da prendere oggi"; else -> "Hai preso tutto?" }
        val text = listOfNotNull(if (morning) Errands.morning(open, today) else question, Errands.summary(tomorrow)?.let { if (open.isEmpty()) it else "Per domani:\n$it" }).joinToString("\n")
        val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Jarvis · promemoria", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "La mattina la checklist, alle 17:30 la domanda su quello che manca"
            })
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val builder = NotificationCompat.Builder(app, CHANNEL_ID).setSmallIcon(R.drawable.ic_today_note).setContentTitle(title).setContentText(text.lineSequence().first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(text)).setPriority(NotificationCompat.PRIORITY_DEFAULT).setAutoCancel(true)
            // Sul telefono bloccato non si leggono vie e lavori.
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(PendingIntent.getActivity(app, CODE + 1, TalkActivity.asking(app).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP), flags))
        if (open.isNotEmpty()) {
            fun answer(action: String, code: Int) = PendingIntent.getBroadcast(app, CODE + code,
                Intent(app, ErrandReceiver::class.java).setAction(action).putExtra(EXTRA_IDS, open.map { it.id }.toTypedArray()), flags)
            builder.addAction(0, if (open.all { it.kind == Errands.Kind.TODO }) "Fatto tutto" else "Preso tutto", answer(ACTION_DONE, 2))
            if (!morning) builder.addAction(0, "Non ancora", answer(ACTION_LATER, 3))
        }
        manager.notify(NOTIFICATION_ID, builder.build())
    }

    /** Vale per le cose che c'erano nell'avviso, non per quelle aggiunte dopo. */
    fun answered(context: Context, ids: Set<String>, done: Boolean) {
        val items = ErrandStore.list(context).filter { it.id in ids && !it.done }
        if (done) items.forEach { runCatching { ErrandStore.setDone(context, it, true) } } else if (items.isNotEmpty()) ErrandStore.later(context, items)
        dismiss(context)
    }

    fun dismiss(context: Context) = (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(NOTIFICATION_ID)
}

class ErrandReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val app = context.applicationContext
        val action = intent?.action ?: return
        val ids = intent.getStringArrayExtra(ErrandReminders.EXTRA_IDS).orEmpty().toSet()
        val pending = goAsync()
        Thread({
            try {
                runCatching {
                    when (action) {
                        ErrandReminders.ACTION_ALARM -> ErrandReminders.tell(app)
                        ErrandReminders.ACTION_DONE -> ErrandReminders.answered(app, ids, true)
                        ErrandReminders.ACTION_LATER -> ErrandReminders.answered(app, ids, false)
                    }
                }
                runCatching { ErrandReminders.schedule(app) }
            } finally {
                pending.finish()
            }
        }, "ge360-commissioni").start()
    }
}
