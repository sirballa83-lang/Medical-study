package com.example.notifications

import android.Manifest
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.local.StudyPreferencesStore

class StudyReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext
        val store = StudyPreferencesStore(appContext)
        val planner = store.plannerState.value
        if (!planner.reminderEnabled) return

        // Reschedule for the next day at the user's chosen time
        val hour = intent.getIntExtra(StudyReminderScheduler.EXTRA_HOUR, planner.reminderHour)
        val minute = intent.getIntExtra(StudyReminderScheduler.EXTRA_MINUTE, planner.reminderMinute)
        StudyReminderScheduler.scheduleDailyReminder(appContext, hour, minute)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        StudyReminderScheduler.ensureChannel(appContext)
        val launchIntent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            appContext,
            7003,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(appContext, StudyReminderScheduler.CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("${planner.examTarget.label} Study Reminder")
            .setContentText("Time for your scheduled QBank questions and Anki card reviews.")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(contentPendingIntent)
            .setAutoCancel(true)
            .build()

        NotificationManagerCompat.from(appContext)
            .notify(StudyReminderScheduler.NOTIFICATION_ID, notification)
    }
}
