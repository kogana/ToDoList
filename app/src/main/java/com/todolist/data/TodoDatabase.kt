
package com.todolist.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

import java.util.Calendar

class TodoDatabase(context: Context) :
    SQLiteOpenHelper(context, "todo.db", null, 3) {

    companion object {
        private const val TABLE_TASKS = "tasks"
        private const val TABLE_HISTORY = "completion_history"
    }

    override fun onCreate(db: SQLiteDatabase) {

        db.execSQL("""
            CREATE TABLE $TABLE_TASKS (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                title TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                scheduled_at INTEGER,
                recurrence TEXT NOT NULL DEFAULT 'none'
            )
        """)

        db.execSQL("""
            CREATE TABLE $TABLE_HISTORY (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                task_title TEXT NOT NULL,
                completed_at INTEGER NOT NULL
            )
        """)
    }

    override fun onUpgrade(
        db: SQLiteDatabase,
        oldVersion: Int,
        newVersion: Int
    ) {
        if (oldVersion < 3) {
            db.execSQL(
                "ALTER TABLE $TABLE_TASKS ADD COLUMN recurrence TEXT NOT NULL DEFAULT 'none'"
            )
        }
    }

    // Add a new task
    fun addTask(
        title: String,
        scheduledAt: Long? = null,
        recurrence: String = "none"
    ): Long {
        val values = ContentValues().apply {
            put("title", title)
            put("created_at", System.currentTimeMillis())
            if (scheduledAt == null) {
                putNull("scheduled_at")
            } else {
                put("scheduled_at", scheduledAt)
            }
        }

        return writableDatabase.insert(TABLE_TASKS, null, values)
    }

    fun updateTask(
        id: Long,
        title: String,
        scheduledAt: Long?,
        recurrence: String
    ): Int {
        val values = ContentValues().apply {
            put("recurrence", recurrence)

            put("title", title)

            if (scheduledAt == null) {
                putNull("scheduled_at")
            } else {
                put("scheduled_at", scheduledAt)
            }
        }

        return writableDatabase.update(
            TABLE_TASKS,
            values,
            "id = ?",
            arrayOf(id.toString())
        )
    }

    // Get all active tasks
    fun getTasks(): List<TaskItem> {
        val tasks = mutableListOf<TaskItem>()

        val cursor = readableDatabase.query(
            TABLE_TASKS, null, null, null, null, null, "id ASC"
        )

        cursor.use {
            while (it.moveToNext()) {
                val scheduledAtIndex =
                    it.getColumnIndexOrThrow("scheduled_at")

                tasks.add(
                    TaskItem(
                        id = it.getLong(it.getColumnIndexOrThrow("id")),
                        title = it.getString(it.getColumnIndexOrThrow("title")),
                        createdAt = it.getLong(it.getColumnIndexOrThrow("created_at")),
                        scheduledAt = if (it.isNull(scheduledAtIndex)) {
                            null
                        } else {
                            it.getLong(scheduledAtIndex)
                        },
                        recurrence = it.getString(it.getColumnIndexOrThrow("recurrence"))
                    )
                )
            }
        }

        return tasks
    }

    // Complete a task and record its completion date
    fun completeTask(id: Long): Boolean {
        val db = writableDatabase

        db.beginTransaction()

        try {
            val cursor = db.query(
                TABLE_TASKS,
                arrayOf("title", "scheduled_at", "recurrence"),
                "id = ?",
                arrayOf(id.toString()),
                null,
                null,
                null
            )

            val task = cursor.use {
                if (it.moveToFirst()) {
                    Triple(
                        it.getString(0),
                        if (it.isNull(1)) null else it.getLong(1),
                        it.getString(2)
                    )
                } else null
            } ?: return false

            val (title, scheduledAt, recurrence) = task

            val historyValues = ContentValues().apply {
                put("task_title", title)
                put("completed_at", System.currentTimeMillis())
            }

            db.insertOrThrow(TABLE_HISTORY, null, historyValues)

            if (recurrence == "none" || scheduledAt == null) {
                db.delete(
                    TABLE_TASKS,
                    "id = ?",
                    arrayOf(id.toString())
                )
            } else {
                val calendar = Calendar.getInstance().apply {
                    timeInMillis = scheduledAt
                }

                when (recurrence) {
                    "daily" -> calendar.add(Calendar.DAY_OF_YEAR, 1)
                    "weekly" -> calendar.add(Calendar.WEEK_OF_YEAR, 1)
                    "monthly" -> calendar.add(Calendar.MONTH, 1)
                }

                val values = ContentValues().apply {
                    put("scheduled_at", calendar.timeInMillis)
                }

                db.update(
                    TABLE_TASKS,
                    values,
                    "id = ?",
                    arrayOf(id.toString())
                )
            }

            db.setTransactionSuccessful()
            return true

        } finally {
            db.endTransaction()
        }
    }

    // Search completed task history
    fun searchHistory(searchTerm: String): List<HistoryItem> {
        val results = mutableListOf<HistoryItem>()

        val cursor = readableDatabase.query(
            TABLE_HISTORY,
            null,
            "task_title LIKE ? COLLATE NOCASE",
            arrayOf("%${searchTerm.trim()}%"),
            null,
            null,
            "completed_at DESC"
        )

        cursor.use {
            while (it.moveToNext()) {
                results.add(
                    HistoryItem(
                        id = it.getLong(it.getColumnIndexOrThrow("id")),
                        title = it.getString(it.getColumnIndexOrThrow("task_title")),
                        completedAt = it.getLong(it.getColumnIndexOrThrow("completed_at"))
                    )
                )
            }
        }

        return results
    }

    // Delete an active task
    fun deleteTask(id: Long): Int {
        return writableDatabase.delete(
            TABLE_TASKS,
            "id = ?",
            arrayOf(id.toString())
        )
    }
}

data class TaskItem(
    val id: Long,
    val title: String,
    val createdAt: Long,
    val scheduledAt: Long?,
    val recurrence: String = "none"
)

data class HistoryItem(
    val id: Long,
    val title: String,
    val completedAt: Long
)
