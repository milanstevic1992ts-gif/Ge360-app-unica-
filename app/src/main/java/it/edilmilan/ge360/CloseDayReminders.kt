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
import it.edilmilan.ge360.centrocantiere.JobsiteWorkflowStore
import it.edilmilan.ge360.giornata.DailyStore
import java.time.LocalDate
import java.time.ZonedDateTime

/**
 * Alle 18:30, dopo gli avvisi delle 18: «Chiudi la giornata» per i cantieri dove
 * oggi si e' lavorato (fase in programma, lavoro spuntato o presenza) e la
 * giornata e' ancora aperta. Un avviso per cantiere; toccandolo si apre il primo
 * passo sul giorno giusto, anche la mattina dopo.
 */
internal object CloseDayReminders {
    const val ACTION_REMINDER = "it.edilmilan.ge360.action.CLOSE_DAY_REMINDER"
    private const val REQUEST_CODE = 60070
    private const val NOTIFICATION_BASE = 60_100
    private const val CHANNEL_ID = "close_day_evening"
    private const val HOUR = 18
    private const val MINUTE = 30

    fun schedule(context: Context) {
        val app = context.applicationContext
        val alarms = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pending = PendingIntent.getBroadcast(app, REQUEST_CODE,
            Intent(app, CloseDayReminderReceiver::class.java).setAction(ACTION_REMINDER),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        // Non esatta, come quella delle 18: puo' arrivare qualche minuto dopo ma non consuma batteria.
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,
            JobsiteToday.nextAt(ZonedDateTime.now(), HOUR, MINUTE, SiteDayStore.ZONE).toInstant().toEpochMilli(), pending)
    }

    fun evening(context: Context) {
        val app = context.applicationContext
        if (!GreetingReminders.canNotify(app)) return
        val day = SiteDayStore.today()
        val from = day.atStartOfDay(SiteDayStore.ZONE).toInstant().toEpochMilli()
        val until = day.plusDays(1).atStartOfDay(SiteDayStore.ZONE).toInstant().toEpochMilli()
        val (sites, records) = SiteDayStore.sites(app)
        for (site in sites) runCatching {
            val (present, closed) = DailyStore(app).use { store ->
                store.sessions(day.toString(), site.id).isNotEmpty() to (store.report(site.id, day.toString())?.closed == true)
            }
            val ticked = JobsiteWorkflowStore(app).use { it.operationsCompletedIds(site.id, from, until) }.isNotEmpty()
            if (!JobsiteToday.shouldClose(site, day, present, ticked, closed)) return@runCatching
            notify(app, site.title, notificationId(records.getValue(site.id).id), site.id, day,
                JobsiteToday.closingHint(present, SiteDayStore.photosToday(app, site.id, day) > 0))
        }
    }

    /** Giornata chiusa a mano: l'avviso rimasto in alto non serve piu'. */
    fun dismiss(context: Context, localId: Long) =
        (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(notificationId(localId))

    private fun notificationId(localId: Long) = NOTIFICATION_BASE + (localId % 1000).toInt()

    private fun notify(app: Context, title: String, id: Int, siteId: String, day: LocalDate, text: String) {
        val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Chiudi la giornata", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Alle 18:30, solo per i cantieri dove hai lavorato e la giornata è ancora aperta"
            })
        val open = PendingIntent.getActivity(app, id, CloseDayActivity.launch(app, siteId, day)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        manager.notify(id, NotificationCompat.Builder(app, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_today_hours)
            .setContentTitle("Chiudi la giornata · $title")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build())
    }
}

class CloseDayReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val app = context.applicationContext
        when (intent?.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> runCatching { CloseDayReminders.schedule(app) }
            CloseDayReminders.ACTION_REMINDER -> {
                // Letture dagli archivi: fuori dal thread principale.
                val done = goAsync()
                Thread({
                    try {
                        runCatching { CloseDayReminders.evening(app) }
                        runCatching { CloseDayReminders.schedule(app) }
                    } finally {
                        done.finish()
                    }
                }, "ge360-chiusura").start()
            }
        }
    }
}
