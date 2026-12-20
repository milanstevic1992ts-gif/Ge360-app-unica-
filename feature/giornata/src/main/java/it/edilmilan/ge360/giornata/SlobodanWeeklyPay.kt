package it.edilmilan.ge360.giornata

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
import it.edilmilan.ge360.spese.FinanceRecord
import it.edilmilan.ge360.spese.FinanceScope
import it.edilmilan.ge360.spese.FinanceStore
import it.edilmilan.ge360.spese.FinanceType
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

object SlobodanWeeklyPay {
    const val PERSON_NAME = "Slobodan"
    const val CATEGORY = "Collaboratori"
    private const val PAYMENT_PREFIX = "weekly-pay"

    /** First setup only: a person renamed or removed later must not come back by itself. */
    fun ensurePersonnel(dailyStore: DailyStore) {
        dailyStore.ensurePersonnelCatalog()
        val present = dailyStore.personnelByName(PERSON_NAME) != null
        if (dailyStore.claimWeeklySeed() && !present && dailyStore.personnel(false).size <= 1) dailyStore.savePersonnel(
            PersonnelRecord(name = PERSON_NAME, role = "Collaboratore", note = "Compenso settimanale €550"))
    }

    fun ownedBy(record: FinanceRecord, person: PersonnelRecord): Boolean =
        person.ge360Id.isNotBlank() && record.ge360Id.startsWith("$PAYMENT_PREFIX:${person.ge360Id}:")

    fun weekOf(record: FinanceRecord): LocalDate? = record.ge360Id.takeIf { it.startsWith("$PAYMENT_PREFIX:") }
        ?.substringAfterLast(':')?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    /** The generated note is "name · paga settimanale · period[ · typed note]". */
    fun userNote(record: FinanceRecord): String = record.note.split(" · ", limit = 4).getOrElse(3) { "" }

    fun weekStart(date: LocalDate = LocalDate.now()): LocalDate =
        date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    fun weekEnd(date: LocalDate = LocalDate.now()): LocalDate = weekStart(date).plusDays(6)

    fun paymentId(personnel: PersonnelRecord, weekStart: LocalDate = weekStart()): String =
        "$PAYMENT_PREFIX:${personnel.ge360Id}:$weekStart"

    fun paymentForWeek(
        financeStore: FinanceStore,
        personnel: PersonnelRecord,
        weekStart: LocalDate = weekStart()
    ): FinanceRecord? = financeStore.getByGe360Id(paymentId(personnel, weekStart))

    fun isPaid(
        financeStore: FinanceStore,
        personnel: PersonnelRecord,
        weekStart: LocalDate = weekStart()
    ): Boolean = paymentForWeek(financeStore, personnel, weekStart)?.amount?.let { it > 0.0 } == true

    fun savePayment(
        financeStore: FinanceStore,
        personnel: PersonnelRecord,
        amount: Double,
        note: String = "",
        paidDate: LocalDate = LocalDate.now(),
        weekStart: LocalDate = weekStart(paidDate),
        expected: FinanceRecord? = null,
        duplicateReason: String? = null
    ): FinanceRecord {
        require(amount > 0.0) { "Importo non valido" }
        val existing = paymentForWeek(financeStore, personnel, weekStart)
        // Never overwrite a payment the operator has not seen.
        require(existing?.updatedAt == expected?.updatedAt) { "Pagamento di questa settimana già registrato o cambiato: ricontrolla" }
        val record = existing ?: FinanceRecord(
            ge360Id = paymentId(personnel, weekStart),
            type = FinanceType.EXPENSE,
            scope = FinanceScope.BUSINESS,
            category = CollaboratorPolicy.category(personnel)
        )
        record.type = FinanceType.EXPENSE
        record.scope = FinanceScope.BUSINESS
        record.amount = amount
        record.date = paidDate.toString()
        record.note = buildString {
            append("${personnel.name} · paga settimanale · ${periodLabel(weekStart)}")
            if (note.isNotBlank()) append(" · ${note.trim()}")
        }
        // The jobsite may have been chosen in Spese: keep it when correcting.
        financeStore.save(record, duplicateReason)
        return record
    }

    fun periodLabel(start: LocalDate = weekStart()): String {
        val formatter = DateTimeFormatter.ofPattern("d MMM", Locale.ITALY)
        return "${start.format(formatter)} – ${start.plusDays(6).format(formatter)}"
    }
}

object CollaboratorPaymentReminderScheduler {
    const val ACTION_REMINDER = "it.edilmilan.ge360.giornata.action.SLOBODAN_WEEKLY_PAY_REMINDER"
    private const val REQUEST_CODE = 55019

    /** Every Saturday and every last day of the month, at 19:00. */
    internal fun nextReminder(now: ZonedDateTime): ZonedDateTime {
        val evening = now.withHour(19).withMinute(0).withSecond(0).withNano(0)
        var saturday = evening.with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY))
        if (!saturday.isAfter(now)) saturday = saturday.plusWeeks(1)
        var monthEnd = evening.with(TemporalAdjusters.lastDayOfMonth())
        if (!monthEnd.isAfter(now)) monthEnd = evening.plusDays(1).with(TemporalAdjusters.lastDayOfMonth())
        return if (monthEnd.isBefore(saturday)) monthEnd else saturday
    }

    fun schedule(context: Context) {
        val app = context.applicationContext
        val alarmManager = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pending = PendingIntent.getBroadcast(
            app,
            REQUEST_CODE,
            Intent(app, WeeklyPaymentReminderReceiver::class.java).setAction(ACTION_REMINDER),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val next = nextReminder(ZonedDateTime.now())
        alarmManager.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            next.toInstant().toEpochMilli(),
            pending
        )
    }
}

class WeeklyPaymentReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action.orEmpty()
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == Intent.ACTION_TIME_CHANGED ||
            action == Intent.ACTION_TIMEZONE_CHANGED
        ) {
            CollaboratorPaymentReminderScheduler.schedule(context)
            return
        }

        if (action != CollaboratorPaymentReminderScheduler.ACTION_REMINDER) return

        val dailyStore = DailyStore(context.applicationContext)
        val financeStore = FinanceStore(context.applicationContext)
        try {
            val today = LocalDate.now()
            val people = dailyStore.personnel(activeOnly = true)
            val unpaid = CompensationStore(context.applicationContext).use { ledger ->
                // The end of the month can fall midweek, when the week is not over yet.
                val weeks = if (today.dayOfWeek < DayOfWeek.SATURDAY) emptyList()
                    else WeeklyPayReader.unpaid(people, SlobodanWeeklyPay.weekStart(today), financeStore, ledger)
                        .map { it.person.name to "settimana " + SlobodanWeeklyPay.periodLabel(it.monday) }
                weeks + WeeklyPayReader.unpaidMonths(people, ledger.agreements(), financeStore.all(), today)
                    .map { (person, month) -> person.name to MonthlyPay.label(month.month) }
            }
            if (unpaid.isNotEmpty()) showNotification(context, unpaid)
        } finally {
            dailyStore.close()
            financeStore.close()
        }
        CollaboratorPaymentReminderScheduler.schedule(context)
    }

    private fun showNotification(context: Context, unpaid: List<Pair<String, String>>) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Pagamenti collaboratori",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Promemoria settimanali e mensili per pagamenti collaboratori"
                }
            )
        }

        val openIntent = PendingIntent.getActivity(
            context,
            55020,
            Intent(context, CollaboratorsActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (unpaid.size == 1) "${unpaid.first().first} non risulta pagato" else "${unpaid.size} paghe da registrare"
        val detail = unpaid.joinToString(", ") { (name, period) -> "$name ($period)" } + "."
        manager.notify(
            NOTIFICATION_ID,
            NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_payment_reminder)
                .setContentTitle(title)
                .setContentText(detail)
                .setStyle(
                    NotificationCompat.BigTextStyle().bigText(
                        "$detail Apri Collaboratori per registrare il pagamento."
                    )
                )
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(openIntent)
                .build()
        )
    }

    companion object {
        private const val CHANNEL_ID = "collaborator_weekly_pay"
        private const val NOTIFICATION_ID = 550
    }
}
