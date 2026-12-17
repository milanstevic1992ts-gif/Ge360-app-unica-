package it.edilmilan.ge360

import android.app.Activity
import android.app.Application
import android.os.Build
import android.os.Bundle
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Da Android 15 (targetSdk 35) ogni schermata va sotto la barra di stato, sotto la barra
 * di navigazione e, con la tastiera aperta, sotto la tastiera. Le schermate GE360 sono
 * costruite a codice e quasi nessuna gestiva questi spazi: titoli coperti dall'orologio,
 * bottoni sotto la maniglia dei gesti, campi nascosti dalla tastiera.
 *
 * Qui lo spazio si lascia una volta sola per tutte le schermate, sul contenitore di
 * sistema: barre, notch e tastiera. Sotto Android 15 il sistema lo fa gia' da solo.
 */
object SystemBarInsets : Application.ActivityLifecycleCallbacks {
    private val types = WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()

    fun install(application: Application) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            application.registerActivityLifecycleCallbacks(this)
        }
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
        val content = activity.findViewById<View>(android.R.id.content) ?: return
        ViewCompat.setOnApplyWindowInsetsListener(content) { view, insets ->
            val bars = insets.getInsets(types)
            val keyboard = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, keyboard.bottom))
            WindowInsetsCompat.CONSUMED
        }
        ViewCompat.requestApplyInsets(content)
    }

    override fun onActivityStarted(activity: Activity) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivityStopped(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
}
