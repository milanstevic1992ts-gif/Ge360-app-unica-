package it.edilmilan.ge360

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.time.ZonedDateTime

/**
 * Passo 3 — la notifica delle 18: "Domani: Bagno Rossetti (posa) e Cucina Verdi
 * (demolizione) · 23 cose da caricare · 4 da comprare".
 *
 * Una sveglia ogni sera alle 18 (ora di Roma). Se domani c'e' almeno una fase con
 * una data, arriva la notifica; se no, niente. La sveglia si riprogramma dopo ogni
 * suono, al riavvio, dopo un aggiornamento e al cambio di ora o fuso. Le fasi
 * spostate in Piano lavorazioni contano da sole: la lista si legge al momento.
 */
internal object SiteLoadReminders {
    const val ACTION_REMINDER = "it.edilmilan.ge360.action.SITE_LOAD_REMINDER"
    private const val REQUEST_CODE = 57070
    private const val OPEN_CODE = 57071
    private const val CHANNEL_ID = "site_load_evening"
    private const val NOTIFICATION_ID = 570
    const val HOUR = 18

    /** Prossime 18:00 dopo [now]. */
    fun nextAlarm(now: ZonedDateTime): ZonedDateTime {
        val today = now.withZoneSameInstant(SiteDayStore.ZONE).toLocalDate().atTime(HOUR, 0).atZone(SiteDayStore.ZONE)
        return if (today.isAfter(now)) today else today.plusDays(1)
    }

    fun schedule(context: Context) {
        val app = context.applicationContext
        val alarms = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pending = PendingIntent.getBroadcast(app, REQUEST_CODE,
            Intent(app, SiteLoadReminderReceiver::class.java).setAction(ACTION_REMINDER),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        // Come auguri e paghe: non esatta ma consentita in risparmio energetico. Puo' arrivare qualche minuto dopo.
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextAlarm(ZonedDateTime.now()).toInstant().toEpochMilli(), pending)
    }

    private fun canNotify(context: Context): Boolean = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun notifyTomorrow(context: Context) {
        val app = context.applicationContext
        if (!canNotify(app)) return
        val tomorrow = SiteDayStore.today().plusDays(1)
        val load = SiteDayStore.read(app, tomorrow).load
        val title = SiteDayPlanner.notificationTitle(load) ?: return
        val text = SiteDayPlanner.notificationText(load)
        val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Carico di domani", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Alle 18: cosa caricare sul furgone e cosa comprare per le fasi del giorno dopo"
            })
        val open = PendingIntent.getActivity(app, OPEN_CODE,
            Intent(app, SiteLoadActivity::class.java).putExtra(SiteLoadActivity.EXTRA_DATE, tomorrow.toString())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        manager.notify(NOTIFICATION_ID, NotificationCompat.Builder(app, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_site_load)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build())
    }
}

class SiteLoadReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action.orEmpty()
        val app = context.applicationContext
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == Intent.ACTION_TIME_CHANGED || action == Intent.ACTION_TIMEZONE_CHANGED) {
            runCatching { SiteLoadReminders.schedule(app) }
            return
        }
        if (action != SiteLoadReminders.ACTION_REMINDER) return
        // Leggere cantieri, checklist e attrezzi: fuori dal thread principale.
        val done = goAsync()
        Thread({
            try {
                // Prima gli acquisti della prossima fase, cosi' il carico di domani li conta gia'.
                runCatching { PhaseSuppliesStore.evening(app) }
                runCatching { SiteLoadReminders.notifyTomorrow(app) }
                runCatching { PaymentRatesSync.evening(app) }
                runCatching { SiteLoadReminders.schedule(app) }
            } finally {
                done.finish()
            }
        }, "ge360-carico").start()
    }
}
