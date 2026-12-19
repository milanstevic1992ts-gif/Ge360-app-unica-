package it.edilmilan.ge360.agenda

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import it.edilmilan.ge360.centrocantiere.JobsiteWorkflowStore
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.centrocantiere.QuickCapturePolicy
import kotlin.concurrent.thread

/**
 * One inexact alarm for the earliest pending reminder. No exact-alarm permission,
 * background service or network connection is required.
 */
object AgendaReminderScheduler {
    const val ACTION_DUE = "it.edilmilan.ge360.agenda.REMINDER_DUE"
    private const val CHANNEL = "ge360_agenda_reminders"
    private const val REQUEST = 76231
    private const val WORKFLOW_CHANGED = "it.edilmilan.ge360.agenda.WORKFLOW_CHANGED"
    private const val CLAIMS = "ge360_workflow_reminder_claims"
    private fun workflow(context:Context,now:Long):List<WorkflowAlert> {
        val sites=JobsiteStore(context).use { it.list().filter { j -> j.status!=JobsiteStore.STATUS_ARCHIVED && j.status!=JobsiteStore.STATUS_COMPLETED }.map { j -> j.ge360Id }.toSet() }
        val tasks=JobsiteWorkflowStore(context).use { it.reminderItems() }.filter { it.jobsiteUuid in sites || it.jobsiteUuid==QuickCapturePolicy.GENERAL_SCOPE }
        val claimed=context.getSharedPreferences(CLAIMS,Context.MODE_PRIVATE).all.mapNotNull { (k,v) -> (v as? Long)?.let { k to it } }.toMap()
        return WorkflowReminderPolicy.candidates(tasks,now,claimed)
    }

    fun notificationsAllowed(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        return manager.areNotificationsEnabled() &&
            (Build.VERSION.SDK_INT < 33 ||
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
    }

    @Synchronized fun reschedule(context: Context) {
        val alarm = context.getSystemService(AlarmManager::class.java) ?: return
        val pending = PendingIntent.getBroadcast(context, REQUEST,
            Intent(context, AgendaReminderReceiver::class.java).setAction(ACTION_DUE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        alarm.cancel(pending)
        if (!notificationsAllowed(context)) return
        val nearest = runCatching { AgendaStore(context).list().asSequence()
            .filter { it.kind != AgendaEntry.NOTE && !it.completed &&
                it.reminderEnabled && it.dueAt > 0 && it.alertedDueAt != it.dueAt }
            .map { it.dueAt - it.reminderLeadMinutes * 60_000L }
            .minOrNull() }.getOrNull()
        val work=runCatching { workflow(context,System.currentTimeMillis()).firstOrNull()?.at }.getOrNull()
        val next=listOfNotNull(nearest,work).minOrNull() ?: return
        alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,
            maxOf(next, System.currentTimeMillis() + 3_000L), pending)
    }

    @Synchronized fun dispatch(context: Context) {
        if (!notificationsAllowed(context)) { reschedule(context); return }
        val due = runCatching { AgendaStore(context).claimDueAlerts(System.currentTimeMillis()) }.getOrDefault(emptyList())
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (due.isNotEmpty()) manager.createNotificationChannel(NotificationChannel(
            CHANNEL, "Promemoria GE360", NotificationManager.IMPORTANCE_DEFAULT))
        due.take(10).forEach { item ->
            val privateItem = item.scope == AgendaEntry.PRIVATE
            val click = PendingIntent.getActivity(context, item.id.hashCode(),
                Intent(context, AgendaActivity::class.java)
                    .putExtra(AgendaActivity.EXTRA_EDIT_ENTRY_ID, item.id)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val neutral = "Apri GE360 per consultare il promemoria."
            val publicVersion = Notification.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setContentTitle("GE360 · Promemoria")
                .setContentText(neutral).build()
            val notification = Notification.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setContentTitle(if (privateItem) "GE360 · Promemoria privato" else "GE360 · Promemoria")
                .setContentText(if (privateItem) neutral else item.title)
                .setContentIntent(click)
                .setAutoCancel(true)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setPublicVersion(publicVersion)
                .build()
            manager.notify(item.id.hashCode(), notification)
        }
        if (due.size > 10) {
            val more = due.size - 10
            val click = PendingIntent.getActivity(context, REQUEST + 1,
                Intent(context, AgendaActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            manager.notify(REQUEST + 1, Notification.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setContentTitle("GE360 · Altri promemoria")
                .setContentText("Hai altri " + more + " promemoria da consultare.")
                .setContentIntent(click)
                .setAutoCancel(true)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .build())
        }
        val now=System.currentTimeMillis()
        val prefs=context.getSharedPreferences(CLAIMS,Context.MODE_PRIVATE)
        val work=runCatching { workflow(context,now).filter { it.at<=now }.take(10) }.getOrDefault(emptyList())
        if(work.isNotEmpty()) manager.createNotificationChannel(NotificationChannel(CHANNEL,"Promemoria GE360",NotificationManager.IMPORTANCE_DEFAULT))
        work.forEach { alert ->
            val click=PendingIntent.getActivity(context,alert.id.hashCode(),Intent(context,OperationsPlanningActivity::class.java)
                .putExtra(OperationsPlanningActivity.EXTRA_TASK_ID,alert.id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            if(prefs.edit().putLong(alert.id,alert.at).commit()) {
                manager.notify("workflow:"+alert.id,REQUEST,Notification.Builder(context,CHANNEL)
                    .setSmallIcon(android.R.drawable.ic_popup_reminder).setContentTitle("GE360 · Lavorazione")
                    .setContentText(alert.title).setContentIntent(click).setAutoCancel(true).setVisibility(Notification.VISIBILITY_PRIVATE).build())
            }
        }
        val expired=prefs.all.filterValues { it is Long && it<now-30L*24*60*60*1000 }.keys
        if(expired.isNotEmpty()) prefs.edit().apply { expired.forEach { remove(it) } }.apply()
        reschedule(context)
    }
}

class AgendaReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        // Never reset an unreadable archive just because the OS delivered a broadcast.
        val result=goAsync()
        val app=context.applicationContext
        thread(name="ge360-agenda-reminders",isDaemon=true) {
            try {
                runCatching {
                    if (intent?.action == AgendaReminderScheduler.ACTION_DUE) AgendaReminderScheduler.dispatch(app)
                    else AgendaReminderScheduler.reschedule(app)
                }
            } finally { result.finish() }
        }
    }
}
