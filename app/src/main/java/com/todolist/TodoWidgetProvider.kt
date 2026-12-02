package com.todolist

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.todolist.data.TodoDatabase

class TodoWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (appWidgetId in appWidgetIds) {
            updateWidget(context, appWidgetManager, appWidgetId)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)

        when (intent.action) {
            ACTION_COMPLETE_TASK -> {
                val taskId = intent.getLongExtra(EXTRA_TASK_ID, -1L)

                if (taskId != -1L) {
                    val completed = TodoDatabase(context).completeTask(taskId)

                    if (completed) {
                        ReminderScheduler.cancel(context, taskId)
                        refreshAllWidgets(context)
                    }
                }
            }

            ACTION_REFRESH -> {
                refreshAllWidgets(context)
            }
        }
    }

    companion object {
        const val ACTION_COMPLETE_TASK =
            "com.todolist.ACTION_COMPLETE_TASK"

        const val ACTION_REFRESH =
            "com.todolist.ACTION_REFRESH"

        const val EXTRA_TASK_ID = "task_id"

        fun updateWidget(
            context: Context,
            manager: AppWidgetManager,
            widgetId: Int
        ) {
            val views = RemoteViews(
                context.packageName,
                R.layout.todo_widget
            )

            val serviceIntent = Intent(context, TodoWidgetService::class.java)

            views.setRemoteAdapter(
                R.id.widget_task_list,
                serviceIntent
            )

            views.setEmptyView(
                R.id.widget_task_list,
                R.id.widget_empty_text
            )

            val completeIntent = Intent(context, TodoWidgetProvider::class.java).apply {
                action = ACTION_COMPLETE_TASK
            }

            val completePendingIntent = PendingIntent.getBroadcast(
                context,
                100,
                completeIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )

            views.setPendingIntentTemplate(
                R.id.widget_task_list,
                completePendingIntent
            )

            val addIntent = Intent(context, MainActivity::class.java)
            val addPendingIntent = PendingIntent.getActivity(
                context,
                101,
                addIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            views.setOnClickPendingIntent(
                R.id.widget_add_button,
                addPendingIntent
            )

            manager.updateAppWidget(widgetId, views)
            manager.notifyAppWidgetViewDataChanged(
                widgetId,
                R.id.widget_task_list
            )
        }

        fun refreshAllWidgets(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(
                context,
                TodoWidgetProvider::class.java
            )

            val widgetIds = manager.getAppWidgetIds(component)

            for (widgetId in widgetIds) {
                updateWidget(context, manager, widgetId)
            }

            WidgetDeadlineScheduler.scheduleNext(context)
        }
    }
}
