package it.edilmilan.ge360

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.TileService
import android.widget.RemoteViews

/** Il tasto sulla schermata del telefono: un tocco e Jarvis ascolta. */
class TalkWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val view = RemoteViews(context.packageName, R.layout.talk_widget)
        view.setOnClickPendingIntent(R.id.talk_widget_root, talk(context))
        ids.forEach { manager.updateAppWidget(it, view) }
    }

    companion object {
        internal fun talk(context: Context): PendingIntent = PendingIntent.getActivity(context, 64_200,
            TalkActivity.listening(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        private fun manager(context: Context) = AppWidgetManager.getInstance(context)
        private fun name(context: Context) = ComponentName(context, TalkWidget::class.java)

        /** Vero se il telefono sa mettere il tasto da solo e non c'è ancora. */
        fun canPlace(context: Context): Boolean = manager(context).let { it.isRequestPinAppWidgetSupported && it.getAppWidgetIds(name(context)).isEmpty() }
        fun place(context: Context) { manager(context).requestPinAppWidget(name(context), null, null) }
    }
}

/** Lo stesso tasto nella tendina in alto. A telefono bloccato chiede prima lo sblocco. */
class TalkTile : TileService() {
    override fun onClick() {
        super.onClick()
        if (isLocked) unlockAndRun(::open) else open()
    }

    @Suppress("DEPRECATION")
    private fun open() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) startActivityAndCollapse(TalkWidget.talk(this))
        else startActivityAndCollapse(TalkActivity.listening(this).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
    }
}
