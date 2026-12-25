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
 * The Search home screen widget: one wide search and address bar that opens Browser Agent ready
 * for typing. It shows no page data and only sends the tap action to the app.
 */
class BrowserWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        val views = RemoteViews(context.packageName, R.layout.widget_search)
        views.setOnClickPendingIntent(
            R.id.widget_search,
            widgetPendingIntent(context, MainActivity.ACTION_WIDGET_SEARCH, 7101),
        )
        for (id in appWidgetIds) appWidgetManager.updateAppWidget(id, views)
    }
}

/**
 * The Ask AI home screen widget: a prominent prompt button and three starter prompts. A starter
 * prompt opens the AI panel with the prompt ready to edit; nothing is sent until the user sends it.
 */
class AiWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        val views = RemoteViews(context.packageName, R.layout.widget_ai)
        views.setOnClickPendingIntent(
            R.id.widget_ai_prompt,
            widgetPendingIntent(context, MainActivity.ACTION_WIDGET_AI, 7201),
        )
        views.setOnClickPendingIntent(
            R.id.widget_ai_summarize,
            widgetPendingIntent(
                context,
                MainActivity.ACTION_WIDGET_AI,
                7202,
                prompt = context.getString(R.string.widget_ai_prompt_summarize),
            ),
        )
        views.setOnClickPendingIntent(
            R.id.widget_ai_explain,
            widgetPendingIntent(
                context,
                MainActivity.ACTION_WIDGET_AI,
                7203,
                prompt = context.getString(R.string.widget_ai_prompt_explain),
            ),
        )
        views.setOnClickPendingIntent(
            R.id.widget_ai_research,
            widgetPendingIntent(
                context,
                MainActivity.ACTION_WIDGET_AI,
                7204,
                prompt = context.getString(R.string.widget_ai_prompt_research),
            ),
        )
        for (id in appWidgetIds) appWidgetManager.updateAppWidget(id, views)
    }
}

/**
 * The Quick actions home screen widget: New tab, Private, Tabs and Bookmarks as four large tiles.
 * It needs no updates and shows no page or account data.
 */
class QuickActionsWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        val views = RemoteViews(context.packageName, R.layout.widget_quick_actions)
        views.setOnClickPendingIntent(
            R.id.widget_action_new_tab,
            widgetPendingIntent(context, MainActivity.ACTION_WIDGET_NEW_TAB, 7301),
        )
        views.setOnClickPendingIntent(
            R.id.widget_action_private,
            widgetPendingIntent(context, MainActivity.ACTION_WIDGET_PRIVATE_TAB, 7302),
        )
        views.setOnClickPendingIntent(
            R.id.widget_action_tabs,
            widgetPendingIntent(context, MainActivity.ACTION_WIDGET_TABS, 7303),
        )
        views.setOnClickPendingIntent(
            R.id.widget_action_bookmarks,
            widgetPendingIntent(context, MainActivity.ACTION_WIDGET_BOOKMARKS, 7304),
        )
        for (id in appWidgetIds) appWidgetManager.updateAppWidget(id, views)
    }
}

/** A one-shot intent back to [MainActivity] for a widget button. */
internal fun widgetPendingIntent(
    context: Context,
    actionName: String,
    requestCode: Int,
    prompt: String = "",
): PendingIntent {
    val intent = Intent(context, MainActivity::class.java).apply {
        action = actionName
        if (prompt.isNotBlank()) putExtra(MainActivity.EXTRA_WIDGET_PROMPT, prompt)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
    return PendingIntent.getActivity(
        context,
        requestCode,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}
