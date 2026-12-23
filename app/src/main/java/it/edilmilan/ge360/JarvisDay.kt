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
import it.edilmilan.ge360.agenda.AgendaDayPlan
import it.edilmilan.ge360.agenda.AgendaEntry
import it.edilmilan.ge360.agenda.AgendaStore
import it.edilmilan.ge360.centrocantiere.JobsiteWorkflowStore
import it.edilmilan.ge360.core.common.WorkCalendar
import it.edilmilan.ge360.giornata.DailyStore
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * Jarvis parla due volte al giorno, e solo se ha qualcosa da dire: alle 6:45 cosa ti aspetta, alle 18 cosa manca.
 * Il messaggio della sera riunisce quelli di prima: carico di domani, prossima fase, rate da chiedere e giornata da chiudere.
 * Restano a parte gli avvisi legati a un'ora: appuntamenti, paghe e auguri.
 */
internal object JarvisDay {
    const val ACTION_ALARM = "it.edilmilan.ge360.action.JARVIS_DAY"
    const val ACTION_DONE = "it.edilmilan.ge360.action.JARVIS_DONE"
    const val ACTION_LATER = "it.edilmilan.ge360.action.JARVIS_LATER"
    const val EXTRA_IDS = "ids"
    const val DEADLINES = "/api/v1/obligations?days=120"
    private const val CHANNEL_ID = "jarvis_day"
    private const val NOTIFICATION_ID = 641
    private const val CODE = 64_100
    private const val NOON = 12
    private val slots = listOf(6 to 45, 18 to 0)
    private val hour = DateTimeFormatter.ofPattern("H:mm")
    /** I canali che questi due messaggi sostituiscono: così non restano voci morte nelle impostazioni. */
    private val replaced = listOf("site_load_evening", "close_day_evening", "phase_supplies", "payment_rates", "jarvis_errands")

    fun schedule(context: Context) {
        val app = context.applicationContext
        val next = slots.map { (h, m) -> JobsiteToday.nextAt(ZonedDateTime.now(), h, m, SiteDayStore.ZONE) }.minBy { it.toInstant() }
        // Non esatta, come le altre: può arrivare qualche minuto dopo ma non consuma batteria.
        (app.getSystemService(Context.ALARM_SERVICE) as AlarmManager).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.toInstant().toEpochMilli(),
            PendingIntent.getBroadcast(app, CODE, Intent(app, JarvisDayReceiver::class.java).setAction(ACTION_ALARM), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
    }

    fun tell(context: Context) {
        val app = context.applicationContext
        val today = SiteDayStore.today()
        if (ZonedDateTime.now(SiteDayStore.ZONE).hour < NOON) morning(app, today) else evening(app, today)
    }

    /** Di domenica e in ferie parla solo delle cose segnate proprio per quel giorno. */
    private fun open(app: Context, today: LocalDate) = Errands.open(ErrandStore.list(app, today), today).filter { !WorkCalendar.isOff(today) || it.due == today }

    private fun phases(app: Context, day: LocalDate): List<String> {
        val (sites, records) = SiteDayStore.sites(app)
        return SiteDayPlanner.activeOn(sites, day).groupBy { it.site.id }.map { (id, rows) ->
            (records[id]?.let(ErrandStore::label) ?: rows.first().site.title) + " (" + rows.map { it.phase.lowercase() }.distinct().joinToString(", ") + ")" }
    }

    private fun morning(app: Context, today: LocalDate) {
        val errands = runCatching { open(app, today) }.getOrDefault(emptyList())
        val message = DayBrief.morning(DayBrief.Morning(
            sites = runCatching { phases(app, today) }.getOrDefault(emptyList()),
            appointments = runCatching { AgendaDayPlan.build(AgendaStore(app).list(), emptyList()).today.filter { it.entry?.kind == AgendaEntry.EVENT }
                .sortedBy { it.at }.map { Instant.ofEpochMilli(it.at).atZone(SiteDayStore.ZONE).format(hour) + " " + it.title } }.getOrDefault(emptyList()),
            errands = Errands.summary(errands),
            deadlines = runCatching { ServerReports.saved(app, DEADLINES)?.let { DayBrief.deadlines(Obligations.parse(it), today) } }.getOrNull().orEmpty())) ?: return
        notify(app, message, errands, evening = false)
    }

    private fun evening(app: Context, today: LocalDate) {
        // Prima gli acquisti della prossima fase, così il carico di domani li conta già. Le rate si aggiornano comunque.
        val supplies = runCatching { PhaseSuppliesStore.evening(app) }.getOrDefault(emptyList())
        val rates = runCatching { PaymentRatesSync.evening(app) }.getOrDefault(emptyList())
        val errands = runCatching { open(app, today) }.getOrDefault(emptyList())
        val tomorrow = today.plusDays(1)
        val load = runCatching { SiteDayStore.read(app, tomorrow).load }.getOrNull()
        val planned = runCatching { Errands.forDay(ErrandStore.list(app, today), tomorrow, today).filter { it.due != null && !it.done } }.getOrDefault(emptyList())
        val message = DayBrief.evening(DayBrief.Evening(
            question = Errands.question(errands, today),
            crew = runCatching { withoutCrew(app, today).map { it.second } }.getOrDefault(emptyList()),
            tomorrow = listOfNotNull(runCatching { phases(app, tomorrow) }.getOrDefault(emptyList()).takeIf { it.isNotEmpty() }?.joinToString(", "),
                load?.takeIf { !it.empty }?.let(SiteDayPlanner::notificationText), Errands.summary(planned)),
            money = rates.map { (job, lines) -> ErrandStore.label(job) + ": " + lines.first() },
            supplies = supplies.map { (job, lines) -> ErrandStore.label(job) + ": " + lines.first() + if (lines.size > 1) " e altro" else "" })) ?: return
        notify(app, message, errands, evening = true)
    }

    /** I cantieri dove oggi si è lavorato e non c'è ancora nessuna presenza. Identificativo e nome. */
    fun withoutCrew(context: Context, day: LocalDate): List<Pair<String, String>> {
        val from = day.atStartOfDay(SiteDayStore.ZONE).toInstant().toEpochMilli()
        val until = day.plusDays(1).atStartOfDay(SiteDayStore.ZONE).toInstant().toEpochMilli()
        val (sites, records) = SiteDayStore.sites(context)
        return DailyStore(context).use { daily -> JobsiteWorkflowStore(context).use { work ->
            sites.filter { site ->
                daily.sessions(day.toString(), site.id).isEmpty() && JobsiteToday.shouldClose(site, day, false,
                    work.operationsCompletedIds(site.id, from, until).isNotEmpty(), daily.report(site.id, day.toString())?.closed == true)
            }
        } }.map { it.id to ErrandStore.label(records.getValue(it.id)) }
    }

    private fun notify(app: Context, message: DayBrief.Message, errands: List<Errands.Item>, evening: Boolean) {
        if (!GreetingReminders.canNotify(app)) return
        val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            replaced.forEach(manager::deleteNotificationChannel)
            manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Jarvis", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Due messaggi al giorno: la mattina cosa ti aspetta, alle 18 cosa manca"
            })
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val builder = NotificationCompat.Builder(app, CHANNEL_ID).setSmallIcon(R.drawable.ic_jarvis_mic).setContentTitle(message.title).setContentText(message.text.lineSequence().first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(message.text)).setPriority(NotificationCompat.PRIORITY_DEFAULT).setAutoCancel(true)
            // Sul telefono bloccato non si leggono vie e lavori.
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(PendingIntent.getActivity(app, CODE + 1, TalkActivity.asking(app).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP), flags))
        if (errands.isNotEmpty()) {
            fun answer(action: String, code: Int) = PendingIntent.getBroadcast(app, CODE + code,
                Intent(app, JarvisDayReceiver::class.java).setAction(action).putExtra(EXTRA_IDS, errands.map { it.id }.toTypedArray()), flags)
            builder.addAction(0, if (errands.all { it.kind == Errands.Kind.TODO }) "Fatto tutto" else "Preso tutto", answer(ACTION_DONE, 2))
            if (evening) builder.addAction(0, "Non ancora", answer(ACTION_LATER, 3))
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

class JarvisDayReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val app = context.applicationContext
        val action = intent?.action ?: return
        val ids = intent.getStringArrayExtra(JarvisDay.EXTRA_IDS).orEmpty().toSet()
        val pending = goAsync()
        Thread({
            try {
                // Prima la prossima sveglia: un archivio che non si legge non deve zittire i giorni dopo.
                runCatching { JarvisDay.schedule(app) }
                runCatching {
                    when (action) {
                        JarvisDay.ACTION_ALARM -> JarvisDay.tell(app)
                        JarvisDay.ACTION_DONE -> JarvisDay.answered(app, ids, true)
                        JarvisDay.ACTION_LATER -> JarvisDay.answered(app, ids, false)
                    }
                }
            } finally {
                pending.finish()
            }
        }, "ge360-jarvis").start()
    }
}
