
package com.todolist

import android.Manifest
import android.app.AlarmManager
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.todolist.data.TodoDatabase
import com.todolist.data.TaskItem
import com.todolist.data.HistoryItem
import com.todolist.ui.theme.ToDoListTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Calendar
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
class MainActivity : ComponentActivity() {

    private val notificationPermissionLauncher =
        registerForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) {
            requestExactAlarmAccess()
        }

    private val exactAlarmSettingsLauncher =
        registerForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) {
            scheduleExistingReminders()
        }

    private var pendingEditTaskId by mutableStateOf<Long?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val database = TodoDatabase(this)

        pendingEditTaskId = intent.getLongExtra("edit_task_id", -1L)
            .takeIf { it != -1L }

        pendingEditTaskId?.let { taskId ->
            NotificationManagerCompat.from(this).cancel(taskId.toInt())
        }

        ReminderScheduler.createNotificationChannel(this)

        setContent {
            ToDoListTheme {
                TodoScreen(
                    database = database,
                    editTaskId = pendingEditTaskId,
                    onEditHandled = { pendingEditTaskId = null }
                )
            }
        }

        requestNotificationPermission()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)

        pendingEditTaskId = intent.getLongExtra("edit_task_id", -1L)
            .takeIf { it != -1L }

        pendingEditTaskId?.let { taskId ->
            NotificationManagerCompat.from(this).cancel(taskId.toInt())
        }
    }

    private fun requestNotificationPermission() {
        if (
            Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(
                Manifest.permission.POST_NOTIFICATIONS
            )
        } else {
            requestExactAlarmAccess()
        }
    }

    private fun requestExactAlarmAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {

            val alarmManager =
                getSystemService(ALARM_SERVICE) as AlarmManager

            if (!alarmManager.canScheduleExactAlarms()) {
                val intent = Intent(
                    Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                    Uri.parse("package:$packageName")
                )

                exactAlarmSettingsLauncher.launch(intent)
            } else {
                scheduleExistingReminders()
            }

        } else {
            scheduleExistingReminders()
        }
    }

    private fun scheduleExistingReminders() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val alarmManager =
                getSystemService(ALARM_SERVICE) as AlarmManager

            if (!alarmManager.canScheduleExactAlarms()) return
        }

        val database = TodoDatabase(this)

        database.getTasks().forEach { task ->
            task.scheduledAt?.let { timestamp ->
                ReminderScheduler.schedule(
                    this,
                    task.id,
                    task.title,
                    timestamp
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodoScreen(
    database: TodoDatabase,
    editTaskId: Long?,
    onEditHandled: () -> Unit
) {
    val context = LocalContext.current

    val backupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            context.contentResolver.openOutputStream(uri)?.use { output ->
                output.write(
                    database.exportToJson().toByteArray(Charsets.UTF_8)
                )
            }
        }
    }

    var selectedDateTime by remember { mutableStateOf<Long?>(null) }
    var editingTaskId by remember { mutableStateOf<Long?>(null) }
    var selectedRecurrence by remember { mutableStateOf("none") }
    var recurrenceMenuExpanded by remember { mutableStateOf(false) }

    fun getSortedTasks() = database.getTasks().sortedWith(
        compareBy<TaskItem> {
            it.scheduledAt == null
        }.thenBy {
            it.scheduledAt ?: Long.MAX_VALUE
        }.thenBy {
            it.createdAt
        }
    )

    var tasks by remember {
        mutableStateOf(getSortedTasks())
    }

    fun refreshWidget() {
        TodoWidgetProvider.refreshAllWidgets(context)
    }

    var history by remember {
        mutableStateOf(database.searchHistory(""))
    }

    var searchQuery by remember { mutableStateOf("") }

    val restoreLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                val json = context.contentResolver
                    .openInputStream(uri)
                    ?.bufferedReader()
                    ?.use { it.readText() }
                    ?: throw Exception("Could not read backup file")

                val oldTasks = database.getTasks()

                database.importFromJson(json)

                oldTasks.forEach {
                    ReminderScheduler.cancel(context, it.id)
                }

                tasks = getSortedTasks()
                history = database.searchHistory(searchQuery)

                tasks.forEach { task ->
                    if (task.scheduledAt != null) {
                        ReminderScheduler.schedule(
                            context,
                            task.id,
                            task.title,
                            task.scheduledAt
                        )
                    }
                }

                refreshWidget()

            } catch (e: Exception) {
                android.widget.Toast.makeText(
                    context,
                    "Restore failed: ${e.message}",
                    android.widget.Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    var newTask by remember { mutableStateOf("") }
    var newNote by remember { mutableStateOf("") }
    var showHistory by remember { mutableStateOf(false) }

    LaunchedEffect(editTaskId) {
        val taskId = editTaskId ?: return@LaunchedEffect
        val task = database.getTasks().firstOrNull { it.id == taskId }

        if (task != null) {
            showHistory = false
            editingTaskId = task.id
            newTask = task.title
            newNote = task.note ?: ""
            selectedDateTime = task.scheduledAt
            selectedRecurrence = task.recurrence
        }

        onEditHandled()
    }

    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                tasks = getSortedTasks()
                history = database.searchHistory(searchQuery)
            }
        }

        lifecycleOwner.lifecycle.addObserver(observer)

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val dateTimeFormat = remember {
        SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (showHistory) "Completion History"
                        else "My To-Do List"
                    )
                },
                actions = {
                    TextButton(
                        onClick = {
                            showHistory = !showHistory

                            if (showHistory) {
                                history = database.searchHistory(searchQuery)
                            }
                        }
                    ) {
                        Text(if (showHistory) "Tasks" else "History")
                    }
                }
            )
        }
    ) { innerPadding ->

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp)
        ) {

            if (!showHistory) {

                // ACTIVE TASKS SCREEN

                Row(
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = newTask,
                        onValueChange = { newTask = it },
                        label = { Text("New task") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )

                    Spacer(modifier = Modifier.width(8.dp))

                    Button(
                        onClick = {
                            val title = newTask.trim()

                            if (title.isNotEmpty()) {
                                val taskId = editingTaskId

                                if (taskId == null) {
                                    val newId = database.addTask(
                                        title,
                                        selectedDateTime,
                                        selectedRecurrence,
                                        newNote.trim().takeIf { it.isNotEmpty() }
                                    )

                                    if (newId != -1L && selectedDateTime != null) {
                                        ReminderScheduler.schedule(
                                            context,
                                            newId,
                                            title,
                                            selectedDateTime!!
                                        )
                                    }
                                } else {
                                    ReminderScheduler.cancel(context, taskId)

                                    val updatedRows = database.updateTask(
                                        taskId,
                                        title,
                                        selectedDateTime,
                                        selectedRecurrence,
                                        newNote.trim().takeIf { it.isNotEmpty() }
                                    )

                                    if (updatedRows > 0 && selectedDateTime != null) {
                                        ReminderScheduler.schedule(
                                            context,
                                            taskId,
                                            title,
                                            selectedDateTime!!
                                        )
                                    }
                                }

                                tasks = getSortedTasks()
                                newTask = ""
                                newNote = ""
                                selectedDateTime = null
                                selectedRecurrence = "none"
                                editingTaskId = null
                                refreshWidget()
                            }
                        }
                    ) {
                        Text(if (editingTaskId == null) "Add" else "Save")
                    }

                    if (editingTaskId != null) {
                        TextButton(
                            onClick = {
                                newTask = ""
                                newNote = ""
                                selectedDateTime = null
                                selectedRecurrence = "none"
                                editingTaskId = null
                            }
                        ) {
                            Text("Cancel editing")
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // OPTIONAL MULTI-LINE NOTE

                OutlinedTextField(
                    value = newNote,
                    onValueChange = { newNote = it },
                    label = { Text("Note (optional)") },
                    placeholder = { Text("Add details...") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    maxLines = 5
                )

                Spacer(modifier = Modifier.height(8.dp))

                // DATE AND TIME PICKER

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {

                    OutlinedButton(
                        onClick = {
                            val calendar = Calendar.getInstance().apply {
                                selectedDateTime?.let {
                                    timeInMillis = it
                                }
                            }

                            DatePickerDialog(
                                context,
                                { _, year, month, day ->
                                    calendar.set(Calendar.YEAR, year)
                                    calendar.set(Calendar.MONTH, month)
                                    calendar.set(Calendar.DAY_OF_MONTH, day)

                                    TimePickerDialog(
                                        context,
                                        { _, hour, minute ->
                                            calendar.set(Calendar.HOUR_OF_DAY, hour)
                                            calendar.set(Calendar.MINUTE, minute)
                                            calendar.set(Calendar.SECOND, 0)
                                            calendar.set(Calendar.MILLISECOND, 0)

                                            selectedDateTime = calendar.timeInMillis
                                        },
                                        calendar.get(Calendar.HOUR_OF_DAY),
                                        calendar.get(Calendar.MINUTE),
                                        true
                                    ).show()
                                },
                                calendar.get(Calendar.YEAR),
                                calendar.get(Calendar.MONTH),
                                calendar.get(Calendar.DAY_OF_MONTH)
                            ).show()
                        }
                    ) {
                        Text("Set date & time")
                    }

                    selectedDateTime?.let { timestamp ->

                        Text(
                            text = SimpleDateFormat(
                                "dd MMM, HH:mm",
                                Locale.getDefault()
                            ).format(Date(timestamp)),
                            style = MaterialTheme.typography.bodySmall
                        )

                        TextButton(
                            onClick = {
                                selectedDateTime = null
                            }
                        ) {
                            Text("Clear")
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Repeat: ")

                    Box {
                        OutlinedButton(
                            onClick = { recurrenceMenuExpanded = true }
                        ) {
                            Text(
                                when (selectedRecurrence) {
                                    "daily" -> "Daily"
                                    "weekly" -> "Weekly"
                                    "monthly" -> "Monthly"
                                    else -> "Does not repeat"
                                }
                            )
                        }

                        DropdownMenu(
                            expanded = recurrenceMenuExpanded,
                            onDismissRequest = {
                                recurrenceMenuExpanded = false
                            }
                        ) {
                            listOf(
                                "none" to "Does not repeat",
                                "daily" to "Daily",
                                "weekly" to "Weekly",
                                "monthly" to "Monthly"
                            ).forEach { (value, label) ->
                                DropdownMenuItem(
                                    text = { Text(label) },
                                    onClick = {
                                        selectedRecurrence = value
                                        recurrenceMenuExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = "${tasks.size} active tasks",
                    style = MaterialTheme.typography.titleMedium
                )

                Spacer(modifier = Modifier.height(8.dp))

                LazyColumn(
                    modifier = Modifier.weight(1f)
                ) {
                    items(
                        items = tasks,
                        key = { it.id }
                    ) { task ->

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {

                            Checkbox(
                                checked = false,
                                onCheckedChange = { checked ->
                                    if (checked) {
                                        val completed = database.completeTask(task.id)

                                        if (completed) {
                                            ReminderScheduler.cancel(context, task.id)
                                            NotificationManagerCompat.from(context).cancel(task.id.toInt())
                                        }

                                        if (completed) {
                                            val nextTask = database.getTasks()
                                                .firstOrNull { it.id == task.id }

                                            if (nextTask?.scheduledAt != null) {
                                                ReminderScheduler.schedule(
                                                    context,
                                                    nextTask.id,
                                                    nextTask.title,
                                                    nextTask.scheduledAt
                                                )
                                            }

                                            tasks = getSortedTasks()
                                            refreshWidget()
                                            history =
                                                database.searchHistory(searchQuery)
                                        }
                                    }
                                }
                            )

                            Column(
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = task.title,
                                    style = MaterialTheme.typography.bodyLarge
                                )

                                task.scheduledAt?.let { timestamp ->
                                    Text(
                                        text = formatScheduledDate(timestamp)
                                    )
                                }
                            }

                            TextButton(
                                onClick = {
                                    editingTaskId = task.id
                                    newTask = task.title
                                    selectedDateTime = task.scheduledAt
                                    selectedRecurrence = task.recurrence
                                    newNote = task.note ?: ""

                                    NotificationManagerCompat.from(context).cancel(task.id.toInt())
                                }
                            ) {
                                Text("Edit")
                            }

                            TextButton(
                                onClick = {
                                    val deleteRows = database.deleteTask(task.id)

                                    if (deleteRows > 0) {
                                        ReminderScheduler.cancel(context, task.id)
                                        NotificationManagerCompat.from(context).cancel(task.id.toInt())
                                    }

                                    tasks = getSortedTasks()
                                    refreshWidget()
                                }
                            ) {
                                Text("Delete")
                            }                        }

                        HorizontalDivider()
                    }
                }

                // BACKUP AND RESTORE

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            backupLauncher.launch("todo_backup.json")
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Backup")
                    }

                    Button(
                        onClick = {
                            restoreLauncher.launch(arrayOf("application/json"))
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Restore")
                    }
                }

            } else {

                // COMPLETION HISTORY SCREEN

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = {
                        searchQuery = it
                        history = database.searchHistory(it)
                    },
                    label = { Text("Search completed tasks") },
                    placeholder = { Text("e.g. Laundry") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = "${history.size} matching completions",
                    style = MaterialTheme.typography.titleMedium
                )

                Spacer(modifier = Modifier.height(8.dp))

                if (history.isEmpty()) {

                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            if (searchQuery.isBlank())
                                "No completed tasks yet"
                            else
                                "No matching completions found"
                        )
                    }

                } else {

                    LazyColumn(
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(
                            items = history,
                            key = { it.id }
                        ) { item ->

                            HistoryRow(item)

                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    }
}

fun formatScheduledDate(timestamp: Long): String {
    val date = Calendar.getInstance().apply {
        timeInMillis = timestamp
    }

    val today = Calendar.getInstance()

    val tomorrow = Calendar.getInstance().apply {
        add(Calendar.DAY_OF_YEAR, 1)
    }

    val time = SimpleDateFormat("HH:mm", Locale.getDefault())
        .format(Date(timestamp))

    return when {
        date.get(Calendar.YEAR) == today.get(Calendar.YEAR) &&
                date.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR) ->
            "Today, $time"

        date.get(Calendar.YEAR) == tomorrow.get(Calendar.YEAR) &&
                date.get(Calendar.DAY_OF_YEAR) == tomorrow.get(Calendar.DAY_OF_YEAR) ->
            "Tomorrow, $time"

        else -> SimpleDateFormat(
            "EEE, dd MMM yyyy, HH:mm",
            Locale.getDefault()
        ).format(Date(timestamp))
    }
}

@Composable
fun HistoryRow(item: HistoryItem) {

    val dateFormat = remember {
        SimpleDateFormat(
            "EEEE, d MMMM yyyy · HH:mm",
            Locale.getDefault()
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {

        Text(
            text = "✓",
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(end = 12.dp)
        )

        Column {
            Text(
                text = item.title,
                style = MaterialTheme.typography.bodyLarge
            )

            Text(
                text = dateFormat.format(Date(item.completedAt)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
