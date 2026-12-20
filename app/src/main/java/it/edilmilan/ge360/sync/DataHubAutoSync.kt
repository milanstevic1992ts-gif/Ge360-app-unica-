package it.edilmilan.ge360.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import it.edilmilan.ge360.core.backup.RestoreRecoveryState
import it.edilmilan.ge360.core.bridge.BridgeService
import it.edilmilan.ge360.core.bridge.SecureBridgeSettings
import java.util.concurrent.TimeUnit

/**
 * Hourly background sync, only towards the server and token saved by the operator.
 * It uses the same rules as the manual button: conflicts are reported, never overwritten.
 */
object DataHubAutoSync {
    private const val PREFS = "ge360_datahub_auto"
    private const val KEY_ENABLED = "enabled"
    private const val WORK = "ge360-datahub-auto-sync"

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
            return
        }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(true)
            .build()
        manager.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<DataHubSyncWorker>(1, TimeUnit.HOURS).setConstraints(constraints).build())
    }
}

class DataHubSyncWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val app = applicationContext
        if (!DataHubAutoSync.enabled(app) || RestoreRecoveryState.hasPending(app)) return Result.success()
        val config = SecureBridgeSettings(app).get(BridgeService.JARVIS)
        if (!config.configured || config.token.isBlank()) return Result.success()
        val summary = DataHubSyncCoordinator.syncBlocking(app)
        // Server asleep or Tailscale off: the next hourly run is enough, no retry storm.
        if (!summary.offline && !summary.skipped && !isStopped && DataHubFileSync.unmetered(app))
            DataHubFileSync.runBlocking(app, MAX_FILES)
        return Result.success()
    }

    private companion object { const val MAX_FILES = 20 }
}
