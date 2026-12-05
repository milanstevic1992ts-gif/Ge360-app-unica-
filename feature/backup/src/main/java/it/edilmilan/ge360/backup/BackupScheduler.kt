package it.edilmilan.ge360.backup

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import it.edilmilan.ge360.core.backup.BackupBusyException
import it.edilmilan.ge360.core.backup.BackupOperationGate
import it.edilmilan.ge360.core.backup.RestoreRecoveryState
import kotlin.concurrent.thread

object BackupScheduler {
    private const val JOB_ID = 360910
    private const val PREFS = "ge360_backup_schedule"

    fun isEnabled(context: Context): Boolean = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("enabled", true)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("enabled", enabled).apply()
        if (enabled) schedule(context) else cancel(context)
    }

    fun schedule(context: Context) {
        if (!isEnabled(context)) return
        val scheduler = context.getSystemService(JobScheduler::class.java)
        val info = JobInfo.Builder(JOB_ID, ComponentName(context, BackupJobService::class.java))
            .setPeriodic(24L * 60L * 60L * 1000L, 2L * 60L * 60L * 1000L)
            .setPersisted(true)
            .setRequiresCharging(false)
            .setRequiresDeviceIdle(false)
            .build()
        scheduler.schedule(info)
    }

    fun cancel(context: Context) = context.getSystemService(JobScheduler::class.java).cancel(JOB_ID)

    fun lastStatus(context: Context): String = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .getString("last_status", "").orEmpty()
}

class BackupJobService : JobService() {
    // All service lifecycle state is confined to the main thread.
    private val main = Handler(Looper.getMainLooper())
    private var stopped = false
    private var worker: Thread? = null

    override fun onStartJob(params: JobParameters?): Boolean {
        if (!BackupScheduler.isEnabled(this)) return false
        if (RestoreRecoveryState.hasPending(this)) {
            getSharedPreferences("ge360_backup_schedule", Context.MODE_PRIVATE).edit()
                .putString("last_status", "Backup automatico sospeso: recupero dati necessario")
                .apply()
            return false
        }
        // Do not discard an interrupted worker while SAF may still be writing.
        if (worker != null) return false
        stopped = false
        val started = thread(start = false, name = "ge360-backup") {
            val owner = Thread.currentThread()
            try {
                val result = runCatching {
                    BackupOperationGate.runExclusive {
                            if (Thread.currentThread().isInterrupted) error("Backup interrotto")
                            val coordinator = BackupCoordinator(this)
                            val driveConfigured = coordinator.archive.driveRoot() != null
                            val localConfigured = coordinator.archive.persistentLocalRoot() != null
                            val encrypted = coordinator.archive.encryptionEnabled()
                            val created = coordinator.createBackup(includeGalleryFiles = true, copyToDrive = encrypted)
                            val drive = when {
                                !driveConfigured -> BackupDestination.NOT_CONFIGURED
                                !encrypted -> BackupDestination.PROTECTION_REQUIRED
                                created.copiedToDrive -> BackupDestination.COPIED
                                Thread.currentThread().isInterrupted -> BackupDestination.INTERRUPTED
                                else -> BackupDestination.FAILED
                            }
                            val local = when {
                                !localConfigured -> BackupDestination.NOT_CONFIGURED
                                !encrypted -> BackupDestination.PROTECTION_REQUIRED
                                Thread.currentThread().isInterrupted -> BackupDestination.INTERRUPTED
                                !coordinator.archive.persistentLocalReady() -> BackupDestination.FAILED
                                else -> if (runCatching {
                                    coordinator.archive.copyToPersistentLocal(created.info.file)
                                }.isSuccess) BackupDestination.COPIED else BackupDestination.FAILED
                            }
                            automaticBackupStatus(drive, local, created.galleryFilesSkipped)
                    }
                }
                getSharedPreferences("ge360_backup_schedule", Context.MODE_PRIVATE).edit()
                    .putString("last_status", result.fold(
                        onSuccess = { it },
                        onFailure = {
                            if (it is BackupBusyException) {
                                "Backup automatico saltato: altra operazione in corso"
                            } else {
                                "Backup automatico fallito: ${it.message ?: it.javaClass.simpleName}"
                            }
                        }
                    ))
                    .putLong("last_attempt_at", System.currentTimeMillis())
                    .apply()
            } finally {
                main.post {
                    // A stale completion must never clear another job's worker.
                    if (worker === owner) {
                        worker = null
                        if (!stopped) jobFinished(params, false)
                    }
                }
            }
        }
        worker = started
        started.start()
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        stopped = true
        worker?.interrupt()
        // The worker clears its own reference only after leaving protected I/O.
        // No immediate retry; the next periodic run or a manual backup may retry.
        return false
    }

    override fun onDestroy() {
        stopped = true
        worker?.interrupt()
        super.onDestroy()
    }
}
