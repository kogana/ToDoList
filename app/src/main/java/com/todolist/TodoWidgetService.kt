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
            val formatter = SimpleDateFormat(
                "dd MMM, HH:mm",
                Locale.getDefault()
            )

            views.setTextViewText(
                R.id.widget_task_schedule,
                formatter.format(Date(task.scheduledAt))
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
    }
}
