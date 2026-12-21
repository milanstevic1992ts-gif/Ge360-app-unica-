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
import it.edilmilan.ge360.core.common.GreetingAudience
import it.edilmilan.ge360.core.common.GreetingCalendar
import it.edilmilan.ge360.core.common.GreetingSettingsStore
import java.time.ZonedDateTime

/**
 * Passo 6 — la notifica del giorno degli auguri ("Natale: 14 clienti da salutare").
 *
 * Una sveglia ogni giorno all'orario scelto (9:00 di default, ora di Roma).
 * Quando suona, se oggi c'e' qualcuno da salutare arriva la notifica; se no,
 * niente. La sveglia si riprogramma dopo ogni suono, al riavvio del telefono,
 * dopo un aggiornamento dell'app, al cambio di ora o fuso e quando Milan cambia
 * orario o ricorrenze. La notifica apre solo la lista: non invia niente.
 */
internal object GreetingReminders {
    const val ACTION_REMINDER = "it.edilmilan.ge360.action.GREETINGS_REMINDER"
    private const val REQUEST_CODE = 56060
    private const val OPEN_CODE = 56061
    private const val CHANNEL_ID = "greetings_daily"
    private const val NOTIFICATION_ID = 560

    fun schedule(context: Context) {
        val app = context.applicationContext
        val settings = GreetingSettingsStore.load(app)
        val alarms = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pending = PendingIntent.getBroadcast(app, REQUEST_CODE,
            Intent(app, GreetingReminderReceiver::class.java).setAction(ACTION_REMINDER),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        // Come il promemoria delle paghe: sveglia non esatta ma consentita in risparmio
        // energetico. Puo' arrivare qualche minuto dopo l'orario, mai prima.
        val next = GreetingCalendar.nextAlarm(ZonedDateTime.now(), settings.hour, settings.minute)
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.toInstant().toEpochMilli(), pending)
    }

    fun canNotify(context: Context): Boolean = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** Legge la lista di oggi e, se c'e' qualcuno, mostra la notifica. */
    fun notifyToday(context: Context) {
        val app = context.applicationContext
        if (!canNotify(app)) return
        val rows = GreetingsReader.day(app).rows
        if (rows.isEmpty()) return
        val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Auguri ai clienti", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Il giorno di Natale, Capodanno, Pasqua e dei compleanni: chi salutare, con i messaggi pronti"
            })
        val open = PendingIntent.getActivity(app, OPEN_CODE,
            Intent(app, GreetingsTodayActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val title = GreetingAudience.notificationTitle(rows.map { GreetingAudience.Due(it.person.candidate, it.occasion) })
        val names = rows.map { it.person.candidate.fullName }.distinct()
        val text = when (names.size) {
            1 -> names.first() + ". Tocca per aprire: il messaggio è già pronto."
            2 -> names.joinToString(" e ") + ". Tocca per aprire: i messaggi sono già pronti."
            else -> names.take(2).joinToString(", ") + " e altri ${names.size - 2}. Tocca per aprire: i messaggi sono già pronti."
        }
        manager.notify(NOTIFICATION_ID, NotificationCompat.Builder(app, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_greetings)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build())
    }
}

class GreetingReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action.orEmpty()
        val app = context.applicationContext
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == Intent.ACTION_TIME_CHANGED || action == Intent.ACTION_TIMEZONE_CHANGED) {
            runCatching { GreetingReminders.schedule(app) }
            return
        }
        if (action != GreetingReminders.ACTION_REMINDER) return
        // Leggere clienti, preventivi e cantieri richiede qualche decina di millisecondi:
        // fuori dal thread principale, tenendo vivo il ricevitore con goAsync().
        val done = goAsync()
        Thread({
            try {
                runCatching { GreetingReminders.notifyToday(app) }
                runCatching { GreetingReminders.schedule(app) }
            } finally {
                done.finish()
            }
        }, "ge360-auguri").start()
    }
}
