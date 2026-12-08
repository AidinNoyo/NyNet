package org.ny.Nynet.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.os.Bundle

abstract class BaseNyNetWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        NyNetWidgetUpdater.updateWidgets(context, appWidgetManager, appWidgetIds, this::class.java)
    }

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        NyNetWidgetUpdater.updateAll(context)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        NyNetWidgetUpdater.updateWidgets(context, appWidgetManager, intArrayOf(appWidgetId), this::class.java)
    }
}

class NyNetMiniWidgetProvider : BaseNyNetWidgetProvider()
class NyNetCompactWidgetProvider : BaseNyNetWidgetProvider()
class NyNetBarWidgetProvider : BaseNyNetWidgetProvider()
class NyNetDashboardWidgetProvider : BaseNyNetWidgetProvider()
