package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.local.AnkiCardEntity
import com.example.data.local.VignetteAttemptEntity
import com.example.data.local.VignetteEntity
import com.example.data.model.PlannerExamTarget
import com.example.data.model.StudyPlannerState
import com.example.data.model.SubjectDailyGoal
import com.example.data.model.SubjectTrack
import com.example.data.model.WeekdaySlot
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlannerScreen(
    plannerState: StudyPlannerState,
    vignettes: List<VignetteEntity>,
    attempts: List<VignetteAttemptEntity>,
    ankiCards: List<AnkiCardEntity>,
    onSelectExamTarget: (PlannerExamTarget) -> Unit,
    onUpdateExamDate: (Long) -> Unit,
    onUpdateSubjectDailyGoal: (calendarDay: Int, subjectTrackId: String, goal: SubjectDailyGoal) -> Unit,
    onUpdateReminderSettings: (enabled: Boolean, hour: Int, minute: Int) -> Unit,
    onOpenSubjectQBank: (SubjectTrack) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var selectedWeekday by remember { mutableStateOf(WeekdaySlot.today()) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }
    var notificationDeniedMessage by remember { mutableStateOf(false) }
    var pendingTimeAfterPermission by remember { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            notificationDeniedMessage = false
            onUpdateReminderSettings(true, plannerState.reminderHour, plannerState.reminderMinute)
            if (pendingTimeAfterPermission) {
                pendingTimeAfterPermission = false
                showTimePicker = true
            }
        } else {
            pendingTimeAfterPermission = false
            notificationDeniedMessage = true
            onUpdateReminderSettings(false, plannerState.reminderHour, plannerState.reminderMinute)
        }
    }

    val hasNotificationPermission = remember(plannerState.reminderEnabled, notificationDeniedMessage) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            true
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    val formattedExamDate = remember(plannerState.examDateMillis) {
        val fmt = SimpleDateFormat("EEE, MMM d, yyyy", Locale.getDefault()).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        fmt.format(Date(plannerState.examDateMillis))
    }

    val daysRemaining = remember(plannerState.examDateMillis) {
        val localToday = Calendar.getInstance()
        val utcToday = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            set(
                localToday.get(Calendar.YEAR),
                localToday.get(Calendar.MONTH),
                localToday.get(Calendar.DAY_OF_MONTH),
                0,
                0,
                0
            )
            set(Calendar.MILLISECOND, 0)
        }
        val diffMillis = plannerState.examDateMillis - utcToday.timeInMillis
        TimeUnit.MILLISECONDS.toDays(diffMillis)
    }

    val formattedReminderTime = remember(plannerState.reminderHour, plannerState.reminderMinute) {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, plannerState.reminderHour)
            set(Calendar.MINUTE, plannerState.reminderMinute)
        }
        SimpleDateFormat("h:mm a", Locale.getDefault()).format(cal.time)
    }

    val daySchedule = plannerState.weeklySchedule[selectedWeekday.calendarDay].orEmpty()
    val scheduledDayQGoal = daySchedule.values.filter { it.enabled }.sumOf { it.questionsGoal }
    val scheduledDayAnkiGoal = daySchedule.values.filter { it.enabled }.sumOf { it.ankiCardsGoal }

    val subjectTotals = remember(vignettes) {
        vignettes.groupingBy { it.subjectTrackId }.eachCount()
    }
    val subjectAttempted = remember(attempts) {
        attempts.map { it.vignetteId to it.subjectTrackId }.distinctBy { it.first }.groupingBy { it.second }.eachCount()
    }
    val subjectCardsDue = remember(ankiCards) {
        ankiCards.filter { !it.isMastered }.groupingBy { it.subjectTrackId }.eachCount()
    }
    val subjectCardsTotal = remember(ankiCards) {
        ankiCards.groupingBy { it.subjectTrackId }.eachCount()
    }

    if (showDatePicker) {
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = plannerState.examDateMillis)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { onUpdateExamDate(it) }
                        showDatePicker = false
                    }
                ) {
                    Text("Save Date")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text("Cancel")
                }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }

    if (showTimePicker) {
        val timePickerState = rememberTimePickerState(
            initialHour = plannerState.reminderHour,
            initialMinute = plannerState.reminderMinute,
            is24Hour = false
        )
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            title = { Text("Daily Reminder Time") },
            text = {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    TimePicker(state = timePickerState)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showTimePicker = false
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission) {
                            onUpdateReminderSettings(false, timePickerState.hour, timePickerState.minute)
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            notificationDeniedMessage = false
                            onUpdateReminderSettings(true, timePickerState.hour, timePickerState.minute)
                        }
                    }
                ) {
                    Text("Set Reminder")
                }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Study Planner",
                        style = MaterialTheme.typography.headlineMedium
                    )
                    Text(
                        text = "Set your exam target, date, daily per-subject targets, and study reminders.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 1. Exam Target & Exam Date Card
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Exam Target",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PlannerExamTarget.entries.forEach { target ->
                                val selected = target == plannerState.examTarget
                                FilterChip(
                                    selected = selected,
                                    onClick = { onSelectExamTarget(target) },
                                    label = { Text(target.label) },
                                    leadingIcon = if (selected) {
                                        {
                                            Icon(
                                                imageVector = Icons.Default.CheckCircle,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    } else null,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("planner_target_${target.name.lowercase()}")
                                )
                            }
                        }

                        HorizontalDivider()

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Exam Date",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = formattedExamDate,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                val countdownText = when {
                                    daysRemaining > 1 -> "$daysRemaining days remaining"
                                    daysRemaining == 1L -> "1 day remaining"
                                    daysRemaining == 0L -> "Exam day is today"
                                    else -> "Exam date passed (${-daysRemaining}d ago)"
                                }
                                Text(
                                    text = countdownText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            OutlinedButton(
                                onClick = { showDatePicker = true },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("planner_pick_date_button")
                            ) {
                                Icon(Icons.Default.CalendarMonth, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Change Date")
                            }
                        }
                    }
                }
            }

            // 2. Daily Reminder Card
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = if (plannerState.reminderEnabled && hasNotificationPermission) {
                                        Icons.Default.NotificationsActive
                                    } else {
                                        Icons.Default.NotificationsOff
                                    },
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Column {
                                    Text(
                                        text = "Daily Study Reminder",
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Text(
                                        text = if (plannerState.reminderEnabled && hasNotificationPermission) {
                                            "Scheduled daily at $formattedReminderTime"
                                        } else {
                                            "Preferred time: $formattedReminderTime (off)"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Switch(
                                checked = plannerState.reminderEnabled && hasNotificationPermission,
                                onCheckedChange = { enable ->
                                    if (!enable) {
                                        onUpdateReminderSettings(false, plannerState.reminderHour, plannerState.reminderMinute)
                                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission) {
                                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    } else {
                                        notificationDeniedMessage = false
                                        onUpdateReminderSettings(true, plannerState.reminderHour, plannerState.reminderMinute)
                                    }
                                },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("planner_reminder_switch")
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Reminder time: $formattedReminderTime",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            OutlinedButton(
                                onClick = { showTimePicker = true },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("planner_pick_time_button")
                            ) {
                                Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Choose Time")
                            }
                        }

                        AnimatedVisibility(visible = notificationDeniedMessage || (plannerState.reminderEnabled && !hasNotificationPermission)) {
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("planner_permission_denied_banner")
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.WarningAmber,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "Notification permission was denied. Daily reminders won't alert you, but your study planner and progress continue to work normally.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 3. Weekly Schedule & Daily Goals per Subject
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Weekly Schedule & Daily Subject Goals",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            WeekdaySlot.entries.forEach { slot ->
                                val selected = slot == selectedWeekday
                                val slotGoals = plannerState.weeklySchedule[slot.calendarDay].orEmpty()
                                val activeCount = slotGoals.values.count { it.enabled }
                                FilterChip(
                                    selected = selected,
                                    onClick = { selectedWeekday = slot },
                                    label = { Text("${slot.shortLabel} ($activeCount)") },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("planner_day_${slot.shortLabel.lowercase()}")
                                )
                            }
                        }

                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "${selectedWeekday.fullLabel} Target: $scheduledDayQGoal questions · $scheduledDayAnkiGoal Anki cards",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(10.dp)
                            )
                        }

                        SubjectTrack.entries.forEach { subject ->
                            val goal = daySchedule[subject.id] ?: SubjectDailyGoal()
                            SubjectScheduleRow(
                                subject = subject,
                                goal = goal,
                                onUpdate = { updated ->
                                    onUpdateSubjectDailyGoal(selectedWeekday.calendarDay, subject.id, updated)
                                }
                            )
                        }
                    }
                }
            }

            // 4. Progress Per Subject
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Progress Per Subject",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = "QBank completion and Anki cards currently due per track",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            items(SubjectTrack.entries, key = { it.id }) { subject ->
                val qDone = subjectAttempted[subject.id] ?: 0
                val qTotal = subjectTotals[subject.id] ?: 0
                val cardsDue = subjectCardsDue[subject.id] ?: 0
                val cardsTotal = subjectCardsTotal[subject.id] ?: 0
                val todayGoal = daySchedule[subject.id] ?: SubjectDailyGoal()
                val progress = if (qTotal > 0) (qDone.toFloat() / qTotal.toFloat()).coerceIn(0f, 1f) else 0f

                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("planner_progress_${subject.id}")
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = subject.displayName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "$qDone / $qTotal questions done · $cardsDue cards due (of $cardsTotal)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Button(
                                onClick = { onOpenSubjectQBank(subject) },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Text("Practice")
                            }
                        }

                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(4.dp))
                        )

                        if (todayGoal.enabled) {
                            Text(
                                text = "${selectedWeekday.shortLabel} goal: ${todayGoal.questionsGoal} Qs · ${todayGoal.ankiCardsGoal} Anki cards",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        } else {
                            Text(
                                text = "Not scheduled on ${selectedWeekday.shortLabel}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SubjectScheduleRow(
    subject: SubjectTrack,
    goal: SubjectDailyGoal,
    onUpdate: (SubjectDailyGoal) -> Unit
) {
    Surface(
        color = if (goal.enabled) {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)
        },
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(
                    checked = goal.enabled,
                    onCheckedChange = { checked -> onUpdate(goal.copy(enabled = checked)) },
                    modifier = Modifier.minimumInteractiveComponentSize()
                )
                Text(
                    text = subject.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (goal.enabled) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GoalStepper(
                        label = "Questions",
                        value = goal.questionsGoal,
                        onDecrement = { onUpdate(goal.copy(questionsGoal = (goal.questionsGoal - 5).coerceAtLeast(0))) },
                        onIncrement = { onUpdate(goal.copy(questionsGoal = (goal.questionsGoal + 5).coerceAtMost(300))) }
                    )
                    GoalStepper(
                        label = "Anki cards",
                        value = goal.ankiCardsGoal,
                        onDecrement = { onUpdate(goal.copy(ankiCardsGoal = (goal.ankiCardsGoal - 5).coerceAtLeast(0))) },
                        onIncrement = { onUpdate(goal.copy(ankiCardsGoal = (goal.ankiCardsGoal + 5).coerceAtMost(500))) }
                    )
                }
            }
        }
    }
}

@Composable
private fun GoalStepper(
    label: String,
    value: Int,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = "$label:",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        IconButton(
            onClick = onDecrement,
            modifier = Modifier.minimumInteractiveComponentSize()
        ) {
            Icon(Icons.Default.Remove, contentDescription = "Decrease $label goal", modifier = Modifier.size(16.dp))
        }
        Text(
            text = "$value",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold
        )
        IconButton(
            onClick = onIncrement,
            modifier = Modifier.minimumInteractiveComponentSize()
        ) {
            Icon(Icons.Default.Add, contentDescription = "Increase $label goal", modifier = Modifier.size(16.dp))
        }
    }
}
