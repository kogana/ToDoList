
package com.todolist.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class TodoDatabase(context: Context) :
    SQLiteOpenHelper(context, "todo.db", null, 2) {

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
                scheduled_at INTEGER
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
        if (oldVersion < 2) {
            db.execSQL(
                "ALTER TABLE $TABLE_TASKS ADD COLUMN scheduled_at INTEGER"
            )
        }
    }

    // Add a new task
    fun addTask(title: String, scheduledAt: Long? = null): Long {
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
        scheduledAt: Long?
    ): Int {
        val values = ContentValues().apply {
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
                        }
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
                arrayOf("title"),
                "id = ?",
                arrayOf(id.toString()),
                null,
                null,
                null
            )

            val title = cursor.use {
                if (it.moveToFirst()) it.getString(0) else null
            } ?: return false

            val historyValues = ContentValues().apply {
                put("task_title", title)
                put("completed_at", System.currentTimeMillis())
            }

            db.insertOrThrow(TABLE_HISTORY, null, historyValues)

            val deleted = db.delete(
                TABLE_TASKS,
                "id = ?",
                arrayOf(id.toString())
            )

            if (deleted != 1) return false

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
    val scheduledAt: Long?
)

data class HistoryItem(
    val id: Long,
    val title: String,
    val completedAt: Long
)
