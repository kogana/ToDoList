package com.todolist

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.todolist.data.TodoDatabase

object WidgetDeadlineScheduler {

    const val ACTION_WIDGET_DEADLINE =
        "com.todolist.ACTION_WIDGET_DEADLINE"

    private const val REQUEST_CODE = 202

    fun scheduleNext(context: Context) {
        val now = System.currentTimeMillis()

        val nextDeadline = TodoDatabase(context)
            .getTasks()
            .mapNotNull { it.scheduledAt }
            .filter { it > now }
            .minOrNull()

        val alarmManager =
            context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

        val intent = Intent(
            context,
            WidgetDeadlineReceiver::class.java
        ).apply {
            action = ACTION_WIDGET_DEADLINE
        }

        val pendingIntent = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                    PendingIntent.FLAG_IMMUTABLE
        )

        if (nextDeadline == null) {
            alarmManager.cancel(pendingIntent)
            pendingIntent.cancel()
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            !alarmManager.canScheduleExactAlarms()
        ) {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                nextDeadline,
                pendingIntent
            )
        } else {
            alarmManager.setExactAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                nextDeadline,
                pendingIntent
            )
        }
    }
}

class WidgetDeadlineReceiver : android.content.BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == WidgetDeadlineScheduler.ACTION_WIDGET_DEADLINE) {
            TodoWidgetProvider.refreshAllWidgets(context)
        }
    }
}
