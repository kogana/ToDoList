package com.todolist

import android.content.Intent
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import android.view.View
import com.todolist.data.TodoDatabase
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.graphics.Color

class TodoWidgetService : RemoteViewsService() {

    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        return TodoRemoteViewsFactory(applicationContext)
    }
}

private class TodoRemoteViewsFactory(
    private val context: android.content.Context
) : RemoteViewsService.RemoteViewsFactory {

    private var tasks = emptyList<com.todolist.data.TaskItem>()
    private var expandedTaskIds = emptySet<String>()

    override fun onCreate() {
        loadTasks()
    }

    override fun onDataSetChanged() {
        loadTasks()
    }

    private fun loadTasks() {
        tasks = TodoDatabase(context).getTasks().sortedWith(
            compareBy<com.todolist.data.TaskItem> {
                it.scheduledAt == null
            }.thenBy {
                it.scheduledAt ?: Long.MAX_VALUE
            }.thenBy {
                it.createdAt
            }
        )

        expandedTaskIds = context
            .getSharedPreferences("widget_notes", android.content.Context.MODE_PRIVATE)
            .getStringSet("expanded_tasks", emptySet())
            ?.toSet() ?: emptySet()
    }

    override fun getCount(): Int = tasks.size

    override fun getViewAt(position: Int): RemoteViews? {
        if (position !in tasks.indices) return null

        val task = tasks[position]

        val views = RemoteViews(
            context.packageName,
            R.layout.todo_widget_item
        )

        views.setTextViewText(
            R.id.widget_task_title,
            task.title
        )

        if (task.scheduledAt != null) {
            views.setTextViewText(
                R.id.widget_task_schedule,
                formatScheduledDate(task.scheduledAt)
            )

            val isOverdue = task.scheduledAt < System.currentTimeMillis()

            views.setTextColor(
                R.id.widget_task_schedule,
                if (isOverdue) Color.RED else Color.GRAY
            )

            views.setViewVisibility(
                R.id.widget_task_schedule,
                View.VISIBLE
            )
        } else {
            views.setViewVisibility(
                R.id.widget_task_schedule,
                View.GONE
            )
        }

        // Optional note and expand/collapse arrow
        val note = task.note?.trim()
        val hasNote = !note.isNullOrEmpty()
        val isExpanded = expandedTaskIds.contains(task.id.toString())

        if (hasNote) {
            views.setViewVisibility(
                R.id.widget_task_expand,
                View.VISIBLE
            )

            views.setTextViewText(
                R.id.widget_task_expand,
                if (isExpanded) "⌃" else "⌄"
            )

            views.setViewVisibility(
                R.id.widget_task_note,
                if (isExpanded) View.VISIBLE else View.GONE
            )

            views.setTextViewText(
                R.id.widget_task_note,
                note
            )

            views.setOnClickFillInIntent(
                R.id.widget_task_expand,
                Intent()
                    .putExtra("task_id", task.id)
                    .putExtra("toggle_note", true)
            )
        } else {
            views.setViewVisibility(
                R.id.widget_task_expand,
                View.GONE
            )

            views.setViewVisibility(
                R.id.widget_task_note,
                View.GONE
            )
        }

        // Existing task completion behavior
        views.setOnClickFillInIntent(
            R.id.widget_task_checkbox,
            Intent().putExtra("task_id", task.id)
        )

        return views
    }

    override fun getLoadingView(): RemoteViews? = null

    override fun getViewTypeCount(): Int = 1

    override fun getItemId(position: Int): Long {
        return tasks[position].id
    }

    override fun hasStableIds(): Boolean = true

    override fun onDestroy() {
        tasks = emptyList()
        expandedTaskIds = emptySet()
    }

    private fun formatScheduledDate(timestamp: Long): String {
        val date = Date(timestamp)
        val today = java.util.Calendar.getInstance()
        val tomorrow = java.util.Calendar.getInstance().apply {
            add(java.util.Calendar.DAY_OF_YEAR, 1)
        }
        val taskDate = java.util.Calendar.getInstance().apply {
            timeInMillis = timestamp
        }

        val time = SimpleDateFormat("HH:mm", Locale.getDefault())
            .format(date)

        return when {
            taskDate.get(java.util.Calendar.YEAR) == today.get(java.util.Calendar.YEAR) &&
                    taskDate.get(java.util.Calendar.DAY_OF_YEAR) == today.get(java.util.Calendar.DAY_OF_YEAR) ->
                "Today, $time"

            taskDate.get(java.util.Calendar.YEAR) == tomorrow.get(java.util.Calendar.YEAR) &&
                    taskDate.get(java.util.Calendar.DAY_OF_YEAR) == tomorrow.get(java.util.Calendar.DAY_OF_YEAR) ->
                "Tomorrow, $time"

            else -> SimpleDateFormat(
                "EEE, dd MMM yyyy, HH:mm",
                Locale.getDefault()
            ).format(date)
        }
    }
}
