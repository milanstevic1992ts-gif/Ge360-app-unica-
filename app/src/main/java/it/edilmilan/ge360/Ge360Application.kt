package it.edilmilan.ge360

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.content.res.Configuration
import it.edilmilan.ge360.core.common.economy.ExpenseInbox
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import it.edilmilan.ge360.core.common.ui.GeLog
import it.edilmilan.ge360.jarvis.JarvisProactiveScheduler
import it.edilmilan.ge360.scanner.DocumentExpenses
import it.edilmilan.ge360.sync.DataHubAutoSync
import it.edilmilan.ge360.core.backup.BackupScratchV9
import it.edilmilan.ge360.core.backup.RestoreRecoveryState
import java.io.PrintWriter
import java.io.StringWriter

class Ge360Application : Application() {
    override fun onCreate() {
        super.onCreate()
        // A newly started process has no active GE360 backup/restore workers:
        // reclaim private plaintext scratch remnants BEFORE scheduling any work.
        runCatching { BackupScratchV9.reclaimOnColdStart(this) }
        runCatching { RestoreRecoveryState.journal(this).reclaimAbandonedStage() }

        // La palette va allineata al tema chiaro/scuro prima che qualsiasi
        // schermata legga un colore. Costa una lettura di risorse.
        Ge360Brand.sync(this)

        // Dopo questa riga gli errori finiscono anche in un file leggibile dal
        // Centro diagnostico, non solo in logcat.
        GeLog.install(this)

        // Natale, Pasqua e ferie valgono per ogni calcolo di date, anche per gli avvisi serali.
        runCatching { it.edilmilan.ge360.core.common.WorkCalendarStore.load(this) }

        // Spese mostra i documenti da completare, quadrare e pagare.
        ExpenseInbox.reader = DocumentExpenses::summary
        // Cliente → sopralluogo → preventivo → cantiere: Clienti e Preventivi scrivono in Agenda.
        ClientFlowWiring.install()
        it.edilmilan.ge360.core.common.JobsiteFlow.page = LiveJobsite::mount
        JobsiteClosingActivity.install()
        ClientFolderActivity.install()
        ClientFolderActivity.export = ::exportSheet
        // Passo 6: cambiano orario o ricorrenze degli auguri → si riprogramma la sveglia.
        it.edilmilan.ge360.core.common.GreetingSettingsStore.onChanged = { runCatching { GreetingReminders.schedule(it) } }
        // PDF preventivo: la pianta 2D del rilievo collegato arriva da Planimetrie.
        it.edilmilan.ge360.preventivi.EstimatePlanBridge.reader = it.edilmilan.ge360.planimetrie.FloorPlanEstimateSnapshot::read
        // Barre di sistema e tastiera: uno spazio unico per tutte le schermate (Android 15+).
        SystemBarInsets.install(this)

        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val writer = StringWriter()
                error.printStackTrace(PrintWriter(writer))
                getSharedPreferences(PREFS, MODE_PRIVATE)
                    .edit()
                    .putString(KEY_LAST_CRASH, writer.toString().take(24_000))
                    .putLong(KEY_LAST_CRASH_AT, System.currentTimeMillis())
                    .commit()
            }
            if (previous != null) {
                previous.uncaughtException(thread, error)
            } else {
                Process.killProcess(Process.myPid())
            }
        }

        syncOnOpenAndLeave()

        // Fase 8: il controllo proattivo parte dopo il bootstrap, mai prima della prima UI.
        // WorkManager esegue soltanto letture del feed Jarvis e notifiche locali.
        Handler(Looper.getMainLooper()).postDelayed({
            // Recovery scratch cleanup remains synchronous above. Only the
            // deferred WorkManager registration is moved off the UI thread.
            val app = applicationContext
            kotlin.concurrent.thread(name="ge360-startup-scheduler") {
                if (!RestoreRecoveryState.hasPending(app)) {
                    runCatching { JarvisProactiveScheduler.schedule(app) }
                    runCatching { DataHubAutoSync.schedule(app) }
                    runCatching { it.edilmilan.ge360.agenda.AgendaReminderScheduler.reschedule(app) }
                    runCatching { LostEstimatesFlow.closeExpired(app) }
                    runCatching { GreetingReminders.schedule(app) }
                    runCatching { SiteLoadReminders.schedule(app) }
                    runCatching { CloseDayReminders.schedule(app) }
                    runCatching { ErrandReminders.schedule(app) }
                }
            }
        }, 2_500L)
    }

    /** Le modifiche partono quando si apre l'app e quando la si lascia, non solo a intervalli. */
    private fun syncOnOpenAndLeave() {
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            private var visible = 0
            override fun onActivityStarted(activity: Activity) { if (visible++ == 0) sync(true) }
            override fun onActivityStopped(activity: Activity) {
                visible = (visible - 1).coerceAtLeast(0)
                if (visible == 0 && !activity.isChangingConfigurations) sync(false)
            }
            private fun sync(opening: Boolean) {
                val app = applicationContext
                kotlin.concurrent.thread(name = "ge360-sync-soon", isDaemon = true) {
                    runCatching { if (!RestoreRecoveryState.hasPending(app)) DataHubAutoSync.syncSoon(app, opening) }
                }
            }
            override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    /**
     * Il telefono è passato da chiaro a scuro (o viceversa) mentre l'app era
     * aperta: la palette va riallineata. Le Activity vengono comunque ricreate
     * da Android, quindi ridisegnano con i colori nuovi.
     */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        Ge360Brand.sync(this)
    }

    override fun onTrimMemory(level:Int) {
        super.onTrimMemory(level)
        if(level>=android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
            it.edilmilan.ge360.core.common.ui.GeThumbnails.trimMemory(aggressive=true)
        else if(level==android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE)
            it.edilmilan.ge360.core.common.ui.GeThumbnails.trimMemory()
    }

    override fun onLowMemory() {
        super.onLowMemory()
        it.edilmilan.ge360.core.common.ui.GeThumbnails.trimMemory(aggressive=true)
    }

    companion object {
        private const val PREFS = "ge360_crash_recorder"
        private const val KEY_LAST_CRASH = "last_crash"
        private const val KEY_LAST_CRASH_AT = "last_crash_at"

        fun lastCrash(application: Application): String =
            application.getSharedPreferences(PREFS, MODE_PRIVATE)
                .getString(KEY_LAST_CRASH, "")
                .orEmpty()

        fun lastCrashAt(application: Application): Long =
            application.getSharedPreferences(PREFS, MODE_PRIVATE)
                .getLong(KEY_LAST_CRASH_AT, 0L)

        fun clearLastCrash(application: Application) {
            application.getSharedPreferences(PREFS, MODE_PRIVATE)
                .edit()
                .remove(KEY_LAST_CRASH)
                .remove(KEY_LAST_CRASH_AT)
                .apply()
        }
    }
}
