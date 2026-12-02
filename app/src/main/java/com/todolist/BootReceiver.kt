package com.todolist

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.todolist.data.TodoDatabase

class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {

        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return

        val database = TodoDatabase(context)

        database.getTasks().forEach { task ->

            task.scheduledAt?.let { timestamp ->

                if (timestamp > System.currentTimeMillis()) {

                    ReminderScheduler.schedule(
                        context,
                        task.id,
                        task.title,
                        timestamp
                    )
                }
            }
        }
        WidgetDeadlineScheduler.scheduleNext(context)
    }
}
