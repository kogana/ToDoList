package com.todolist

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.todolist.data.TodoDatabase

object ReminderScheduler {

    private const val CHANNEL_ID = "todo_reminders"

    fun schedule(
        context: Context,
        taskId: Long,
        title: String,
        scheduledAt: Long
    ) {
        if (scheduledAt <= System.currentTimeMillis()) return

        val alarmManager =
            context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

        val intent = Intent(context, ReminderReceiver::class.java).apply {
            putExtra("task_id", taskId)
            putExtra("task_title", title)
        }

        val pendingIntent = PendingIntent.getBroadcast(
            context,
            taskId.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            !alarmManager.canScheduleExactAlarms()
        ) {
            // Temporary fallback until exact-alarm access is granted.
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                scheduledAt,
                pendingIntent
            )
        } else {
            alarmManager.setExactAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                scheduledAt,
                pendingIntent
            )
        }
    }

    fun cancel(context: Context, taskId: Long) {
        val intent = Intent(context, ReminderReceiver::class.java)

        val pendingIntent = PendingIntent.getBroadcast(
            context,
            taskId.toInt(),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )

        if (pendingIntent != null) {
            val alarmManager =
                context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

            alarmManager.cancel(pendingIntent)
            pendingIntent.cancel()
        }
    }

    fun createNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Task reminders",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Notifications for scheduled tasks"
            }

            val manager = context.getSystemService(
                Context.NOTIFICATION_SERVICE
            ) as NotificationManager

            manager.createNotificationChannel(channel)
        }
    }

    fun showNotification(
        context: Context,
        taskId: Long,
        title: String
    ) {
        createNotificationChannel(context)

        // Edit action: open MainActivity with this task's ID.
        val editIntent = Intent(context, MainActivity::class.java).apply {
            putExtra("edit_task_id", taskId)
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
        }

        val editPendingIntent = PendingIntent.getActivity(
            context,
            taskId.toInt() + 10000,
            editIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                    PendingIntent.FLAG_IMMUTABLE
        )

        // Finish action: send a broadcast to complete this task.
        val finishIntent = Intent(
            context,
            ReminderActionReceiver::class.java
        ).apply {
            action = ReminderActionReceiver.ACTION_FINISH
            putExtra("task_id", taskId)
        }

        val finishPendingIntent = PendingIntent.getBroadcast(
            context,
            taskId.toInt() + 20000,
            finishIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                    PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText("It's time for this task!")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .addAction(
                android.R.drawable.ic_menu_edit,
                "Edit",
                editPendingIntent
            )
            .addAction(
                android.R.drawable.checkbox_on_background,
                "Finish",
                finishPendingIntent
            )
            .build()

        try {
            NotificationManagerCompat.from(context)
                .notify(taskId.toInt(), notification)
        } catch (_: SecurityException) {
            // Notification permission has not been granted.
        }
    }
}

class ReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val taskId = intent.getLongExtra("task_id", -1L)
        val title = intent.getStringExtra("task_title") ?: return

        if (taskId == -1L) return

        ReminderScheduler.showNotification(
            context,
            taskId,
            title
        )
    }
}

class ReminderActionReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_FINISH = "com.todolist.ACTION_FINISH_TASK"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_FINISH) return

        val taskId = intent.getLongExtra("task_id", -1L)
        if (taskId == -1L) return

        val database = TodoDatabase(context)
        val completed = database.completeTask(taskId)

        if (completed) {
            ReminderScheduler.cancel(context, taskId)

            NotificationManagerCompat.from(context)
                .cancel(taskId.toInt())

            // Schedule the next occurrence, if this is a recurring task
            val nextTask = database.getTasks()
                .firstOrNull { it.id == taskId }

            if (nextTask?.scheduledAt != null) {
                ReminderScheduler.schedule(
                    context,
                    nextTask.id,
                    nextTask.title,
                    nextTask.scheduledAt
                )
            }

            TodoWidgetProvider.refreshAllWidgets(context)
        }
    }
}