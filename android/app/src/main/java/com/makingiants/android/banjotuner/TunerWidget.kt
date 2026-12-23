package com.makingiants.android.banjotuner

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.RemoteViews

internal object TunerWidget {
    val STRING_LABELS = listOf("4 - D", "3 - G", "2 - B", "1 - D")

    private val BUTTON_IDS =
        intArrayOf(
            R.id.widget_string_0,
            R.id.widget_string_1,
            R.id.widget_string_2,
            R.id.widget_string_3,
        )

    fun remoteViews(context: Context): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget_tuner).apply {
            STRING_LABELS.forEachIndexed { index, label ->
                setTextViewText(BUTTON_IDS[index], label)
                setOnClickPendingIntent(BUTTON_IDS[index], playStringIntent(context, index))
            }
        }

    // Extras are ignored when Android matches PendingIntents and tasks, so each string needs its
    // own data URI: otherwise the four buttons collapse into one and an open app isn't re-triggered.
    private fun playStringIntent(
        context: Context,
        index: Int,
    ): PendingIntent =
        PendingIntent.getActivity(
            context,
            0,
            Intent(context, EarActivity::class.java)
                .setData(Uri.parse("banjen-widget:string/$index"))
                .putExtra(EarActivity.EXTRA_STRING_INDEX, index),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
}

class TunerWidgetReceiver : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        appWidgetManager.updateAppWidget(appWidgetIds, TunerWidget.remoteViews(context))
    }
}
