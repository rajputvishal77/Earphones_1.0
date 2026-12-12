package com.example

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.RemoteViews
import com.example.audio.EqRepository

/**
 * Lightweight Home Screen 1-tap Quick Toggle widget so users can enable or bypass
 * Neckband EQ directly from the launcher without opening the app.
 */
class EqToggleWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        EqRepository.init(context)
        appWidgetIds.forEach { widgetId ->
            appWidgetManager.updateAppWidget(widgetId, buildRemoteViews(context))
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_WIDGET_TOGGLE_EQ) {
            EqRepository.init(context)
            val currentlyActive = EqRepository.isServiceRunning.value &&
                EqRepository.settings.value.isMasterEnabled
            if (currentlyActive) {
                EqRepository.setMasterEnabled(false)
                AudioService.stop(context.applicationContext)
            } else {
                EqRepository.setMasterEnabled(true)
                try {
                    AudioService.start(context.applicationContext)
                } catch (e: Exception) {
                    Log.w(TAG, "Widget failed to start AudioService: ${e.message}", e)
                }
            }
            updateAllWidgets(context)
        }
    }

    companion object {
        private const val TAG = "EqToggleWidgetProvider"
        const val ACTION_WIDGET_TOGGLE_EQ = "com.example.action.WIDGET_TOGGLE_EQ"

        fun updateAllWidgets(context: Context) {
            val appCtx = context.applicationContext
            val manager = AppWidgetManager.getInstance(appCtx) ?: return
            val component = ComponentName(appCtx, EqToggleWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isEmpty()) return

            val views = buildRemoteViews(appCtx)
            ids.forEach { widgetId ->
                manager.updateAppWidget(widgetId, views)
            }
        }

        private fun buildRemoteViews(context: Context): RemoteViews {
            val settings = EqRepository.settings.value
            val isActive = EqRepository.isServiceRunning.value && settings.isMasterEnabled

            val toggleIntent = Intent(context, EqToggleWidgetProvider::class.java).apply {
                action = ACTION_WIDGET_TOGGLE_EQ
            }
            val togglePendingIntent = PendingIntent.getBroadcast(
                context,
                2001,
                toggleIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val subtitle = when {
                !isActive -> context.getString(R.string.widget_status_off)
                settings.z2BoatPresetEnabled -> context.getString(R.string.widget_status_z2)
                else -> context.getString(R.string.widget_status_on)
            }

            return RemoteViews(context.packageName, R.layout.widget_eq_toggle).apply {
                setInt(
                    R.id.widget_root,
                    "setBackgroundResource",
                    if (isActive) R.drawable.widget_eq_bg_active else R.drawable.widget_eq_bg_inactive,
                )
                setTextViewText(R.id.widget_title, context.getString(R.string.app_name))
                setTextViewText(R.id.widget_subtitle, subtitle)
                setTextViewText(
                    R.id.widget_pill,
                    if (isActive) context.getString(R.string.widget_pill_on) else context.getString(R.string.widget_pill_off),
                )
                setOnClickPendingIntent(R.id.widget_root, togglePendingIntent)
            }
        }
    }
}
