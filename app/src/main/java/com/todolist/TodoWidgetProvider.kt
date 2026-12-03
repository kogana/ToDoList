package com.todolist

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.todolist.data.TodoDatabase
import androidx.core.app.NotificationManagerCompat

class TodoWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        resetExpandedNotes(context)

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

                    // Ignore completion if this was an expand/collapse click
                    if (intent.getBooleanExtra(EXTRA_TOGGLE_NOTE, false)) {
                        toggleNote(context, taskId)
                    } else {
                        val completed =
                            TodoDatabase(context).completeTask(taskId)

                        if (completed) {
                            ReminderScheduler.cancel(context, taskId)

                            // Also dismiss an already displayed notification
                            NotificationManagerCompat.from(context)
                                .cancel(taskId.toInt())

                            refreshAllWidgets(context)
                        }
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
        const val EXTRA_TOGGLE_NOTE = "toggle_note"

        private const val PREFS_NAME = "widget_notes"
        private const val PREFS_EXPANDED = "expanded_tasks"

        private fun resetExpandedNotes(context: Context) {
            context.getSharedPreferences(
                PREFS_NAME,
                Context.MODE_PRIVATE
            ).edit()
                .remove(PREFS_EXPANDED)
                .apply()
        }

        private fun toggleNote(context: Context, taskId: Long) {

            val prefs = context.getSharedPreferences(
                PREFS_NAME,
                Context.MODE_PRIVATE
            )

            val expanded = prefs.getStringSet(
                PREFS_EXPANDED,
                emptySet()
            )?.toMutableSet() ?: mutableSetOf()

            val id = taskId.toString()

            if (expanded.contains(id)) {
                expanded.remove(id)
            } else {
                expanded.add(id)
            }

            prefs.edit()
                .putStringSet(PREFS_EXPANDED, expanded)
                .apply()

            // Update the list without resetting expanded notes
            val manager = AppWidgetManager.getInstance(context)

            val component = ComponentName(
                context,
                TodoWidgetProvider::class.java
            )

            val widgetIds = manager.getAppWidgetIds(component)

            for (widgetId in widgetIds) {
                manager.notifyAppWidgetViewDataChanged(
                    widgetId,
                    R.id.widget_task_list
                )
            }
        }

        fun updateWidget(
            context: Context,
            manager: AppWidgetManager,
            widgetId: Int
        ) {
            val views = RemoteViews(
                context.packageName,
                R.layout.todo_widget
            )

            val serviceIntent = Intent(
                context,
                TodoWidgetService::class.java
            )

            views.setRemoteAdapter(
                R.id.widget_task_list,
                serviceIntent
            )

            views.setEmptyView(
                R.id.widget_task_list,
                R.id.widget_empty_text
            )

            val completeIntent = Intent(
                context,
                TodoWidgetProvider::class.java
            ).apply {
                action = ACTION_COMPLETE_TASK
            }

            val completePendingIntent = PendingIntent.getBroadcast(
                context,
                100,
                completeIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or
                        PendingIntent.FLAG_MUTABLE
            )

            views.setPendingIntentTemplate(
                R.id.widget_task_list,
                completePendingIntent
            )

            val addIntent = Intent(
                context,
                MainActivity::class.java
            )

            val addPendingIntent = PendingIntent.getActivity(
                context,
                101,
                addIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or
                        PendingIntent.FLAG_IMMUTABLE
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

            // A normal refresh collapses all notes
            resetExpandedNotes(context)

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
