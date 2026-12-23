package it.edilmilan.ge360.sync

import it.edilmilan.ge360.JarvisDay
import it.edilmilan.ge360.ServerReports
import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import it.edilmilan.ge360.core.backup.RestoreRecoveryState
import it.edilmilan.ge360.core.bridge.BridgeService
import it.edilmilan.ge360.core.bridge.SecureBridgeSettings
import java.util.concurrent.TimeUnit

/**
 * Background sync every 15 minutes, when the app opens and when it is left, only towards the server and token saved by the operator.
 * It uses the same rules as the manual button: conflicts are reported, never overwritten.
 */
object DataHubAutoSync {
    private const val PREFS = "ge360_datahub_auto"
    private const val KEY_ENABLED = "enabled"
    private const val WORK = "ge360-datahub-auto-sync"
    private const val WORK_NOW = "ge360-datahub-sync-now"
    private const val RETRY_SECONDS = 30L

    fun enabled(context: Context): Boolean = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: Context, value: Boolean) {
        val app = context.applicationContext
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ENABLED, value).apply()
        schedule(app, value)
    }

    fun schedule(context: Context, enabled: Boolean = enabled(context)) {
        val manager = WorkManager.getInstance(context.applicationContext)
        if (!enabled) {
            manager.cancelUniqueWork(WORK)
            manager.cancelUniqueWork(WORK_NOW)
            return
        }
        manager.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<DataHubSyncWorker>(15, TimeUnit.MINUTES)
                .setConstraints(online()).setBackoffCriteria(BackoffPolicy.EXPONENTIAL, RETRY_SECONDS, TimeUnit.SECONDS)
                .build())
    }

    /** Opening replaces a waiting retry; leaving keeps one that is already queued. */
    fun syncSoon(context: Context, opening: Boolean) {
        if (!enabled(context)) return
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(WORK_NOW,
            if (opening) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<DataHubSyncWorker>().setConstraints(online())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, RETRY_SECONDS, TimeUnit.SECONDS).build())
    }

    private fun online() = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
}

class DataHubSyncWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val app = applicationContext
        if (!DataHubAutoSync.enabled(app) || RestoreRecoveryState.hasPending(app)) return Result.success()
        val config = SecureBridgeSettings(app).get(BridgeService.JARVIS)
        if (!config.configured || config.token.isBlank()) return Result.success()
        val summary = DataHubSyncCoordinator.syncBlocking(app)
        // Weak link, server restarting or VPN waking up: a few spaced retries, then the next period.
        if ((summary.offline || summary.skipped || summary.uncertain > 0) && !isStopped &&
            runAttemptCount < MAX_RETRIES) return Result.retry()
        // La copia delle scadenze serve a Jarvis per il messaggio della mattina, anche senza rete.
        if (!summary.offline && !summary.skipped && !isStopped) runCatching { ServerReports.read(app, JarvisDay.DEADLINES) }
        if (!summary.offline && !summary.skipped && !isStopped && DataHubFileSync.unmetered(app))
            DataHubFileSync.runBlocking(app, MAX_FILES)
        return Result.success()
    }

    private companion object { const val MAX_FILES = 20; const val MAX_RETRIES = 5 }
}
