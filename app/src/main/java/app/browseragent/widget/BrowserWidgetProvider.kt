package app.browseragent.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import app.browseragent.MainActivity
import app.browseragent.R

/**
 * The home screen widget: a search bar that opens the address bar, plus shortcuts for the AI,
 * a new tab, a private tab and the tab switcher. It shows no page data and needs no updates;
 * every tap simply brings the browser forward with the matching action.
 */
class BrowserWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        val views = widgetViews(context)
        for (id in appWidgetIds) appWidgetManager.updateAppWidget(id, views)
    }

    private fun widgetViews(context: Context): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_browser)
        views.setOnClickPendingIntent(R.id.widget_search, action(context, MainActivity.ACTION_WIDGET_SEARCH, 7001))
        views.setOnClickPendingIntent(R.id.widget_action_ai, action(context, MainActivity.ACTION_WIDGET_AI, 7002))
        views.setOnClickPendingIntent(R.id.widget_action_new_tab, action(context, MainActivity.ACTION_WIDGET_NEW_TAB, 7003))
        views.setOnClickPendingIntent(R.id.widget_action_private, action(context, MainActivity.ACTION_WIDGET_PRIVATE_TAB, 7004))
        views.setOnClickPendingIntent(R.id.widget_action_tabs, action(context, MainActivity.ACTION_WIDGET_TABS, 7005))
        return views
    }

    private fun action(context: Context, actionName: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            action = actionName
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
